package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.service.feishu.FeishuDocMarkdownConverter;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 飞书协作工具集（应用身份）。
 *
 * <p>让 AI 会话直接操作飞书：创建/读取文档、多维表格读写、给同事授权、发消息。
 * 所有操作以飞书应用身份执行；文档创建后自动把 full_access 授权给当前对话用户，
 * 达到"用户自己创建"的使用体验（文档在飞书"共享"中可见、可编辑、可转发）。</p>
 *
 * <p>权限模型：文档/表格归属应用，通过 drive 权限接口授权给具体用户；
 * 用户个人资源（个人日历/邮箱/个人云盘）应用身份不可见，不在本工具集范围内。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@Component
public class FeishuTools {

    private static final Logger log = LoggerFactory.getLogger(FeishuTools.class);

    private final FeishuService feishuService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public FeishuTools(FeishuService feishuService) {
        this.feishuService = feishuService;
    }

    /**
     * 创建飞书文档并写入内容，自动授权当前用户完全访问权限。
     */
    @Tool(description = "创建一篇新的飞书文档并写入内容，文档会自动授予当前用户完全访问权限（用户可在飞书\"共享\"中看到并编辑）。"
            + "适用于：用户要求把分析结果、总结、方案等整理成飞书文档时。"
            + "参数：title（文档标题）、content（Markdown 格式正文，支持标题/列表/表格/加粗等样式，可为空）。"
            + "返回文档链接，直接把链接告知用户即可。")
    public String createDocument(
            @ToolParam(description = "文档标题") String title,
            @ToolParam(required = false, description = "文档正文，Markdown 格式：# 标题（1~6 级）、- 列表、1. 有序列表、"
                    + "- [ ] 待办、> 引用、```代码块```、--- 分割线、| a | b | 表格（超 20 行 8 列自动截取）、"
                    + "**加粗**、*斜体*、`行内代码`、[链接](url)；为空则只创建空文档") String content) {
        try {
            if (title == null || title.isBlank()) {
                return buildErrorJson("文档标题不能为空");
            }

            // 文档统一落在根文件夹下的 ai-tdc 专属子文件夹（不存在自动创建），
            // 禁止直接散落在媒介部根目录（2026-10-27 用户反馈）
            String documentId = feishuService.createDocument(title.trim(), feishuService.resolveAiTdcFolder());

            // 正文：Markdown 解析为飞书块（标题/列表/表格等），识别不了的行按普通段落写入
            int blockCount = 0;
            if (content != null && !content.isBlank()) {
                feishuService.appendDocumentMarkdown(documentId, content);
                blockCount = FeishuDocMarkdownConverter.parse(content).size();
            }

            // 授权当前对话用户 full_access（邮箱查不到 open_id 时不阻断创建，仅提示）
            String grantedTo = grantToCurrentUser(documentId, "docx");

            log.info("createDocument ok: title={}, doc={}, blocks={}, grantedTo={}",
                title, documentId, blockCount, grantedTo);
            return buildDocResult("文档已创建并授权", documentId, grantedTo, blockCount);
        } catch (Exception e) {
            log.error("createDocument failed: title={}", title, e);
            return buildErrorJson("创建文档失败: " + e.getMessage());
        }
    }

    /**
     * 读取飞书文档正文。
     */
    @Tool(description = "读取一篇飞书文档的纯文本正文。适用于：用户发来文档链接要求总结、分析、核对内容时。"
            + "参数 documentLink 支持完整链接（如 https://xxx.feishu.cn/docx/xxxx）或纯文档 token。")
    public String readDocument(
            @ToolParam(description = "飞书文档链接或文档 token") String documentLink) {
        try {
            String documentId = extractFileToken(documentLink);
            if (documentId == null) {
                return buildErrorJson("无法从入参解析文档 token，请提供完整文档链接");
            }
            String content = feishuService.getDocumentRawContent(documentId);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("document_id", documentId);
            node.put("content", content);
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("readDocument failed: link={}", documentLink, e);
            return buildErrorJson("读取文档失败: " + e.getMessage());
        }
    }

