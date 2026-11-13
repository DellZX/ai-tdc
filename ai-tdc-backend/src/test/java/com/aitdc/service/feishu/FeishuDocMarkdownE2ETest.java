package com.aitdc.service.feishu;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.client.RestClient;

import com.aitdc.Application;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.mcp.tool.FeishuTools;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书 Markdown 写文档端到端验证（真实飞书 API，运行后自动删除测试文档）。
 *
 * <p>验证链路：createDocument（Markdown 全语法）→ GET blocks 校验块类型分布 →
 * appendDocument 超限表格截取 + 提示段落 → 删除测试文档。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@SpringBootTest(classes = Application.class)
class FeishuDocMarkdownE2ETest {

    @Autowired
    private FeishuTools feishuTools;

    @Autowired
    private FeishuService feishuService;

    @Autowired
    @Qualifier("feishuRestClient")
    private RestClient feishuRestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void markdownFullSyntaxAndOverLimitTable() throws Exception {
        AuthContextHolder.setUserEmail("fanzongxuan@taihe.com");
        try {
            // 1. 创建文档：覆盖标题/加粗/斜体/行内码/链接/列表/待办/引用/代码/分割线/表格
            String markdown = """
                # 样式验证一级标题
                本段包含 **加粗**、*斜体*、`行内代码` 与 [太合链接](https://www.taihe.com)。

                ## 列表与待办
                - 无序列表项一
                1. 有序列表项一
                - [ ] 待办：确认样式

                > 引用：验证引用块

                ```sql
                SELECT COUNT(*) FROM track WHERE plat = 'QQ';
                ```

                ---

                ## 渠道数据
                | 渠道 | 播放量 | 环比 |
                | --- | ---: | ---: |
                | QQ | 1000 | +5% |
                | 酷狗 | 2000 | -3% |
                """;
            String docId = createDoc("AI-TDC Markdown 样式验证", markdown);

            // 2. 校验块类型分布：heading(3,4)/text(2)/bullet(12)/ordered(13)/todo(17)/quote(15)/code(14)/divider(22)/table(31)
            Set<Integer> types = collectBlockTypes(docId);
            System.out.println("block types: " + types);
            assertThat(types).contains(3, 4, 2, 12, 13, 17, 15, 14, 22, 31);

            // 3. 追加 25 行 × 10 列超限表格 → 截取 20×8 + 提示段落
            StringBuilder over = new StringBuilder("| 列0 | 列1 | 列2 | 列3 | 列4 | 列5 | 列6 | 列7 | 列8 | 列9 |\n");
            over.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
            for (int i = 0; i < 24; i++) {
                over.append("| r").append(i).append(" | a | a | a | a | a | a | a | a | a |\n");
            }
            String appendResult = feishuTools.appendDocument("https://www.feishu.cn/docx/" + docId, over.toString());
            System.out.println("append result: " + appendResult);
            assertThat(appendResult).contains("\"success\":true");

            String raw = feishuService.getDocumentRawContent(docId);
            assertThat(raw).contains("超出单表 20 行 × 8 列上限").contains("已截取前 20 行 × 8 列");

            // 4. 清理测试文档
            deleteDoc(docId);
            System.out.println("测试文档已删除: " + docId);
        } finally {
            AuthContextHolder.clear();
        }
    }

    /** 建文档并返回 document_id（断言成功） */
    private String createDoc(String title, String markdown) throws Exception {
        String result = feishuTools.createDocument(title + "-" + System.currentTimeMillis(), markdown);
        System.out.println("create result: " + result);
        assertThat(result).contains("\"success\":true");
        return objectMapper.readTree(result).path("document_id").asText();
    }

    /** 拉取文档全部块，收集 block_type 集合 */
    private Set<Integer> collectBlockTypes(String documentId) throws Exception {
        Set<Integer> types = new HashSet<>();
        String token = feishuService.getTenantAccessToken();
        String resp = feishuRestClient.get()
            .uri("/open-apis/docx/v1/documents/{documentId}/blocks?page_size=500", documentId)
            .header("Authorization", "Bearer " + token)
            .retrieve()
            .body(String.class);
        JsonNode node = objectMapper.readTree(resp);
        for (JsonNode block : node.path("data").path("items")) {
            types.add(block.path("block_type").asInt());
        }
        return types;
    }

    /** 删除测试文档（应用为 owner，直接删） */
    private void deleteDoc(String documentId) {
        String token = feishuService.getTenantAccessToken();
        String resp = feishuRestClient.delete()
            .uri(uriBuilder -> uriBuilder.path("/open-apis/drive/v1/files/{fileToken}")
                .queryParam("type", "docx")
                .build(documentId))
            .header("Authorization", "Bearer " + token)
            .retrieve()
            .body(String.class);
        System.out.println("delete resp: " + resp);
    }
}
