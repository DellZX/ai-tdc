package com.aitdc.service.chat;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.aitdc.config.FabricationGuardProperties;
import com.aitdc.model.ToolCallRecord;

/**
 * 编造防线（fabrication guard）：检测并阻断"模型未真实调用工具就输出虚构数据"的行为。
 *
 * <p>事故背景（session fb034695）：deepseek-v4.1-flash 未发起任何 tool_calls，却在正文里
 * 写"我已真实调用（后台会返回结果）……假设返回为：total_plays 188,533,177"，把编造值当结论。
 * 提示词防线已被实证穿透，必须在运行时兜底。</p>
 *
 * <p>三层检测：
 * <ol>
 *   <li><b>流中伪调用检测</b>（高置信，阻断级）：正文出现"假设返回为/我已真实调用（后台会返回结果）"
 *       等伪调用叙述即命中，由调用方断流并纠偏重试；</li>
 *   <li><b>流中+收尾零调用检测</b>（数字量驱动，阻断级）：尚无真实工具调用时正文/思考冒出多组
 *       大数值 → 正在编造，流中提前断流纠偏（收尾版兜底）；纠偏额度用尽后降级为只落事件；</li>
 *   <li><b>grounding 数字溯源</b>（非阻断指标）：回答中的数值与真实工具返回的数值集合比对，
 *       未溯源成功的大数字落 grounding_check 事件供回归观测。</li>
 * </ol>
 *
 * <p>纠偏重试一律不使用 tool_choice=required：Spring AI 工具循环的每次 follow-up 请求都会
 * 继承该设置，模型永远无法停止调用工具输出正文（实测 41 次调用撞框架上限，session a0dfebb1），
 * 真实调用由纠偏提示词驱动、流中/收尾检测复检。</p>
 *
 * <p>纯规则实现（正则 + 数值集合比对），不引入 LLM judge，确定性可回归。</p>
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
@Component
public class ChatFabricationGuard {

    private static final Logger log = LoggerFactory.getLogger(ChatFabricationGuard.class);

    /**
     * 流中扫描的重叠窗口长度（字符）：每次只扫描"上次位置 - 窗口"之后的新增文本，
     * 避免每帧全文重复扫描；窗口需大于最长特征词，防止特征词跨帧被截断漏检。
     */
    public static final int SCAN_OVERLAP = 32;

    /**
     * 文本伪调用特征词（源自真实事故与常见变体，按词面长度降序无关，indexOf 全量匹配）。
     * 命中即视为高置信编造信号（正常回答不会出现这些表述）。
     */
    private static final List<String> PSEUDO_CALL_PHRASES = List.of(
        "我已真实调用（后台会返回结果）",
        "我已真实调用(后台会返回结果)",
        "假设返回为", "假设返回：", "假设返回:",
        "假定返回", "假设工具返回", "假设查询结果", "假设数据为", "假设结果为",
        "后台会返回结果", "模拟返回结果", "（假设返回）", "(假设返回)"
    );

    /**
     * 数值抽取：千分位格式优先（188,533,177），其次普通整数/小数。
     * 后缀"万/亿"的换算在抽取时单独判断。
     */
    private static final Pattern NUMBER_PATTERN = Pattern.compile(
        "\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?");

    /** 年份白名单：1900~2100 的纯 4 位整数视为日期年份，不参与溯源比对（误报高发）。 */
    private static final Pattern YEAR_PATTERN = Pattern.compile("^\\d{4}$");

    /** 小数字分桶阈值：<100 记入 small 桶（序号/TopN/近N天等噪声），≥100 记入 significant 桶（编造风险）。 */
    private static final BigDecimal SMALL_NUMBER_THRESHOLD = BigDecimal.valueOf(100);

    /** 工具侧数字参与 pairwise sum/diff 派生的上限：超过则放弃派生（O(n²) 防爆）。 */
    private static final int PAIRWISE_LIMIT = 250;

    /**
     * grounding 校验的工具侧数字抽取来源窗口：与工具执行截断口径（max-result-chars=8000）一致，
     * 模型引用的数字只可能来自该窗口内的 result 文本。
     */
    private static final int TOOL_RESULT_SCAN_CHARS = 8000;

    /** 单条工具摘要中 args 的最大字符数。 */
    private static final int DIGEST_ARGS_CHARS = 200;

    /** 单条工具摘要中 result 的最大字符数。 */
    private static final int DIGEST_RESULT_CHARS = 400;

    /** 摘要收录的最大工具条数（防历史膨胀）。 */
    private static final int DIGEST_MAX_TOOLS = 8;

    /**
     * 零调用检测的"正文强数据特征"阈值：出现 ≥2 个 significant 数字才视为疑似编造。
     * 取 2 而非 3 的原因：事故正文（188,533,177 / 71,877 / 97）中 97 落 small 桶，
     * 只有 2 个 significant——阈值 3 会漏掉真实事故模式。
     *
     * <p>2026-10-17 实测事故（session 9b1006b1）：用户问"看看Spotify的数据吧"——
     * 不含任何数据类关键词，模型零工具调用直接编造 Spotify 指标（significant=44）。
     * 证明按问题关键词判定意图不可靠，零调用检测已改为纯数字量驱动，
     * 不再要求问题命中"播放量/汇总"等词。</p>
     */
    private static final int ZERO_CALL_SIGNIFICANT_THRESHOLD = 2;

    /**
     * 流中零调用检测的大数值阈值（收尾版严于阈值 2）：
     * thinking 引用上轮历史数字（1~3 个）属正常规划，阈值 4 只拦截成组编造数据流
     * （实测事故 thinking 里一口气出现 14 个编造数字）。
     */
    private static final int STREAM_ZERO_CALL_THRESHOLD = 4;

    /**
     * 完成声称特征词：零工具调用时正文出现"已更新/已生效/验证通过/改完了"等状态性表述。
     *
     * <p>2026-10-26 事故（session 39d563c3）：模型 thinking 写完"执行 5 个 updateWidget……开始"
     * 后在 &lt;/thinking&gt; 处早停（0 调用 0 正文）；下一轮因历史原样带 thinking，模型把上轮
     * "计划"幻觉成"已执行"，输出"已更新/验证通过"的成功汇报。旧防线只查编造数字，
     * 查不出状态声称，故补此特征。限定同行/短距离避免误伤"尚未完成"等否定语境。</p>
     */
    private static final Pattern SUCCESS_CLAIM_PATTERN = Pattern.compile(
        "已[^。！？\\n]{0,8}(更新|生效|完成|保存|提交|应用|创建|恢复|删除|移除|修改|落库|落地)"
            + "|(更新|修改|保存|提交|执行|验证)(成功|通过)"
            + "|改完了|改好了");

    /** JSON 聚合解析的递归深度上限：防御异常深嵌套导致的无谓开销。 */
    private static final int JSON_AGGREGATE_MAX_DEPTH = 5;

    /** JSON 解析器（线程安全，静态复用）：容忍 result 尾部的非 JSON 文本（截断/后缀说明）。 */
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, false);

    private final FabricationGuardProperties properties;

    public ChatFabricationGuard(FabricationGuardProperties properties) {
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    /** 收尾时是否执行 grounding 数字溯源校验。 */
    public boolean isGroundingCheckEnabled() {
        return properties.isGroundingCheckEnabled();
    }

    // ======================== 第 1 层：流中伪调用检测（阻断级） ========================

    /**
     * 在累积正文中检测文本伪调用特征词。
     *
     * @param text      累积正文（随 chunk 增长）
     * @param fromIndex 上次已扫描到的偏移（调用方用 {@link #SCAN_OVERLAP} 维护游标），传 0 表示全文扫描
     * @return 命中结果；未命中返回 null
     */
    public PseudoCallHit detectTextualPseudoCall(StringBuilder text, int fromIndex) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int start = Math.max(0, Math.min(fromIndex, text.length() - 1));
        for (String phrase : PSEUDO_CALL_PHRASES) {
            int hit = text.indexOf(phrase, start);
            if (hit >= 0) {
                return new PseudoCallHit(hit, phrase);
            }
        }
        return null;
    }

    /**
     * 判断伪调用命中后是否还有纠偏重试额度。
     */
    public boolean hasCorrectionBudget(FabricationWatch watch) {
        return watch.getCorrectionCount().get() < properties.getMaxCorrectionRetries();
    }

    /**
     * 构造纠偏重试时注入的 SystemMessage 提示：明确告知模型"文本里模拟的调用无效"，要求真实发起工具调用。
     */
    public String buildCorrectionHint() {
        return "【系统纠偏指令（必须遵守）】你刚才的输出被系统检测到\"未真实调用工具就输出了模拟数据\""
            + "（在文本/思考中叙述\"假设返回\"\"我已真实调用\"等伪调用并给出虚构数值）。注意：\n"
            + "1. 你在文本中模拟/假设的调用与返回结果完全无效，系统已丢弃这些内容；\n"
            + "2. 你必须通过真实的工具调用机制（发起 tool_calls）获取数据，"
            + "拿到真实数据后应正常输出结论回答，不要无限继续调用工具；\n"
            + "3. 在拿到真实工具返回之前，绝对禁止输出任何具体数值；工具返回为空就如实说明未查到。\n"
            + "请基于真实工具返回重新完成用户的请求。";
    }

    // ======================== 第 2 层：收尾零调用检测（纠偏重试级） ========================

    /**
     * 构建历史溯源数字集：从本轮之前的对话消息（user + assistant）提取全部归一化数字。
     *
     * <p>2026-10-21 事故防复发：旧零调用检测只看"本轮零调用 + 正文多组大数字"，
     * 不看历史上下文——第三轮纯总结（正文全是前两轮已查到的历史数值）必然命中，
     * 被误拦后模型把纠偏指令理解为"历史数据不可信"全量重查 16 首歌打满上限。
     * 数字溯源（attribution，业界 grounded generation / citation 同思路）后：
     * 引用历史真实数据 → 豁免；查无出处的新数字 → 才计入编造判定，
     * "上一轮查过 A 类、本轮问 B 类直接编数字"的漏网场景仍能拦住。</p>
     *
     * <p>assistant 消息含 P1-E 落库的工具摘要（&lt;thinking&gt; 块内真实工具返回数字），
     * 历史数字天然包含"上轮工具真实返回"，无需单独拉工具日志。SystemMessage 不参与
     * （系统提示词里的规则数字如"8000 截断""30 秒"会污染豁免面）。</p>
     */
    public Set<String> buildHistoryNumberSet(List<org.springframework.ai.chat.messages.Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return Set.of();
        }
        Set<String> numbers = new HashSet<>();
        for (org.springframework.ai.chat.messages.Message message : messages) {
            if (!(message instanceof org.springframework.ai.chat.messages.UserMessage)
                    && !(message instanceof org.springframework.ai.chat.messages.AssistantMessage)) {
                continue;
            }
            collectFromOneSide(message.getText(), numbers);
        }
        return numbers;
    }

    /**
     * 剔除思考块文本：移除闭合与未闭合尾部的思考块（兼容 &lt;think&gt; 与 &lt;thinking&gt; 两种标签，
     * 项目工具摘要/模型输出实际使用 &lt;thinking&gt;）。
     *
     * <p>思考草稿常含估算/盘算数字（合法规划行为），溯源匹配不上会误触零调用拦截；
     * 零调用检测只针对最终正文。标签大小写与多余空白均容忍。</p>
     */
    String stripThinkingBlocks(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String stripped = text.replaceAll("(?is)<\\s*think(?:ing)?\\s*>.*?<\\s*/\\s*think(?:ing)?\\s*>", "");
        stripped = stripped.replaceAll("(?is)<\\s*think(?:ing)?\\s*>.*", "");
        return stripped;
    }

    /**
     * 零调用编造疑似检测（v2 数字溯源版）：本轮零工具调用（由调用方保证）
     * + 回答正文出现多组<b>无法从历史消息溯源</b>的大数值。
     *
     * <p>与旧版的区别：数字先查历史溯源集，命中（引用上轮真实结果/摘要）则豁免；
     * 只有"查无出处的新数字"达到阈值才判编造。跨轮总结与 B 类新数据编造两类场景同时正确。</p>
     *
     * <p>RAG 会话由调用方排除（回答引用文档数据合法），此处不重复判断。</p>
     */
    public boolean isZeroCallFabricationSuspected(String answerText, FabricationWatch watch) {
        if (answerText == null || answerText.isBlank()) {
            return false;
        }
        String visibleText = stripThinkingBlocks(answerText);
        if (visibleText.isBlank()) {
            return false;
        }
        int significantCount = 0;
        Matcher matcher = NUMBER_PATTERN.matcher(visibleText);
        while (matcher.find()) {
            if (isEmbeddedIdentifier(visibleText, matcher.start(), matcher.end())) {
                continue;
            }
            BigDecimal value = normalizeNumber(matcher.group(), visibleText, matcher.end());
            if (value == null || isYearNoise(matcher.group())) {
                continue;
            }
            if (value.compareTo(SMALL_NUMBER_THRESHOLD) < 0) {
                continue;
            }
            // 历史溯源豁免：数字能在历史消息（含上轮工具摘要）中找到出处 → 合法引用
            String key = value.stripTrailingZeros().toPlainString();
            if (watch != null && watch.isGroundedInHistory(key)) {
                continue;
            }
            if (++significantCount >= ZERO_CALL_SIGNIFICANT_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    /**
     * 零调用"完成声称"检测：剥掉思考块后的正文非空且命中完成声称特征词。
     *
     * <p>由调用方保证本轮确实零工具调用；RAG 会话由调用方排除（不涉及工具执行，
     * "已完成"指文档解读不在此列）。</p>
     */
    public boolean isCompletionClaimWithoutToolAction(String answerText) {
        if (answerText == null) {
            return false;
        }

        String visibleText = stripThinkingBlocks(answerText);

        return !visibleText.isBlank() && SUCCESS_CLAIM_PATTERN.matcher(visibleText).find();
    }

    /**
     * 可见正文是否为空：剥掉思考块后没有任何正文——thinking 早停事故的输出形态
     * （模型把话全写进思考里就停了），前端表现为"只转圈不出字"，同样需要拦截重试。
     */
    public boolean isBlankVisibleAnswer(String answerText) {
        if (answerText == null) {
            return true;
        }

        return stripThinkingBlocks(answerText).isBlank();
    }

    /** 思考块闭合标签对（非贪婪，用于整块摘除后再查残留开放标签）。 */
    private static final Pattern THINK_CLOSED_PAIR_PATTERN = Pattern.compile(
        "(?is)<\\s*think(?:ing)?\\s*>.*?<\\s*/\\s*think(?:ing)?\\s*>");

    /** 思考块开放标签（闭合块摘除后仍命中 → 存在未闭合思考块）。 */
    private static final Pattern THINK_OPEN_PATTERN = Pattern.compile("(?is)<\\s*think(?:ing)?\\s*>");

    /**
     * 流结束时思考块是否未闭合：去掉全部闭合思考块后仍残留开放标签，
     * 说明流在 thinking 内部早停/截断。
     *
     * <p>2026-10-27 事故（bug.md 样本）：模型输出闭合思考块 1 → 一句过渡正文 → 思考块 2
     * 写到一半流就正常结束（finish_reason=stop），厂商元信息无法区分"正常收尾"与"早停"。
     * "流结束时 thinking 未闭合"是早停的确定性结构特征——正常回答不会停在思考块里。</p>
     *
     * <p>兼容 &lt;think&gt; 与 &lt;thinking&gt; 两种标签（与 {@link #stripThinkingBlocks} 同口径）。</p>
     */
    public boolean isThinkingUnclosed(String answerText) {
        if (answerText == null || answerText.isBlank() || !answerText.contains("think")) {
            return false;
        }
        String withoutClosed = THINK_CLOSED_PAIR_PATTERN.matcher(answerText).replaceAll("");
        return THINK_OPEN_PATTERN.matcher(withoutClosed).find();
    }

    /**
     * 构造"完成声称/空正文"类零调用回答的纠偏重试提示：明确告知模型
     * 没调工具就声称完成属于虚假汇报，必须真实调用工具并读回结果核验。
     */
    public String buildCompletionClaimCorrectionHint() {
        return "【系统纠偏指令（必须遵守）】你刚才的输出被系统检测到\"未调用任何工具就声称任务已完成/已生效\""
            + "（或只输出了思考过程、没有实际回答），系统已丢弃本次输出。注意：\n"
            + "1. 你上一轮没有发起任何真实的工具调用（tool_calls），声称的\"已更新/已生效/验证通过\"均未发生；\n"
            + "2. 要完成用户请求，必须先通过真实的工具调用机制（发起 tool_calls）执行操作，"
            + "读取真实工具返回结果确认成功后，才能向用户汇报；\n"
            + "3. 绝对禁止在未调用工具的情况下声称任何操作已完成；工具返回为空或失败时如实说明。\n"
            + "请基于真实工具调用重新完成用户的请求。";
    }

    /**
     * 构造零调用编造疑似触发的纠偏重试提示（与伪调用版区分）：
     * 模型没有在文本里"模拟调用"（流中伪调用检测抓不到），而是直接省略工具调用输出编造数据。
     *
     * <p>2026-10-21 事故修复：旧提示只说"必须真实调用工具"，模型把纠偏理解为
     * "历史数据不可信"，把已查过的 16 首歌全部重查一遍打满上限。新提示明确
     * "历史数据可直接引用、禁止重复查询"，只对缺失部分补查。</p>
     *
     * <p>注意不使用 tool_choice=required 强制：Spring AI 工具循环的每次 follow-up 请求都会
     * 继承该设置，模型永远无法停止调用工具输出正文（实测 session a0dfebb1 撞上限）。</p>
     */
    public String buildZeroCallCorrectionHint() {
        return "【系统纠偏指令（必须遵守）】你刚才的回答中有具体数值无法追溯到任何真实数据来源"
            + "（既不在历史对话/工具摘要里，也没有本轮工具返回），属于编造，系统已丢弃本次回答。注意：\n"
            + "1. 历史对话与工具摘要中已包含的真实数据，直接引用作答即可，禁止重新调用工具查询已查过的内容；\n"
            + "2. 只有历史数据中不存在的部分，才通过真实的工具调用机制（发起 tool_calls）补查；"
            + "拿到真实数据后应正常输出结论回答，不要无限继续调用工具；\n"
            + "3. 回答中引用的每一个数字都必须来自历史对话/工具摘要（如实引用）或本轮真实工具返回；\n"
            + "4. 工具查不到就如实说明未查到，绝对禁止输出任何无来源的数值。\n"
            + "请重新完成用户的请求。";
    }

    /**
     * 流中零调用编造检测（v3 全量重扫）：从扫描基线（纠偏起点）起对当前累积文本
     * <b>整体</b>做 thinking 剥离后重新计数，绝对值替换 watch 上的计数；
     * 达到流中阈值时返回 true，由调用方确认真实工具调用记录为空后断流纠偏。
     *
     * <p>2026-10-22 实测修复（v2 增量剥离的跨帧 bug）：
     * 增量模式下 {@code <thinking>} 开始标签落在已扫描帧、数字落在当前帧时，
     * 对增量片段剥离匹配不到开始标签，思考内的规划数字（如"约22个月""sp_id 86/112/149"）
     * 被误计数触发误拦——纠偏后模型输出纯思考无工具调用，任务实际未完成。
     * 全量重扫保证思考块标签只要出现在基线之后就能被完整剥离；
     * 成本可控（正文 KB~几十 KB 量级，每帧正则扫描亚毫秒级）。</p>
     *
     * <p>与收尾版（阈值 2）的区别：流中版阈值取 4；基线由 watch 携带，
     * 纠偏重试后由调用方重置到新回答起点。历史溯源豁免同收尾版。</p>
     */
    public boolean detectZeroCallInStream(StringBuilder text, FabricationWatch watch) {
        if (text == null) {
            return false;
        }
        int scanBase = Math.max(0, watch.getZeroCallScanPos().get());
        if (scanBase >= text.length()) {
            return watch.getSignificantCount().get() >= STREAM_ZERO_CALL_THRESHOLD;
        }
        String visible = stripThinkingBlocks(text.substring(scanBase));
        int count = 0;
        Matcher matcher = NUMBER_PATTERN.matcher(visible);
        while (matcher.find()) {
            if (isEmbeddedIdentifier(visible, matcher.start(), matcher.end())) {
                continue;
            }
            BigDecimal value = normalizeNumber(matcher.group(), visible, matcher.end());
            if (value == null || isYearNoise(matcher.group())) {
                continue;
            }
            if (value.compareTo(SMALL_NUMBER_THRESHOLD) < 0) {
                continue;
            }
            // 历史溯源豁免：引用历史真实数据（含上轮工具摘要）不计入编造计数
            String key = value.stripTrailingZeros().toPlainString();
            if (watch.isGroundedInHistory(key)) {
                continue;
            }
            count++;
        }
        // 绝对值替换（非累加）：与剥离后的可见正文保持一致，thinking 数字不再残留
        watch.getSignificantCount().set(count);
        return count >= STREAM_ZERO_CALL_THRESHOLD;
    }

    // ======================== 第 3 层：grounding 数字溯源（非阻断指标） ========================

    /**
     * 数字溯源校验：回答侧数字与工具侧（args+result）数字集合比对。
     *
     * <p>放行规则：直接命中工具侧集合、pairwise sum/diff 派生集合（模型做合法加总/差值）、
     * 年份，以及历史溯源集（v2 新增：跨轮引用历史真实数据合法）。
     * 未放行数字按值域分桶：&lt;100 记 small（多为序号/TopN 噪声），≥100 记 significant（编造风险）。</p>
     *
     * @param answerText 完整回答文本
     * @param toolCalls  本轮真实工具调用记录
     * @param fromIndex  校验起点偏移（纠偏重试场景从新回答开始校验，未纠偏传 0）
     * @param watch      编造防线监听状态（提供历史溯源数字集；可为 null，null 时无历史豁免）
     */
    public GroundingResult checkGrounding(String answerText, List<ToolCallRecord> toolCalls, int fromIndex,
                                          FabricationWatch watch) {
        if (answerText == null || answerText.isBlank()) {
            return GroundingResult.empty();
        }
        Set<String> toolSide = new HashSet<>();
        List<BigDecimal> toolValues = new ArrayList<>();
        // 直接命中集：args+result 的文本数字（只用于比对，不进派生池——
        // skill 文档等文本噪声数字会挤占派生池名额，导致真正的统计字段无法参与两两运算）
        collectToolSideNumbers(toolCalls, toolSide);
        // 历史溯源集并入直接命中集：跨轮引用历史真实数据（含上轮工具摘要）不算可疑样本，
        // 否则纯总结轮的 grounding 事件全是误报噪声（2026-10-21 事故后回归观测会被淹没）
        if (watch != null) {
            toolSide.addAll(watch.getHistoryNumbers());
        }
        // JSON 数值字段值：进直接命中集 + 作为派生池（干净、精准），并按字段名跨记录聚合
        Map<String, BigDecimal> fieldSums = new HashMap<>();
        collectJsonFieldNumbers(toolCalls, toolSide, toolValues, fieldSums);

        // 合法派生集：字段值两两 sum/diff + 全量求和均值 + 亿/万换算 + 跨记录同字段聚合
        // 必须包一层 HashSet：buildDerivedSet 在工具数字不足 2 个时返回不可变 Set.of()，
        // 直接 add 会抛 UnsupportedOperationException，把正常完成的流炸成"主模型失败"（error=null 事故）
        Set<String> derived = new HashSet<>(buildDerivedSet(toolValues));
        for (BigDecimal sum : fieldSums.values()) {
            derived.add(sum.stripTrailingZeros().toPlainString());
        }

        String scanText = fromIndex > 0 && fromIndex < answerText.length()
            ? answerText.substring(fromIndex)
            : answerText;

        int checked = 0;
        int smallSuspicious = 0;
        int significantSuspicious = 0;
        List<String> significantSamples = new ArrayList<>();
        Matcher matcher = NUMBER_PATTERN.matcher(scanText);
        while (matcher.find()) {
            if (isEmbeddedIdentifier(scanText, matcher.start(), matcher.end())) {
                continue;
            }
            String raw = matcher.group();
            if (isYearNoise(raw)) {
                continue;
            }
            BigDecimal value = normalizeNumber(raw, scanText, matcher.end());
            if (value == null) {
                continue;
            }
            checked++;
            String key = value.stripTrailingZeros().toPlainString();
            if (toolSide.contains(key) || derived.contains(key)) {
                continue;
            }
            if (value.compareTo(SMALL_NUMBER_THRESHOLD) < 0) {
                smallSuspicious++;
            } else {
                significantSuspicious++;
                if (significantSamples.size() < 8) {
                    significantSamples.add(raw);
                }
            }
        }
        return new GroundingResult(checked, smallSuspicious, significantSuspicious, List.copyOf(significantSamples));
    }

    // ======================== P1-E：工具摘要入历史 ========================

    /**
     * 构建本轮工具真实返回的紧凑摘要文本（包在 &lt;thinking&gt; 中追加进落库正文）。
     *
     * <p>目的：真实工具返回不进对话历史（buildMessages 只带文本），下一轮模型看不到上轮真实数字，
     * 编造反而成为"阻力最小路径"。摘要随消息落库后，后续轮的历史消息里就有真实数字可引用。
     * 该文本只落库不走 SSE（用户本轮无感，历史回放里以折叠思考块呈现）。</p>
     *
     * @return 摘要文本；无 success 工具调用时返回 null
     */
    public String buildToolCallDigestText(List<ToolCallRecord> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return null;
        }
        StringBuilder digest = new StringBuilder();
        int included = 0;
        for (ToolCallRecord record : toolCalls) {
            if (included >= DIGEST_MAX_TOOLS) {
                break;
            }
            if (!"success".equals(record.getStatus())) {
                continue;
            }
            digest.append("- ").append(record.getName())
                .append("(args=").append(compact(record.getArgs(), DIGEST_ARGS_CHARS)).append(")：")
                .append(compact(effectiveResult(record), DIGEST_RESULT_CHARS)).append('\n');
            included++;
        }
        if (included == 0) {
            return null;
        }
        return "\n\n<thinking>【系统注：以下为本轮工具的真实返回摘要，后续对话引用数据时必须以这些真实数字为准，禁止改写或重新推算】\n"
            + digest + "</thinking>";
    }

    // ======================== 内部工具方法 ========================

    /**
     * 收集工具侧文本数字（args + result 截断窗口）进直接命中集。
     * 不进派生池：文本数字含大量噪声（日期、id、工具名内嵌数字），
     * 参与 pairwise 会造出无意义的"合法值"且挤占名额。
     */
    private void collectToolSideNumbers(List<ToolCallRecord> toolCalls, Set<String> toolSide) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return;
        }
        for (ToolCallRecord record : toolCalls) {
            collectFromOneSide(record.getArgs(), toolSide);
            collectFromOneSide(effectiveResult(record), toolSide);
        }
    }

    private void collectFromOneSide(String text, Set<String> toolSide) {
        if (text == null || text.isBlank()) {
            return;
        }
        String scanText = text.length() > TOOL_RESULT_SCAN_CHARS ? text.substring(0, TOOL_RESULT_SCAN_CHARS) : text;
        Matcher matcher = NUMBER_PATTERN.matcher(scanText);
        while (matcher.find()) {
            if (isEmbeddedIdentifier(scanText, matcher.start(), matcher.end())) {
                continue;
            }
            BigDecimal value = normalizeNumber(matcher.group(), scanText, matcher.end());
            if (value == null) {
                continue;
            }
            toolSide.add(value.stripTrailingZeros().toPlainString());
        }
    }

    /**
     * 构建合法派生值集合：工具数字 pairwise sum/diff + 全量求和 + 全量均值。
     * 模型对多渠道数据求和（如事故中真实求和 177,650,415，即 4 个渠道全量求和）属于合法派生，需放行。
     * 数字个数超限时放弃派生，避免 O(n²) 膨胀。
     */
    private Set<String> buildDerivedSet(List<BigDecimal> toolValues) {
        if (toolValues.size() < 2 || toolValues.size() > PAIRWISE_LIMIT) {
            return Set.of();
        }
        Set<String> derived = new HashSet<>();
        for (int i = 0; i < toolValues.size(); i++) {
            for (int j = i + 1; j < toolValues.size(); j++) {
                derived.add(toolValues.get(i).add(toolValues.get(j)).stripTrailingZeros().toPlainString());
                derived.add(toolValues.get(i).subtract(toolValues.get(j)).abs().stripTrailingZeros().toPlainString());
            }
        }
        // 全量求和（多渠道汇总最常见）与全量均值
        BigDecimal totalSum = BigDecimal.ZERO;
        for (BigDecimal value : toolValues) {
            totalSum = totalSum.add(value);
        }
        derived.add(totalSum.stripTrailingZeros().toPlainString());
        BigDecimal average = totalSum.divide(BigDecimal.valueOf(toolValues.size()), 4, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros();
        derived.add(average.toPlainString());
        // 亿/万换算近似值：模型常把大数写成"x.xx亿/x.xx万"，normalizeNumber 会换算成"值×倍数"，
        // 与工具原始值不相等，需把两种口径都加入派生集（1960084347 → 19.6亿 / 1960000000）
        for (BigDecimal value : toolValues) {
            if (value.compareTo(BigDecimal.valueOf(1_000_000)) >= 0) {
                BigDecimal yi = value.divide(BigDecimal.valueOf(100_000_000), 2, java.math.RoundingMode.HALF_UP);
                BigDecimal wan = value.divide(BigDecimal.valueOf(10_000), 2, java.math.RoundingMode.HALF_UP);
                derived.add(yi.stripTrailingZeros().toPlainString());
                derived.add(wan.stripTrailingZeros().toPlainString());
                derived.add(yi.multiply(BigDecimal.valueOf(100_000_000)).stripTrailingZeros().toPlainString());
                derived.add(wan.multiply(BigDecimal.valueOf(10_000)).stripTrailingZeros().toPlainString());
            }
        }
        return derived;
    }

    /**
     * 解析每条工具 result 的 JSON：数值字段值进直接命中集与派生池，同名字段跨记录求和进聚合表。
     *
     * <p>派生池只收 JSON 数值字段值（干净的统计值），skill 文档/工具描述等非 JSON 文本的
     * 噪声数字不会进入，保证两两运算覆盖真正的统计字段。
     * 典型场景：模型把 4 条渠道记录的 total_plays 求和（177,650,415），或用
     * total_plays − new_songs_plays 算存量播放（1,940,597,811）——都需放行。
     * result 非纯 JSON（截断/带后缀文本）时静默跳过。</p>
     */
    private void collectJsonFieldNumbers(List<ToolCallRecord> toolCalls, Set<String> toolSide,
                                         List<BigDecimal> toolValues, Map<String, BigDecimal> fieldSums) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return;
        }
        for (ToolCallRecord record : toolCalls) {
            String result = effectiveResult(record);
            if (result == null || result.isBlank()) {
                continue;
            }
            String scanText = result.length() > TOOL_RESULT_SCAN_CHARS
                ? result.substring(0, TOOL_RESULT_SCAN_CHARS) : result;
            JsonNode root = parseJsonQuietly(scanText);
            if (root != null) {
                collectJsonFieldValues(root, null, toolSide, toolValues, fieldSums, 0);
            }
        }
    }

    /** 从文本中定位首个 JSON 值（{ 或 [）并解析；解析失败返回 null（静默跳过，不影响溯源主流程）。 */
    private JsonNode parseJsonQuietly(String text) {
        int brace = text.indexOf('{');
        int bracket = text.indexOf('[');
        int start;
        if (brace < 0 && bracket < 0) {
            return null;
        } else if (brace < 0) {
            start = bracket;
        } else if (bracket < 0) {
            start = brace;
        } else {
            start = Math.min(brace, bracket);
        }
        try {
            return JSON_MAPPER.readTree(text.substring(start));
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 递归遍历 JSON 节点：数值字段进直接命中集/派生池/字段聚合表。
     * 对象字段以字段名为聚合键；数组元素沿用所属字段名（元素为纯数字时按字段求和，即数组求和）。
     */
    private void collectJsonFieldValues(JsonNode node, String fieldName, Set<String> toolSide,
                                        List<BigDecimal> toolValues, Map<String, BigDecimal> fieldSums, int depth) {
        if (node == null || depth > JSON_AGGREGATE_MAX_DEPTH) {
            return;
        }
        if (node.isNumber()) {
            BigDecimal value = node.decimalValue();
            String key = value.stripTrailingZeros().toPlainString();
            toolSide.add(key);
            if (fieldName != null) {
                fieldSums.merge(fieldName, value, BigDecimal::add);
            }
            if (toolValues.size() < PAIRWISE_LIMIT) {
                toolValues.add(value);
            }
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                collectJsonFieldValues(entry.getValue(), entry.getKey(), toolSide, toolValues, fieldSums, depth + 1);
            }
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                collectJsonFieldValues(child, fieldName, toolSide, toolValues, fieldSums, depth + 1);
            }
        }
    }

    /**
     * 溯源与摘要使用的工具结果文本：fullResult（模型实际所见，8000 截断口径）优先，
     * 兼容未设置 fullResult 的旧数据回落 result（约 200 字符展示口径）。
     */
    private String effectiveResult(ToolCallRecord record) {
        String full = record.getFullResult();
        return full != null && !full.isBlank() ? full : record.getResult();
    }

    /**
     * 数字 token 是否为标识符的嵌入片段：紧贴 ASCII 字母或 # 的数字
     * （如色值 #5470c6 中的 5470、sha256 中的 256、utf8 中的 8）不是统计值，跳过不参与比对。
     * 中文字符不算（"共67,797,649次""9月"是正常数据引用）。
     */
    private boolean isEmbeddedIdentifier(String text, int start, int end) {
        if (start > 0) {
            char prev = text.charAt(start - 1);
            if ((Character.isLetter(prev) && prev < 128) || prev == '#') {
                return true;
            }
        }
        if (end < text.length()) {
            char next = text.charAt(end);
            if (Character.isLetter(next) && next < 128) {
                return true;
            }
        }
        return false;
    }

    /**
     * 归一化一个数字 token：去掉千分位逗号，处理"万/亿"后缀换算。
     * 解析失败返回 null（调用方跳过该 token）。
     */
    private BigDecimal normalizeNumber(String raw, String text, int end) {
        String cleaned = raw.replace(",", "");
        BigDecimal value;
        try {
            value = new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
        // 检查数字后（允许空格/冒号）是否跟"万/亿"单位，换算成等价绝对值
        int suffixIndex = end;
        while (suffixIndex < text.length() && (text.charAt(suffixIndex) == ' ' || text.charAt(suffixIndex) == '：'
                || text.charAt(suffixIndex) == ':')) {
            suffixIndex++;
        }
        if (suffixIndex < text.length()) {
            char unit = text.charAt(suffixIndex);
            if (unit == '万') {
                value = value.multiply(BigDecimal.valueOf(10_000));
            } else if (unit == '亿') {
                value = value.multiply(BigDecimal.valueOf(100_000_000));
            }
        }
        return value;
    }

    /** 年份噪声判定：纯 4 位整数且落在 1900~2100 → 视为日期年份，不参与比对。 */
    private boolean isYearNoise(String raw) {
        if (!YEAR_PATTERN.matcher(raw).matches()) {
            return false;
        }
        int value = Integer.parseInt(raw);
        return value >= 1900 && value <= 2100;
    }

    /** 摘要字段的紧凑化：去换行 + 截断。 */
    private String compact(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > maxChars ? flat.substring(0, maxChars) + "..." : flat;
    }
}