    /**
     * 向已有飞书文档追加内容。
     */
    @Tool(description = "向一篇已有的飞书文档末尾追加 Markdown 内容（支持标题/列表/表格/加粗等样式）。"
            + "适用于：用户要求在文档里补充内容、追加章节时。"
            + "参数 documentLink 支持完整链接或纯文档 token。")
    public String appendDocument(
            @ToolParam(description = "飞书文档链接或文档 token") String documentLink,
            @ToolParam(description = "要追加的正文，Markdown 格式：# 标题（1~6 级）、- 列表、1. 有序列表、"
                    + "- [ ] 待办、> 引用、```代码块```、--- 分割线、| a | b | 表格（超 20 行 8 列自动截取）、"
                    + "**加粗**、*斜体*、`行内代码`、[链接](url)") String content) {
        try {
            String documentId = extractFileToken(documentLink);
            if (documentId == null) {
                return buildErrorJson("无法从入参解析文档 token，请提供完整文档链接");
            }
            if (content == null || content.isBlank()) {
                return buildErrorJson("追加内容不能为空");
            }
            feishuService.appendDocumentMarkdown(documentId, content);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("document_id", documentId);
            node.put("appended_blocks", FeishuDocMarkdownConverter.parse(content).size());
            node.put("message", "内容已追加到文档末尾");
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("appendDocument failed: link={}", documentLink, e);
            return buildErrorJson("追加内容失败: " + e.getMessage());
        }
    }

    /**
     * 把飞书文档/多维表格授权给指定同事。
     */
    @Tool(description = "把一篇飞书文档或多维表格授权给指定同事。"
            + "适用于：用户要求把刚生成的文档/表格分享给某位同事时。"
            + "参数：documentLink（文档或表格链接/token）、email（对方公司邮箱）、"
            + "perm（权限级别，full_access=完全权限/edit=可编辑/view=仅查看，不传默认 full_access）。")
    public String grantDocumentPermission(
            @ToolParam(description = "飞书文档或多维表格链接（或 token）") String documentLink,
            @ToolParam(description = "对方公司邮箱，如 zhangsan@taihe.com") String email,
            @ToolParam(required = false, description = "权限级别：full_access / edit / view，默认 full_access") String perm) {
        try {
            String fileToken = extractFileToken(documentLink);
            if (fileToken == null) {
                return buildErrorJson("无法从入参解析文件 token，请提供完整链接");
            }
            if (email == null || !email.contains("@")) {
                return buildErrorJson("邮箱格式不正确");
            }
            String permLevel = normalizePerm(perm);

            Map<String, String> idMap = feishuService.getOpenIdsByEmails(List.of(email));
            String openId = idMap.get(email);
            if (openId == null) {
                return buildErrorJson("在飞书找不到该邮箱对应的用户，请确认邮箱是否正确: " + email);
            }
            feishuService.grantFilePermission(fileToken, "docx", "openid", openId, permLevel);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("file_token", fileToken);
            node.put("granted_email", email);
            node.put("perm", permLevel);
            node.put("message", "已授权并通知对方");
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("grantDocumentPermission failed: link={}", documentLink, e);
            return buildErrorJson("授权失败: " + e.getMessage());
        }
    }

