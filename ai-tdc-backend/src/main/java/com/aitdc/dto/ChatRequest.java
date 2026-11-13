package com.aitdc.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 聊天请求。
 *
 * @param message        用户消息
 * @param conversationId 会话 id，为空则后端生成新会话
 * @param kbIds          RAG 知识库 id 列表，非空时启用 RAG 上下文
 * @param preset         运行时预设名，可选；为空时由后端按 thinking/kbIds 自动推断
 *                       （thinking=true 用 deep-research，有 kbIds 用 rag-debug，否则 chat-standard）
 *                       可选值：chat-standard / chat-restricted / deep-research / rag-debug / eval-replay / requirement-mining
 * @param model          模型名，可选；为空时用全局默认模型（OPENAI_MODEL 配置）。
 *                       用于前端"切换模型重试"：某模型调用失败时用户可换模型重新发送
 * @param thinking       深度思考模式，可选；true 时切 deep-research 预设
 *                       （联网搜索 + 数据库直查研究工具 + 研究方法论提示）
 *                       并向 DeepSeek 请求注入 thinking=enabled 推理参数
 * @param pageRoute      悬浮球携带的前端当前路由（如 /lab/dmh-data/track-mkt-kpi/new），可选；
 *                       命中页面字典时把页面说明与数据口径注入 system prompt
 * @param attachmentIds  用户上传附件 id 列表，可选；后端按文件类型分流注入上下文
 *                       （图片转写/小文本直读/文档抽取/大表格落沙箱）
 */
public record ChatRequest(
        @NotBlank(message = "message不能为空")
        @Size(max = 20000, message = "message长度不能超过20000")
        String message,
        @Size(max = 100, message = "conversationId长度不能超过100")
        String conversationId,
        List<@Positive Long> kbIds,
        @Pattern(regexp = "^$|^(chat-standard|chat-restricted|deep-research|rag-debug|eval-replay|requirement-mining|human-bridge)$",
                 message = "preset 只能是 chat-standard / chat-restricted / deep-research / rag-debug / eval-replay / requirement-mining / human-bridge")
        String preset,
        @Pattern(regexp = "^$|^[A-Za-z0-9._/\\-]{1,64}$",
                 message = "model 只能包含字母/数字/点/下划线/连字符/斜杠，最长64")
        String model,
        Boolean thinking,
        @Size(max = 100, message = "skill长度不能超过100")
        @Pattern(regexp = "^$|^@?[A-Za-z0-9_\\-]{1,100}$",
                 message = "skill 只能以字母/数字/下划线/连字符组成，最长100")
        String skill,
        @Size(max = 200, message = "pageRoute长度不能超过200")
        String pageRoute,
        @Size(max = 64, message = "fabActionKey长度不能超过64")
        @Pattern(regexp = "^$|^[a-z0-9][a-z0-9-]{1,63}$",
                 message = "fabActionKey只能包含小写字母/数字/连字符，2-64位")
        String fabActionKey,
        @Size(max = 10, message = "attachmentIds最多10个")
        List<@Positive Long> attachmentIds) {

    /**
     * 兼容老调用方：不传 preset 时默认 null，由后端自动推断。
     */
    public ChatRequest(String message, String conversationId, List<Long> kbIds) {
        this(message, conversationId, kbIds, null, null, null, null, null, null, null);
    }

    /**
     * 飞书桥接等内部调用方：支持指定深度思考开关，其余字段默认 null（preset 由后端按 thinking 推断）。
     */
    public ChatRequest(String message, String conversationId, List<Long> kbIds, Boolean thinking) {
        this(message, conversationId, kbIds, null, null, thinking, null, null, null, null);
    }
}
