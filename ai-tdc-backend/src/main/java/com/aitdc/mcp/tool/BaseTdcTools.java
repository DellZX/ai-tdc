package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 所有 center-data 工具类的公共基类。
 * 提供日志记录、参数构建等通用方法，子类只需关注 @Tool 方法的业务逻辑。
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/xxx 即可。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
public abstract class BaseTdcTools {

    /**
     * 全局渠道枚举文案（编译期常量，可被 @ToolParam description 直接引用）。
     * 所有 plat_id 类参数描述统一引用此常量，防止各工具出现多套编号体系导致 LLM 传错平台 ID。
     */
    public static final String PLAT_ID_ENUM =
            "平台ID（必填）。渠道枚举：86=TME, 112=网易云音乐, 508=汽水音乐, 341=华为音乐, "
                    + "75=AppleMusic, 98=Spotify, 102=Youtube, 149=抖音, 132=咪咕音乐";

    /**
     * 平台内部编号枚举文案（编译期常量）。
     * 与 center-data 的 com.centerdata.model.Plat 枚举一一对应（43 个成员），
     * 使用 Plat.valueOf(platId) 系接口的 plat_id 参数统一引用此常量，防止再出现多套编号描述。
     */
    public static final String PLAT_INTERNAL_ENUM =
            "平台内部编号（Plat 枚举，非全局渠道ID，勿与 86/112 等渠道枚举混用）："
                    + "1=QQ(QQ音乐), 2=DMH, 3=NETEASE(网易云音乐), 4=SHOWSTART(秀动), 5=OWHAT, 6=WEIBO(微博), "
                    + "7=DOUYIN(抖音), 8=KUWO(酷我音乐), 9=KUGOU(酷狗音乐), 10=MORETICKETS, 11=PIAONIU(票牛), "
                    + "12=DAMAI(大麦), 13=XIAMI(虾米), 14=KUAISHOU(快手), 15=BILLBOARD(公告牌), 16=YO_BANG, "
                    + "17=BAIDU_INDEX(百度指数), 18=BILIBILI(B站), 19=XIAOHONGSHU(小红书), 20=MGTV(芒果TV), "
                    + "21=DOUBAN(豆瓣), 22=DOUBAN_MOVIE, 23=DOUBAN_MUSIC, 24=DOUBAN_SITE, "
                    + "25=SPOTIFY, 26=YOUTUBE(YouTube), 27=INSTAGRAM, 28=SOUND_CLOUD(SoundCloud), 29=FACEBOOK, "
                    + "30=I_TUNES(iTunes), 31=AMAZON(亚马逊), 32=DEEZER, 33=LAST_FM(Last.fm), 34=SONGKICK, "
                    + "35=CHARTMETRIC, 36=DMH_B2B, 37=MIGU(咪咕音乐), 38=TDC, 39=QIANQIAN(千千音乐), 40=URBAN, "
                    + "41=SSPUB_CP, 42=QISHUI(汽水音乐), 43=TME(腾讯音乐)";

    /**
     * 日期区间半开区间提示（编译期常量）。
     * end 参数描述统一追加，避免 LLM 引导用户传同日 start=end 导致后端按 &lt; 处理查出 0 行。
     */
    public static final String DATE_RANGE_HALF_OPEN_NOTE =
            "（半开区间，不含当日；查单日数据请传次日日期）";

    /**
     * 零起始页码警示（编译期常量）。
     * 页码从 0 开始的接口统一追加，避免 LLM 按主流 1 起始习惯传错首页页码。
     */
    public static final String PAGE_ZERO_BASED_NOTE =
            "注意：页码从 0 开始（非 1），首页传 0";

    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected final TdcApiClient tdcApiClient;
    protected final McpToolLogService mcpToolLogService;

    protected BaseTdcTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        this.tdcApiClient = tdcApiClient;
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 执行 GET 请求并记录调用日志。
     */
    protected String executeGet(String toolName, String path, Map<String, String> params) {
        String input = params == null ? "" : params.toString();
        return executeWithLog(toolName, input, () -> {
            if (params == null || params.isEmpty()) {
                return tdcApiClient.get(path);
            }
            return tdcApiClient.get(path, params);
        });
    }

    /**
     * 执行 POST 请求并记录调用日志。
     */
    protected String executePost(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.post(path, body));
    }

    /**
     * 执行 POST 请求，参数以 query string 传递（后端用 @RequestParam 接收）。
     */
    protected String executePostQuery(String toolName, String path, Map<String, String> params) {
        String input = params == null ? "" : params.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.postWithQueryParams(path, params));
    }

    /**
     * 执行 PUT 请求并记录调用日志。
     */
    protected String executePut(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.put(path, body));
    }

    /**
     * 执行 DELETE 请求并记录调用日志。
     */
    protected String executeDelete(String toolName, String path) {
        return executeWithLog(toolName, path, () -> tdcApiClient.delete(path));
    }

    /**
     * 执行带 body 的 DELETE 请求并记录调用日志。
     */
    protected String executeDelete(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.delete(path, body));
    }

    /**
     * 执行工具并记录调用日志。日志记录失败不影响工具调用结果。
     */
    protected String executeWithLog(String toolName, String input, Supplier<String> action) {
        long start = System.currentTimeMillis();
        try {
            String result = action.get();
            safeLog(toolName, input, result, "success", System.currentTimeMillis() - start, null);
            return result;
        } catch (RuntimeException e) {
            safeLog(toolName, input, null, "failed", System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    /**
     * 构建参数 Map（snake_case key）。
     * 仅当 value 不为 null 时才放入，避免传输无意义参数。
     */
    protected Map<String, String> params() {
        return new HashMap<>();
    }

    /**
     * 向 params 中放入非 null 值。
     */
    protected void putIfNotNull(Map<String, String> params, String key, Object value) {
        if (value != null) {
            params.put(key, String.valueOf(value));
        }
    }

    /**
     * 把大模型传入的 ID 序列字符串解析为 Set<Integer>，供 @RequestBody Set<Integer> 直传。
     * 兼容两种格式："1,2,3" 或 "[1,2,3]"。为空（null/空白/空数组）返回 null。
     */
    protected Set<Integer> parseIntSet(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.matches("\\[.*\\]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        if (cleaned.isEmpty()) {
            return null;
        }
        Set<Integer> result = new LinkedHashSet<>();
        for (String part : cleaned.split(",")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                result.add(Integer.valueOf(s));
            }
        }
        return result;
    }

    /**
     * 把大模型传入的字符串序列解析为 List<String>，供 @RequestBody List<String> 直传。
     * 兼容两种格式："a,b" 或 "[\"a\",\"b\"]"。为空返回 null。
     */
    protected List<String> parseStringList(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        // JSON 数组形式 ["a","b"]，去掉方括号与引号
        if (cleaned.startsWith("[")) {
            cleaned = cleaned.substring(1, cleaned.lastIndexOf(']'));
        }
        List<String> result = new ArrayList<>();
        for (String part : cleaned.split(",")) {
            String s = part.trim().replace("\"", "").replace("'", "");
            if (!s.isEmpty()) {
                result.add(s);
            }
        }
        return result.isEmpty() ? null : result;
    }

    /**
     * 安全记录工具调用日志，失败时仅打印 warn 不抛出异常。
     */
    private void safeLog(String toolName, String input, String output,
                          String status, long costMs, String errorMsg) {
        try {
            mcpToolLogService.log(toolName, input, output, status, costMs, "ChatClient", errorMsg);
        } catch (RuntimeException e) {
            log.warn("记录工具调用日志失败: toolName={}, error={}", toolName, e.getMessage());
        }
    }
}
