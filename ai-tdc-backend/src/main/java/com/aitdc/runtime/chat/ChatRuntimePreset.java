package com.aitdc.runtime.chat;

/**
 * 聊天运行时预设。
 *
 * <p>一个预设定义"一次会话用什么模型策略、挂哪些工具、要不要 RAG/历史"。
 * 对标方案 §4.1：Definition / Provider / Consumer 三段式里的 Definition。</p>
 *
 * <p>权限模型（2026-10-26 自定义看板重构）：数据库四件套（searchTables/
 * listDbTables/describeTable/queryDb）+ propose_widget 与功能权限解耦，
 * <b>全体登录会话挂载</b>，能查什么由表授权（ai_td_table_grant ∪ whitelisted
 * 基线）实时决定；深度思考回归本意 = 思考级别开关（推理模型 + 联网搜索，
 * 联网搜索有额外开支仍需 ai-tdc:deep-thinking 权限）。</p>
 *
 * <p>当前提供六套预设：
 * <ul>
 *   <li><b>chat-standard</b>：标准聊天，全部静态工具 + 数据库工具 + 动态权限工具 + 历史消息</li>
 *   <li><b>chat-restricted</b>：受限模式，只挂动态权限工具与数据库工具，不挂静态工具；
 *       适用于给某些用户/角色开放受限能力</li>
 *   <li><b>deep-research</b>：深度思考模式，标准工具 + 联网搜索
 *       + 研究方法论系统提示 + thinking 推理参数（需 ai-tdc:deep-thinking 权限）</li>
 *   <li><b>rag-debug</b>：RAG 调试模式，全工具 + RAG 上下文 + 历史消息，
 *       事件流详细记录检索轨迹；适用于排查 RAG 召回质量问题</li>
 *   <li><b>eval-replay</b>：评测回放模式，禁用工具 + 禁用历史 + 禁用 RAG，
 *       保证同输入同输出，便于回归测试</li>
 *   <li><b>requirement-mining</b>：需求/缺陷澄清模式，只挂需求提交工具
 *       （submit_requirement），不挂静态/动态/数据库工具——工具面刻意收窄为
 *       单一出口，防止澄清 agent 乱跑；用于悬浮球「提需求/提Bug」功能点</li>
 * </ul></p>
 *
 * @param name              预设名（唯一标识，用于事件流和日志）
 * @param enableStaticTools 是否挂载静态工具（技能/沙箱/文档/用户记忆/飞书协作等 AI 能力类；业务工具已退役走注册中心动态链路）
 * @param enableDynamicTools 是否挂载按用户权限生成的动态工具
 * @param enableRag         是否启用 RAG 上下文（与 kbIds 共同决定是否检索）
 * @param enableHistory     是否加载历史消息
 * @param ragTopK           RAG 召回条数，仅 enableRag=true 时生效
 * @param enableDbTools     是否挂载数据库工具（searchTables/listDbTables/describeTable/
 *                          queryDb + propose_widget 看板提案 + 看板管理）；与功能权限解耦，
 *                          能查的表由表授权实时决定，标准/受限/深度思考/RAG调试均开启；
 *                          单一出口预设（需求澄清/找人）与评测回放保持关闭
 * @param enableWebSearch   是否挂载联网搜索（webSearch，有额外模型开支）；
 *                          仅深度思考（deep-research）预设开启，其余预设不可见
 * @param enableRequirementTools 是否挂载需求提交工具（submit_requirement）；
 *                          仅需求澄清（requirement-mining）预设开启，其余预设不可见
 * @param enableHumanBridgeTools 是否挂载人工桥接工具（bridge_to_human 建群拉人）；
 *                          仅找人（human-bridge）预设开启，其余预设不可见
 */
public record ChatRuntimePreset(
        String name,
        boolean enableStaticTools,
        boolean enableDynamicTools,
        boolean enableRag,
        boolean enableHistory,
        int ragTopK,
        boolean enableDbTools,
        boolean enableWebSearch,
        boolean enableRequirementTools,
        boolean enableHumanBridgeTools) {

    /** 标准聊天：全工具（含数据库工具）+ 历史，不强制 RAG（由 kbIds 决定是否检索），无联网搜索 */
    public static ChatRuntimePreset standard() {
        return new ChatRuntimePreset("chat-standard", true, true, true, true, 4, true, false, false, false);
    }

    /** 受限模式：动态权限工具 + 数据库工具，无静态工具 */
    public static ChatRuntimePreset restricted() {
        return new ChatRuntimePreset("chat-restricted", false, true, true, true, 4, true, false, false, false);
    }

    /** 深度思考：标准工具 + 数据库工具 + 联网搜索 + 历史，RAG 由 kbIds 决定（需 deep-thinking 权限） */
    public static ChatRuntimePreset deepResearch() {
        return new ChatRuntimePreset("deep-research", true, true, true, true, 4, true, true, false, false);
    }

    /** RAG 调试：全工具 + RAG + 历史 + 召回 topK 提到 6 便于观察 */
    public static ChatRuntimePreset ragDebug() {
        return new ChatRuntimePreset("rag-debug", true, true, true, true, 6, true, false, false, false);
    }

    /** 评测回放：禁用工具/历史/RAG，保证同输入同输出 */
    public static ChatRuntimePreset evalReplay() {
        return new ChatRuntimePreset("eval-replay", false, false, false, false, 0, false, false, false, false);
    }

    /** 需求澄清：只挂 submit_requirement 单一出口，禁用其余全部工具，保留历史支持多轮澄清 */
    public static ChatRuntimePreset requirementMining() {
        return new ChatRuntimePreset("requirement-mining", false, false, false, true, 0, false, false, true, false);
    }

    /** 找人桥接：只挂 bridge_to_human 单一出口（AI 汇总问题确认后建群拉人），保留历史支持多轮汇总 */
    public static ChatRuntimePreset humanBridge() {
        return new ChatRuntimePreset("human-bridge", false, false, false, true, 0, false, false, false, true);
    }

    /**
     * 按预设名解析预设对象；name 为 null/空/未知时返回 standard。
     */
    public static ChatRuntimePreset of(String name) {
        if (name == null || name.isBlank()) {
            return standard();
        }
        return switch (name) {
            case "chat-restricted" -> restricted();
            case "deep-research" -> deepResearch();
            case "rag-debug" -> ragDebug();
            case "eval-replay" -> evalReplay();
            case "requirement-mining" -> requirementMining();
            case "human-bridge" -> humanBridge();
            default -> standard();
        };
    }
}
