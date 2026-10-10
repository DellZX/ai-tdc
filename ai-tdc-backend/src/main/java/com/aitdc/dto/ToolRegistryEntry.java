package com.aitdc.dto;

import java.time.LocalDateTime;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 工具注册中心条目（ai_td_tool_registry 表的传输对象）。
 *
 * <p>承载"工具元数据注册中心"的单条记录：动态接口工具的检索主文本
 * （description + keywords）、调用参数描述（param_desc）与可选的语义向量。
 * description/keywords 由管理页人工维护时 source 置为 manual，
 * 启动自动登记/同步不会覆盖人工修改。</p>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
public class ToolRegistryEntry {

    private Integer id;

    /** 动态工具关联 backend_api.id（表内唯一冲突键，upsertAuto 冲突依据） */
    private Integer apiId;

    /** 运行时工具名（动态工具为 generateToolName slug） */
    private String toolName;

    /** 检索主文本（ToolCatalog 权重 3），同时覆盖运行时工具 description */
    private String description;

    /** 用户语言关键词，如"演出/秀动/大麦/对比" */
    private String keywords;

    /** {"参数名":"中文描述"}，注入到调用侧 inputSchema 的字段 description（仅内部逻辑使用） */
    private Map<String, String> paramDesc;

    /**
     * param_desc 的原始 JSON 字符串（响应输出用）。
     * 不输出 Map 而输出字符串：前端 aiRequest 会递归把对象 key 转 camelCase，
     * snake_case 参数名（如 plat_id）会被破坏导致注入 schema 时对不上参数名。
     */
    private String paramDescJson;

    /** enabled / disabled */
    private String status;

    /** auto_dynamic / ai / manual */
    private String source;

    /** HTTP 方法（GET/POST/...），同步自 backend_api.http_method_id；运行时调用依据 */
    private String httpMethod;

    /** 接口路径（backend_api.pattern 原样，含 /center-data 前缀与 {param} 占位）；运行时调用依据 */
    private String path;

    /** 关联权限 operation 名集合（逗号分隔，来自 backend_api → operation 权限链）；运行时权限判定依据 */
    private String operationNames;

    /** 是否已有向量（列表展示用，不落库） */
    private Boolean hasEmbedding;

    /** 向量检索距离（仅 searchByVector 检索结果填充，不落库） */
    private Double distance;

    private LocalDateTime updatedAt;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getApiId() {
        return apiId;
    }

    public void setApiId(Integer apiId) {
        this.apiId = apiId;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getKeywords() {
        return keywords;
    }

    public void setKeywords(String keywords) {
        this.keywords = keywords;
    }

    @JsonIgnore
    public Map<String, String> getParamDesc() {
        return paramDesc;
    }

    public void setParamDesc(Map<String, String> paramDesc) {
        this.paramDesc = paramDesc;
    }

    /** param_desc 原始 JSON 字符串（Jackson 序列化输出此字段，避免前端转换参数名） */
    public String getParamDescJson() {
        return paramDescJson;
    }

    public void setParamDescJson(String paramDescJson) {
        this.paramDescJson = paramDescJson;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getOperationNames() {
        return operationNames;
    }

    public void setOperationNames(String operationNames) {
        this.operationNames = operationNames;
    }

    public Boolean getHasEmbedding() {
        return hasEmbedding;
    }

    public void setHasEmbedding(Boolean hasEmbedding) {
        this.hasEmbedding = hasEmbedding;
    }

    public Double getDistance() {
        return distance;
    }

    public void setDistance(Double distance) {
        this.distance = distance;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
