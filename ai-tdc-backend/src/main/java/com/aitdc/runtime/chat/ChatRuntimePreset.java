package com.aitdc.runtime.chat;

/**
 * 聊天运行时预设。
 *
 * <p>一个预设定义"一次会话用什么模型策略、挂哪些工具、要不要 RAG/历史"。
 * 对标方案 §4.1：Definition / Provider / Consumer 三段式里的 Definition。</p>
 *
 * <p>当前提供五套预设：
 * <ul>
 *   <li><b>chat-standard</b>：标准聊天，全部静态工具 + 动态权限工具 + 历史消息</li>
 *   <li><b>chat-restricted</b>：受限模式，只挂动态权限工具，不挂静态工具；
 *       适用于给某些用户/角色开放受限能力</li>
 *   <li><b>deep-research</b>：深度思考模式，标准工具 + 研究工具（联网搜索/数据库直查）
 *       + 研究方法论系统提示 + thinking 推理参数</li>
 *   <li><b>rag-debug</b>：RAG 调试模式，全工具 + RAG 上下文 + 历史消息，
 *       事件流详细记录检索轨迹；适用于排查 RAG 召回质量问题</li>
 *   <li><b>eval-replay</b>：评测回放模式，禁用工具 + 禁用历史 + 禁用 RAG，
 *       保证同输入同输出，便于回归测试</li>
 *   <li><b>workflow-analysis</b>：多 Agent 工作流模式，走 sequentialWorkflow
 *       （数据分析 → 营销策略），不挂聊天工具，不走 RAG；workflowType=sequential/supervisor</li>
 * </ul>
 *
 * @param name              预设名（唯一标识，用于事件流和日志）
 * @param enableStaticTools 是否挂载静态工具（TdcTools 等 16 个）
 * @param enableDynamicTools 是否挂载按用户权限生成的动态工具
 * @param enableRag         是否启用 RAG 上下文（与 kbIds 共同决定是否检索）
 * @param enableHistory     是否加载历史消息
 * @param ragTopK           RAG 召回条数，仅 enableRag=true 时生效
 * @param workflowType      工作流类型：null=不走工作流（走普通聊天），
 *                          "sequential"/"supervisor" 走对应 LangGraph4j 图
 * @param enableResearchTools 是否挂载研究工具（webSearch 联网搜索 + 数据库直查三件套）；
 *                          仅深度思考（deep-research）预设开启，普通模式不可见
 */
public record ChatRuntimePreset(
        String name,
        boolean enableStaticTools,
        boolean enableDynamicTools,
        boolean enableRag,
        boolean enableHistory,
        int ragTopK,
        String workflowType,
        boolean enableResearchTools) {

    /** 标准聊天：全工具 + 历史，不强制 RAG（由 kbIds 决定是否检索），无研究工具 */
    public static ChatRuntimePreset standard() {
        return new ChatRuntimePreset("chat-standard", true, true, true, true, 4, null, false);
    }

    /** 受限模式：只动态权限工具，无静态工具 */
    public static ChatRuntimePreset restricted() {
        return new ChatRuntimePreset("chat-restricted", false, true, true, true, 4, null, false);
    }

    /** 深度思考：标准工具 + 研究工具（联网搜索/数据库直查）+ 历史，RAG 由 kbIds 决定 */
    public static ChatRuntimePreset deepResearch() {
        return new ChatRuntimePreset("deep-research", true, true, true, true, 4, null, true);
    }

    /** RAG 调试：全工具 + RAG + 历史 + 召回 topK 提到 6 便于观察 */
    public static ChatRuntimePreset ragDebug() {
        return new ChatRuntimePreset("rag-debug", true, true, true, true, 6, null, false);
    }

    /** 评测回放：禁用工具/历史/RAG，保证同输入同输出 */
    public static ChatRuntimePreset evalReplay() {
        return new ChatRuntimePreset("eval-replay", false, false, false, false, 0, null, false);
    }

    /**
     * 工作流分析：走多 Agent 工作流（默认 sequential），
     * 不挂聊天工具，不走 RAG，复用主链路的事件流与历史落库。
     *
     * @param workflowType "sequential" 或 "supervisor"，为空/null 默认 "sequential"
     */
    public static ChatRuntimePreset workflowAnalysis(String workflowType) {
        String type = (workflowType == null || workflowType.isBlank()) ? "sequential" : workflowType;
        return new ChatRuntimePreset("workflow-analysis", false, false, false, false, 0, type, false);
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
            case "workflow-analysis" -> workflowAnalysis("sequential");
            default -> standard();
        };
    }
}
