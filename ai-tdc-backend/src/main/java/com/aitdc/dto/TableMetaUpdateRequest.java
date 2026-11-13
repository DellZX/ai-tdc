package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 表元数据人工字段更新请求（JSON body）。
 *
 * <p>原实现用 {@code @RequestParam} 从 query string 取参且要求 snake_case key，
 * 而前端表单实际提交 camelCase key（tableComment/isBigTable 等），导致部分字段
 * 静默收不到、保存不生效；且长文本拼 URL 有网关 414 风险。改为 JSON body 后，
 * 字段名按 Jackson 默认 camelCase 与前端提交 key 直接对齐，两问题一并修复。</p>
 *
 * @author ai-tdc
 * @date 2026-11-03
 */
public record TableMetaUpdateRequest(
        /** 库名 */
        @NotBlank @Size(max = 100) String database,
        /** 表名 */
        @NotBlank @Size(max = 200) String table,
        /** 表业务注释（缺省回填库中现值） */
        @Size(max = 2000) String tableComment,
        /** 业务域（缺省回填库中现值） */
        @Size(max = 200) String businessDomain,
        /** 检索关键词，逗号分隔（缺省回填库中现值） */
        @Size(max = 1000) String keywords,
        /** 大表查询提示（缺省回填库中现值） */
        @Size(max = 500) String bigTableHint,
        /** 是否大表（null 时回填库中现值，避免表单漏传误翻转） */
        Boolean isBigTable,
        /** 是否对 AI 全员开放（null 时回填库中现值） */
        Boolean whitelisted) {
}