    /**
     * 读取飞书多维表格记录。
     */
    @Tool(description = "读取飞书多维表格（Bitable）数据表的记录。"
            + "适用于：用户要求查看需求单、数据表格里的内容时。"
            + "参数：baseLink 支持多维表格完整链接（自动解析 app_token）或纯 app_token；"
            + "tableId 为数据表 id（链接 table= 参数，如 tblDUEbefmhjb7PZ）；"
            + "maxRows 最多读取行数（默认 20，上限 100）。")
    public String listBitableRecords(
            @ToolParam(description = "多维表格链接或 app_token") String baseLink,
            @ToolParam(description = "数据表 table_id，如 tblDUEbefmhjb7PZ") String tableId,
            @ToolParam(required = false, description = "最多读取行数，默认 20，上限 100") Integer maxRows) {
        try {
            String[] resolved = parseBitableRef(baseLink, tableId);
            if (resolved == null) {
                return buildErrorJson("无法解析多维表格 app_token，请提供完整表格链接或 app_token");
            }
            int limit = maxRows == null || maxRows <= 0 ? 20 : Math.min(maxRows, 100);
            List<ObjectNode> records = feishuService.listBitableRecords(resolved[0], resolved[1], limit);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("count", records.size());
            node.set("records", objectMapper.valueToTree(records));
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("listBitableRecords failed: baseLink={}", baseLink, e);
            return buildErrorJson("读取多维表格失败: " + e.getMessage());
        }
    }

    /**
     * 向飞书多维表格新增一行记录。
     */
    @Tool(description = "向飞书多维表格（Bitable）数据表新增一行记录。"
            + "适用于：用户要求把信息登记到指定多维表格时（提交需求单请用 submit_requirement 工具，不要用本工具）。"
            + "参数：baseLink（表格链接或 app_token）、tableId（数据表 id）、"
            + "fieldsJson（一行数据，JSON 对象字符串，key 为列名，value 为文本/数字/布尔值）。")
    public String createBitableRecord(
            @ToolParam(description = "多维表格链接或 app_token") String baseLink,
            @ToolParam(description = "数据表 table_id") String tableId,
            @ToolParam(description = "一行数据的 JSON 对象字符串，如 '{\"需求名称\":\"xxx\",\"负责人\":\"张三\"}'") String fieldsJson) {
        try {
            String[] resolved = parseBitableRef(baseLink, tableId);
            if (resolved == null) {
                return buildErrorJson("无法解析多维表格 app_token，请提供完整表格链接或 app_token");
            }
            if (fieldsJson == null || fieldsJson.isBlank()) {
                return buildErrorJson("fieldsJson 不能为空");
            }
            JsonNode fields = objectMapper.readTree(fieldsJson);
            if (!fields.isObject() || fields.isEmpty()) {
                return buildErrorJson("fieldsJson 必须是含字段的 JSON 对象，如 {\"列名\":\"值\"}");
            }
            Map<String, Object> fieldMap = objectMapper.convertValue(fields, Map.class);
            String recordId = feishuService.createBitableRecord(resolved[0], resolved[1], fieldMap);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("record_id", recordId);
            node.put("message", "记录已写入多维表格");
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("createBitableRecord failed: baseLink={}", baseLink, e);
            return buildErrorJson("写入多维表格失败: " + e.getMessage());
        }
    }

    /**
     * 发送飞书文本消息。
     */
    @Tool(description = "发送一条飞书文本消息给指定的人或群。"
            + "适用于：用户要求把一段内容直接发给某同事或某个飞书群时（建咨询群请用 bridge_to_human 工具）。"
            + "参数：receiveIdType（接收者类型：email=公司邮箱 / open_id=飞书用户 id / chat_id=群 id）、"
            + "receiveId（对应类型的 id，如 fanzongxuan@taihe.com）、text（消息内容，纯文本）。")
    public String sendFeishuMessage(
            @ToolParam(description = "接收者类型：email / open_id / chat_id") String receiveIdType,
            @ToolParam(description = "接收者 id：邮箱 / open_id / 群 chat_id") String receiveId,
            @ToolParam(description = "消息内容，纯文本") String text) {
        try {
            if (receiveIdType == null || receiveIdType.isBlank()
                    || receiveId == null || receiveId.isBlank()) {
                return buildErrorJson("接收者类型与接收者不能为空");
            }
            if (text == null || text.isBlank()) {
                return buildErrorJson("消息内容不能为空");
            }
            String type = receiveIdType.trim().toLowerCase();
            if (!List.of("email", "open_id", "chat_id").contains(type)) {
                return buildErrorJson("receiveIdType 仅支持 email / open_id / chat_id");
            }
            String messageId = feishuService.sendTextMessage(type, receiveId.trim(), text);
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("message_id", messageId);
            node.put("message", "消息已发送");
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.error("sendFeishuMessage failed: type={}", receiveIdType, e);
            return buildErrorJson("发送消息失败: " + e.getMessage());
        }
    }

    /** 创建文档后把 full_access 授权给当前对话用户；无法识别用户时返回提示（不阻断） */
    private String grantToCurrentUser(String fileToken, String fileType) {
        String email = AuthContextHolder.getUserEmail();
        if (email == null || email.isBlank()) {
            return null;
        }
        Map<String, String> idMap = feishuService.getOpenIdsByEmails(List.of(email));
        String openId = idMap.get(email);
        if (openId == null) {
            return null;
        }
        feishuService.grantFilePermission(fileToken, fileType, "openid", openId, "full_access");
        return email;
    }

    /** 从链接或纯 token 提取文件 token：取最后一段路径并去掉 query/fragment */
    private String extractFileToken(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String s = input.trim();
        int queryStart = s.indexOf('?');
        if (queryStart >= 0) {
            s = s.substring(0, queryStart);
        }
        int hashStart = s.indexOf('#');
        if (hashStart >= 0) {
            s = s.substring(0, hashStart);
        }
        int slash = s.lastIndexOf('/');
        if (slash >= 0) {
            s = s.substring(slash + 1);
        }
        return s.isBlank() ? null : s;
    }

    /**
     * 解析多维表格引用：baseLink 支持完整链接（/base/{appToken}?table=tblXxx）或纯 token。
     *
     * @return [appToken, tableId]；解析失败返回 null；tableId 入参优先于链接参数
     */
    private String[] parseBitableRef(String baseLink, String tableId) {
        if (baseLink == null || baseLink.isBlank()) {
            return null;
        }
        String appToken = baseLink.trim();
        String tableFromLink = null;
        int queryStart = appToken.indexOf('?');
        if (queryStart >= 0) {
            // 链接 query 里可能带 table= 与 view= 参数
            for (String pair : appToken.substring(queryStart + 1).split("&")) {
                if (pair.startsWith("table=")) {
                    tableFromLink = pair.substring("table=".length());
                }
            }
            appToken = appToken.substring(0, queryStart);
        }
        int slash = appToken.lastIndexOf('/');
        if (slash >= 0) {
            appToken = appToken.substring(slash + 1);
        }
        if (appToken.isBlank()) {
            return null;
        }
        String resolvedTable = tableId != null && !tableId.isBlank() ? tableId.trim() : tableFromLink;
        if (resolvedTable == null || resolvedTable.isBlank()) {
            return null;
        }
        return new String[]{appToken, resolvedTable};
    }

    /** 权限级别归一化：默认 full_access，仅接受三个合法值 */
    private String normalizePerm(String perm) {
        if (perm == null || perm.isBlank()) {
            return "full_access";
        }
        String p = perm.trim().toLowerCase();
        return List.of("full_access", "edit", "view").contains(p) ? p : "full_access";
    }

    /** 文档创建结果 JSON（含通用跳转链接） */
    private String buildDocResult(String message, String documentId, String grantedTo, int paragraphs) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", true);
            node.put("document_id", documentId);
            // 飞书通用跳转域名，未带租户域名也能打开
            node.put("url", "https://www.feishu.cn/docx/" + documentId);
            node.put("granted_email", grantedTo == null ? "（未能识别当前用户邮箱，未授权）" : grantedTo);
            node.put("paragraphs", paragraphs);
            node.put("message", message);
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"success\":true,\"document_id\":\"" + documentId + "\"}";
        }
    }

    /** 失败结果：结构化错误 JSON */
    private String buildErrorJson(String message) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("success", false);
            node.put("error_message", message != null ? message : "未知错误");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"success\":false}";
        }
    }
}
