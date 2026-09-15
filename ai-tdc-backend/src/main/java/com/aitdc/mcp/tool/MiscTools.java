package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 杂项工具集：兜底收纳 center-data 后端未被专属工具类覆盖的接口。
 *
 * <p>覆盖的 Controller 包括：
 * <ul>
 *   <li>权限/用户体系：BackendApi/Auth/Group/Menu/Operation/Role/User Controller</li>
 *   <li>DMH 系列：DmhAccessManageController、DmhAppleMusicToolsController、DmhVictorController</li>
 *   <li>外部数据/审计：ExternalTrackDataController、TrackDataDailyAuditController、TrackLibraryEvaluationController</li>
 *   <li>市场新闻：MarketNewsController</li>
 *   <li>MCP 访问管理：McpAccessController</li>
 *   <li>子 CP：SubCpImportMgtController、SubCpPlayDataController</li>
 *   <li>任务中心：TaskCenterController</li>
 *   <li>TME 版权比对：TmeTrackCompareController</li>
 *   <li>Excel 匹配：MatchController（文件上传类接口不暴露）</li>
 *   <li>AR 艺人粉丝：TdcArController</li>
 * </ul>
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * backend 目录下的 Controller 路径用 /backend/xxx；根目录下的 Controller 路径用 /xxx。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 cpId），
 * 放入 params Map 时使用 snake_case（如 cp_id），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。
 * POST/PUT/DELETE 的 body 字段同样使用 snake_case（后端 Jackson 全局配置）。</p>
 *
 * <p>注：文件上传（MultipartFile）与文件下载（HttpServletResponse OutputStream）接口
 * 不通过 @Tool 暴露，涉及相关接口如 SubCpPlayData 的 export-*、TaskCenter 的 add、
 * MatchController 的 qq-track-by-excel、TrackLibraryEvaluation 的 template 等。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class MiscTools extends BaseTdcTools {

    public MiscTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== BackendApiController：系统 API 管理 ====================

    @Tool(description = "按 ID 查询后端 API 详情。当用户想查看某个 API 配置详情时使用。"
            + "参数：id（TDC 系统 API ID，数字，必填）")
    public String getApiById(
            @ToolParam(description = "TDC 系统 API ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("getApiById", "/backend/api/get-by-id", params);
    }

    @Tool(description = "分页查询后端 API 列表，支持按 URL 模式与 HTTP 方法筛选。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认10，最大500）、"
            + "pattern（URL 模式关键词，可选）、http_method_id（HTTP 方法 ID，可选，0=全部）。"
            + "返回：分页列表。")
    public String queryApis(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "URL 模式关键词，可选", required = false) String pattern,
            @ToolParam(description = "HTTP 方法 ID，0=全部，可选", required = false) Integer httpMethodId) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        putIfNotNull(params, "pattern", pattern);
        putIfNotNull(params, "http_method_id", httpMethodId != null ? httpMethodId : 0);
        return executeGet("queryApis", "/backend/api/query", params);
    }

    @Tool(description = "批量删除后端 API。参数：ids（TDC 系统 API ID 列表，数字，必填）")
    public String removeApisByIds(
            @ToolParam(description = "API ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeApisByIds", "/backend/api/remove-by-ids", body);
    }

    @Tool(description = "新增后端 API。"
            + "参数：pattern（URL 模式，必填）、http_method_id（HTTP 方法 ID，必填）、description（描述，可选）")
    public String addApi(
            @ToolParam(description = "URL 模式，如 /backend/api/query") String pattern,
            @ToolParam(description = "HTTP 方法 ID") Integer httpMethodId,
            @ToolParam(description = "描述说明，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("pattern", pattern);
        body.put("http_method_id", httpMethodId);
        putIfNotNullBody(body, "description", description);
        return executePost("addApi", "/backend/api/add", body);
    }

    @Tool(description = "编辑后端 API。"
            + "参数：id（TDC 系统 API ID，数字，必填）、pattern（URL 模式，必填）、"
            + "http_method_id（HTTP 方法 ID，必填）、description（描述，可选）")
    public String editApiById(
            @ToolParam(description = "TDC 系统 API ID，数字") Integer id,
            @ToolParam(description = "URL 模式") String pattern,
            @ToolParam(description = "HTTP 方法 ID") Integer httpMethodId,
            @ToolParam(description = "描述说明，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("pattern", pattern);
        body.put("http_method_id", httpMethodId);
        putIfNotNullBody(body, "description", description);
        return executePost("editApiById", "/backend/api/edit-by-id", body);
    }

    @Tool(description = "按 API ID 查询其关联的操作权限列表。参数：id（TDC 系统 API ID，数字，必填）")
    public String queryApiOperations(
            @ToolParam(description = "TDC 系统 API ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryApiOperations", "/backend/api/query-operation-by-id", params);
    }

    @Tool(description = "为指定 API 授权操作权限。参数：id（TDC 系统 API ID，数字，必填）、operation_ids（TDC 系统操作权限 ID 列表，数字，必填）")
    public String authApi(
            @ToolParam(description = "TDC 系统 API ID，数字") Integer id,
            @ToolParam(description = "操作 ID 列表，如 [1,2,3]") String operationIds) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("operation_ids", parseIntSet(operationIds));
        return executePost("authApi", "/backend/api/auth", body);
    }

    @Tool(description = "查询 HTTP 方法下拉列表。无需传入任何参数。")
    public String queryHttpMethods() {
        return executeGet("queryHttpMethods", "/backend/api/query-http-method", params());
    }

    // ==================== BackendAuthController：当前用户鉴权 ====================

    @Tool(description = "查询当前登录用户拥有的权限集合。无需传入任何参数。")
    public String queryAuth() {
        return executeGet("queryAuth", "/backend/auth/query", params());
    }

    @Tool(description = "按操作名查询当前用户的子操作权限列表。"
            + "参数：name（操作名，可选，默认返回顶层）")
    public String queryAuthChildren(
            @ToolParam(description = "操作名，可选，默认空字符串", required = false) String name) {
        Map<String, String> params = params();
        putIfNotNull(params, "name", name != null ? name : "");
        return executeGet("queryAuthChildren", "/backend/auth/query-children", params);
    }

    @Tool(description = "按操作名查询当前用户可访问的 API 列表。"
            + "参数：name（操作名，可选，默认返回顶层）")
    public String queryAuthApi(
            @ToolParam(description = "操作名，可选，默认空字符串", required = false) String name) {
        Map<String, String> params = params();
        putIfNotNull(params, "name", name != null ? name : "");
        return executeGet("queryAuthApi", "/backend/auth/query-api", params);
    }

    // ==================== BackendGroupController：用户组管理 ====================

    @Tool(description = "按 ID 查询用户组详情。参数：id（TDC 系统用户组 ID，数字，必填）")
    public String getGroupById(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("getGroupById", "/backend/group/get-by-id", params);
    }

    @Tool(description = "查询用户组树形结构。无需传入任何参数。")
    public String queryGroupTree() {
        return executeGet("queryGroupTree", "/backend/group/query-tree", params());
    }

    @Tool(description = "批量删除用户组。参数：ids（用户组 ID 列表，必填）")
    public String removeGroupsByIds(
            @ToolParam(description = "用户组 ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeGroupsByIds", "/backend/group/remove-by-ids", body);
    }

    @Tool(description = "新增用户组。"
            + "参数：parent_id（父组的 ID（TDC 系统用户组，数字），必填）、name（名称，必填）、description（描述，可选）")
    public String addGroup(
            @ToolParam(description = "父组的 ID（TDC 系统用户组，数字）") Integer parentId,
            @ToolParam(description = "用户组名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("addGroup", "/backend/group/add", body);
    }

    @Tool(description = "编辑用户组。"
            + "参数：id（TDC 系统用户组 ID，数字，必填）、parent_id（父组的 ID（TDC 系统用户组，数字），必填）、"
            + "name（名称，必填）、description（描述，可选）")
    public String editGroupById(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id,
            @ToolParam(description = "父组的 ID（TDC 系统用户组，数字）") Integer parentId,
            @ToolParam(description = "用户组名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("editGroupById", "/backend/group/edit-by-id", body);
    }

    @Tool(description = "按用户组 ID 查询其直接关联的角色列表。参数：id（TDC 系统用户组 ID，数字，必填）")
    public String queryGroupDirectRole(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryGroupDirectRole", "/backend/group/query-direct-role-by-id", params);
    }

    @Tool(description = "按用户组 ID 查询其直接关联的菜单列表。参数：id（TDC 系统用户组 ID，数字，必填）")
    public String queryGroupDirectMenu(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryGroupDirectMenu", "/backend/group/query-direct-menu-by-id", params);
    }

    @Tool(description = "按用户组 ID 查询其直接关联的操作权限列表。参数：id（TDC 系统用户组 ID，数字，必填）")
    public String queryGroupDirectOperation(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryGroupDirectOperation", "/backend/group/query-direct-operation-by-id", params);
    }

    @Tool(description = "为用户组授权角色、菜单、操作权限。"
            + "参数：id（TDC 系统用户组 ID，数字，必填）、role_ids（TDC 系统角色 ID 列表，数字，可选）、"
            + "menu_ids（TDC 系统菜单 ID 列表，数字，可选）、operation_ids（TDC 系统操作权限 ID 列表，数字，可选）")
    public String authGroup(
            @ToolParam(description = "TDC 系统用户组 ID，数字") Integer id,
            @ToolParam(description = "TDC 系统角色 ID 列表，数字，如 [1,2]，可选", required = false) String roleIds,
            @ToolParam(description = "TDC 系统菜单 ID 列表，数字，如 [1,2]，可选", required = false) String menuIds,
            @ToolParam(description = "TDC 系统操作权限 ID 列表，数字，如 [1,2]，可选", required = false) String operationIds) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        putIfNotNullBody(body, "role_ids", parseIntSet(roleIds));
        putIfNotNullBody(body, "menu_ids", parseIntSet(menuIds));
        putIfNotNullBody(body, "operation_ids", parseIntSet(operationIds));
        return executePost("authGroup", "/backend/group/auth", body);
    }

    // ==================== BackendMenuController：菜单管理 ====================

    @Tool(description = "查询当前登录用户可见的菜单树。无需传入任何参数。")
    public String queryCurrentMenuTree() {
        return executeGet("queryCurrentMenuTree", "/backend/menu/query-current-tree", params());
    }

    @Tool(description = "按 ID 查询菜单详情。参数：id（TDC 系统菜单 ID，数字，必填）")
    public String getMenuById(
            @ToolParam(description = "TDC 系统菜单 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("getMenuById", "/backend/menu/get-by-id", params);
    }

    @Tool(description = "查询菜单完整树形结构。无需传入任何参数。")
    public String queryMenuTree() {
        return executeGet("queryMenuTree", "/backend/menu/query-tree", params());
    }

    @Tool(description = "批量删除菜单。参数：ids（TDC 系统菜单 ID 列表，数字，必填）")
    public String removeMenusByIds(
            @ToolParam(description = "菜单 ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeMenusByIds", "/backend/menu/remove-by-ids", body);
    }

    @Tool(description = "新增菜单。"
            + "参数：parent_id（父菜单的 ID（TDC 系统菜单，数字），必填）、name（菜单名称，必填）、path（前端路由路径，必填）、"
            + "icon（图标，可选）、leaf（是否叶子节点，必填）、position（排序位置，必填）、description（描述，可选）")
    public String addMenu(
            @ToolParam(description = "父菜单的 ID（TDC 系统菜单，数字）") Integer parentId,
            @ToolParam(description = "菜单名称") String name,
            @ToolParam(description = "前端路由路径") String path,
            @ToolParam(description = "图标，可选", required = false) String icon,
            @ToolParam(description = "是否叶子节点") Boolean leaf,
            @ToolParam(description = "排序位置") Integer position,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "path", path);
        putIfNotNullBody(body, "icon", icon);
        body.put("leaf", leaf);
        putIfNotNullBody(body, "position", position);
        putIfNotNullBody(body, "description", description);
        return executePost("addMenu", "/backend/menu/add", body);
    }

    @Tool(description = "编辑菜单。增加 id（TDC 系统菜单 ID，数字，必填），其余参数同 addMenu（"
            + "parent_id/name/path/leaf/position 必填，icon/description 可选）")
    public String editMenuById(
            @ToolParam(description = "TDC 系统菜单 ID，数字") Integer id,
            @ToolParam(description = "父菜单的 ID（TDC 系统菜单，数字）") Integer parentId,
            @ToolParam(description = "菜单名称") String name,
            @ToolParam(description = "前端路由路径") String path,
            @ToolParam(description = "图标，可选", required = false) String icon,
            @ToolParam(description = "是否叶子节点") Boolean leaf,
            @ToolParam(description = "排序位置") Integer position,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "path", path);
        putIfNotNullBody(body, "icon", icon);
        body.put("leaf", leaf);
        putIfNotNullBody(body, "position", position);
        putIfNotNullBody(body, "description", description);
        return executePost("editMenuById", "/backend/menu/edit-by-id", body);
    }

    // ==================== BackendOperationController：操作权限管理 ====================

    @Tool(description = "按 ID 查询操作权限详情。参数：id（TDC 系统操作权限 ID，数字，必填）")
    public String getOperationById(
            @ToolParam(description = "TDC 系统操作权限 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("getOperationById", "/backend/operation/get-by-id", params);
    }

    @Tool(description = "查询操作权限树形结构。无需传入任何参数。")
    public String queryOperationTree() {
        return executeGet("queryOperationTree", "/backend/operation/query-tree", params());
    }

    @Tool(description = "批量删除操作权限。参数：ids（TDC 系统操作权限 ID 列表，数字，必填）")
    public String removeOperationsByIds(
            @ToolParam(description = "操作 ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeOperationsByIds", "/backend/operation/remove-by-ids", body);
    }

    @Tool(description = "新增操作权限。"
            + "参数：parent_id（父操作的 ID（TDC 系统操作权限，数字），必填）、name（名称，必填）、description（描述，可选）")
    public String addOperation(
            @ToolParam(description = "父操作的 ID（TDC 系统操作权限，数字）") Integer parentId,
            @ToolParam(description = "操作名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("addOperation", "/backend/operation/add", body);
    }

    @Tool(description = "编辑操作权限。"
            + "参数：id（TDC 系统操作权限 ID，数字，必填）、parent_id（父操作的 ID（TDC 系统操作权限，数字），必填）、"
            + "name（名称，必填）、description（描述，可选）")
    public String editOperationById(
            @ToolParam(description = "TDC 系统操作权限 ID，数字") Integer id,
            @ToolParam(description = "父操作的 ID（TDC 系统操作权限，数字）") Integer parentId,
            @ToolParam(description = "操作名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("editOperationById", "/backend/operation/edit-by-id", body);
    }

    // ==================== BackendRoleController：角色管理 ====================

    @Tool(description = "按 ID 查询角色详情。参数：id（TDC 系统角色 ID，数字，必填）")
    public String getRoleById(
            @ToolParam(description = "TDC 系统角色 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("getRoleById", "/backend/role/get-by-id", params);
    }

    @Tool(description = "查询角色树形结构。无需传入任何参数。")
    public String queryRoleTree() {
        return executeGet("queryRoleTree", "/backend/role/query-tree", params());
    }

    @Tool(description = "批量删除角色。参数：ids（角色 ID 列表，必填）")
    public String removeRolesByIds(
            @ToolParam(description = "角色 ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeRolesByIds", "/backend/role/remove-by-ids", body);
    }

    @Tool(description = "新增角色。"
            + "参数：parent_id（父角色的 ID（TDC 系统角色，数字），必填）、name（名称，必填）、description（描述，可选）")
    public String addRole(
            @ToolParam(description = "父角色的 ID（TDC 系统角色，数字）") Integer parentId,
            @ToolParam(description = "角色名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("addRole", "/backend/role/add", body);
    }

    @Tool(description = "编辑角色。"
            + "参数：id（TDC 系统角色 ID，数字，必填）、parent_id（父角色的 ID（TDC 系统角色，数字），必填）、"
            + "name（名称，必填）、description（描述，可选）")
    public String editRoleById(
            @ToolParam(description = "TDC 系统角色 ID，数字") Integer id,
            @ToolParam(description = "父角色的 ID（TDC 系统角色，数字）") Integer parentId,
            @ToolParam(description = "角色名称") String name,
            @ToolParam(description = "描述，可选", required = false) String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("parent_id", parentId);
        body.put("name", name);
        putIfNotNullBody(body, "description", description);
        return executePost("editRoleById", "/backend/role/edit-by-id", body);
    }

    @Tool(description = "按角色 ID 查询其直接关联的菜单列表。参数：id（TDC 系统角色 ID，数字，必填）")
    public String queryRoleDirectMenu(
            @ToolParam(description = "TDC 系统角色 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryRoleDirectMenu", "/backend/role/query-direct-menu-by-id", params);
    }

    @Tool(description = "按角色 ID 查询其直接关联的操作权限列表。参数：id（TDC 系统角色 ID，数字，必填）")
    public String queryRoleDirectOperation(
            @ToolParam(description = "TDC 系统角色 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryRoleDirectOperation", "/backend/role/query-direct-operation-by-id", params);
    }

    @Tool(description = "为角色授权菜单与操作权限。"
            + "参数：id（TDC 系统角色 ID，数字，必填）、menu_ids（TDC 系统菜单 ID 列表，数字，可选）、operation_ids（TDC 系统操作权限 ID 列表，数字，可选）")
    public String authRole(
            @ToolParam(description = "TDC 系统角色 ID，数字") Integer id,
            @ToolParam(description = "TDC 系统菜单 ID 列表，数字，如 [1,2]，可选", required = false) String menuIds,
            @ToolParam(description = "TDC 系统操作权限 ID 列表，数字，如 [1,2]，可选", required = false) String operationIds) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        putIfNotNullBody(body, "menu_ids", parseIntSet(menuIds));
        putIfNotNullBody(body, "operation_ids", parseIntSet(operationIds));
        return executePost("authRole", "/backend/role/auth", body);
    }

    // ==================== BackendUserController：用户管理 ====================

    @Tool(description = "发送邮箱验证码。参数：email（邮箱地址，必填）")
    public String sendEmailCaptcha(
            @ToolParam(description = "邮箱地址") String email) {
        Map<String, String> params = params();
        params.put("email", email);
        return executeGet("sendEmailCaptcha", "/backend/user/email-captcha", params);
    }

    @Tool(description = "查询当前登录用户信息，包括用户名、邮箱、头像、访问令牌等。无需传入任何参数。")
    public String getCurrentUser() {
        return executeGet("getCurrentUser", "/backend/user/get", params());
    }

    @Tool(description = "当前用户重置自己的密码。参数：password（新密码，必填）")
    public String resetPwd(
            @ToolParam(description = "新密码") String password) {
        Map<String, Object> body = new HashMap<>();
        body.put("password", password);
        return executePost("resetPwd", "/backend/user/reset-pwd", body);
    }

    @Tool(description = "分页查询后端用户列表。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认10，最大500）、"
            + "username（用户名关键词，支持模糊匹配，可选）。返回：分页列表。")
    public String queryUsers(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "用户名关键词，可选", required = false) String username) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        putIfNotNull(params, "username", username);
        return executeGet("queryUsers", "/backend/user/query", params);
    }

    @Tool(description = "批量启用后端用户。参数：ids（TDC 系统用户 ID 列表，数字，必填）")
    public String enableUsers(
            @ToolParam(description = "TDC 系统用户 ID 列表，数字，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("enableUsers", "/backend/user/enabled-by-ids", body);
    }

    @Tool(description = "批量禁用后端用户。参数：ids（TDC 系统用户 ID 列表，数字，必填）")
    public String disableUsers(
            @ToolParam(description = "TDC 系统用户 ID 列表，数字，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("disableUsers", "/backend/user/disabled-by-ids", body);
    }

    @Tool(description = "批量删除后端用户。参数：ids（TDC 系统用户 ID 列表，数字，必填）")
    public String removeUsersByIds(
            @ToolParam(description = "TDC 系统用户 ID 列表，数字，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executePost("removeUsersByIds", "/backend/user/remove-by-ids", body);
    }

    @Tool(description = "按用户 ID 重置密码。参数：id（TDC 系统用户 ID，数字，必填）、password（新密码，必填）")
    public String resetPwdById(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id,
            @ToolParam(description = "新密码") String password) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("password", password);
        return executePost("resetPwdById", "/backend/user/reset-pwd-by-id", body);
    }

    @Tool(description = "新增后端用户。"
            + "参数：username（用户名/邮箱，必填）、password（密码，必填）、enabled（是否启用，必填）")
    public String addUser(
            @ToolParam(description = "用户名/邮箱") String username,
            @ToolParam(description = "密码") String password,
            @ToolParam(description = "是否启用") Boolean enabled) {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", password);
        body.put("enabled", enabled);
        return executePost("addUser", "/backend/user/add", body);
    }

    @Tool(description = "按用户 ID 查询其直接关联的用户组列表。参数：id（TDC 系统用户 ID，数字，必填）")
    public String queryUserDirectGroup(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryUserDirectGroup", "/backend/user/query-direct-group-by-id", params);
    }

    @Tool(description = "按用户 ID 查询其直接关联的角色列表。参数：id（TDC 系统用户 ID，数字，必填）")
    public String queryUserDirectRole(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryUserDirectRole", "/backend/user/query-direct-role-by-id", params);
    }

    @Tool(description = "按用户 ID 查询其直接关联的菜单列表。参数：id（TDC 系统用户 ID，数字，必填）")
    public String queryUserDirectMenu(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryUserDirectMenu", "/backend/user/query-direct-menu-by-id", params);
    }

    @Tool(description = "按用户 ID 查询其直接关联的操作权限列表。参数：id（TDC 系统用户 ID，数字，必填）")
    public String queryUserDirectOperation(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executeGet("queryUserDirectOperation", "/backend/user/query-direct-operation-by-id", params);
    }

    @Tool(description = "为用户授权用户组、角色、菜单、操作权限。"
            + "参数：id（TDC 系统用户 ID，数字，必填）、group_ids（TDC 系统用户组 ID 列表，数字，可选）、"
            + "role_ids（TDC 系统角色 ID 列表，数字，可选）、menu_ids（TDC 系统菜单 ID 列表，数字，可选）、"
            + "operation_ids（TDC 系统操作权限 ID 列表，数字，可选）")
    public String authUser(
            @ToolParam(description = "TDC 系统用户 ID，数字") Integer id,
            @ToolParam(description = "TDC 系统用户组 ID 列表，数字，如 [1,2]，可选", required = false) String groupIds,
            @ToolParam(description = "TDC 系统角色 ID 列表，数字，如 [1,2]，可选", required = false) String roleIds,
            @ToolParam(description = "TDC 系统菜单 ID 列表，数字，如 [1,2]，可选", required = false) String menuIds,
            @ToolParam(description = "TDC 系统操作权限 ID 列表，数字，如 [1,2]，可选", required = false) String operationIds) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        putIfNotNullBody(body, "group_ids", parseIntSet(groupIds));
        putIfNotNullBody(body, "role_ids", parseIntSet(roleIds));
        putIfNotNullBody(body, "menu_ids", parseIntSet(menuIds));
        putIfNotNullBody(body, "operation_ids", parseIntSet(operationIds));
        return executePost("authUser", "/backend/user/auth", body);
    }

    @Tool(description = "判断当前登录用户是否拥有指定角色。参数：name（角色名，必填）")
    public String hasRole(
            @ToolParam(description = "角色名") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("hasRole", "/backend/user/has-role", params);
    }

    // ==================== DmhAccessManageController：DMH 访问权限管理 ====================

    @Tool(description = "查询 DMH 权限用户列表，支持按实体类型与关键词筛选。"
            + "参数：entity_type（实体类型，可选）、keyword（关键词，支持模糊匹配，可选）")
    public String listDmhAccessUsers(
            @ToolParam(description = "实体类型，可选", required = false) Integer entityType,
            @ToolParam(description = "关键词，可选", required = false) String keyword) {
        Map<String, String> params = params();
        putIfNotNull(params, "entity_type", entityType);
        putIfNotNull(params, "keyword", keyword);
        return executeGet("listDmhAccessUsers", "/backend/dmh-access/users", params);
    }

    @Tool(description = "按关键词搜索 DMH 用户。"
            + "参数：keyword（关键词，必填）、limit（返回条数，默认20，最大50）")
    public String searchDmhAccessUsers(
            @ToolParam(description = "关键词") String keyword,
            @ToolParam(description = "返回条数，默认20，最大50，至少2个字符关键词生效，可选", required = false) Integer limit) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        return executeGet("searchDmhAccessUsers", "/backend/dmh-access/users/search", params);
    }

    @Tool(description = "批量删除 DMH 权限用户。参数：emails（邮箱列表，必填）")
    public String deleteDmhAccessUsersBatch(
            @ToolParam(description = "邮箱列表，如 [\"a@b.com\",\"c@d.com\"]") String emails) {
        Map<String, Object> body = new HashMap<>();
        body.put("emails", parseStringList(emails));
        return executeDelete("deleteDmhAccessUsersBatch", "/backend/dmh-access/users/batch-delete", body);
    }

    @Tool(description = "分页查询 DMH 权限列表。"
            + "参数：user_id（用户ID或邮箱，可选）、email（邮箱，可选，与 user_id 二选一）、"
            + "entity_type（实体类型，可选）、keyword（关键词，按实体名称/ID 包含匹配，可选）、"
            + "page（页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE + "）、limit（每页条数，默认20，最大200）。"
            + "返回：分页列表。")
    public String listDmhPermissions(
            @ToolParam(description = "用户ID或邮箱，可选", required = false) String userId,
            @ToolParam(description = "邮箱，可选，与 user_id 二选一", required = false) String email,
            @ToolParam(description = "实体类型，可选", required = false) Integer entityType,
            @ToolParam(description = "关键词，按实体名称/ID 包含匹配，可选", required = false) String keyword,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大200", required = false) Integer limit) {
        Map<String, String> params = params();
        putIfNotNull(params, "user_id", userId);
        putIfNotNull(params, "email", email);
        putIfNotNull(params, "entity_type", entityType);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        return executeGet("listDmhPermissions", "/backend/dmh-access/permissions", params);
    }

    @Tool(description = "为 DMH 用户添加权限。"
            + "参数：user_id（用户ID或邮箱，必填）、entity_type（实体类型，必填）、"
            + "entity_ids（实体 ID 列表，必填）")
    public String addDmhPermissions(
            @ToolParam(description = "用户ID或邮箱") String userId,
            @ToolParam(description = "实体类型") Integer entityType,
            @ToolParam(description = "实体 ID 列表，如 [1,2,3]") String entityIds) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_id", userId);
        body.put("entity_type", entityType);
        body.put("entity_ids", parseStringList(entityIds));
        return executePost("addDmhPermissions", "/backend/dmh-access/permissions", body);
    }

    @Tool(description = "按权限 ID 删除单个 DMH 权限。参数：id（权限 ID，必填，路径参数）")
    public String deleteDmhPermission(
            @ToolParam(description = "权限 ID") Integer id) {
        return executeDelete("deleteDmhPermission", "/backend/dmh-access/permissions/" + id);
    }

    @Tool(description = "批量删除 DMH 权限。参数：ids（权限 ID 列表，必填）")
    public String deleteDmhPermissionsBatch(
            @ToolParam(description = "权限 ID 列表，如 [1,2,3]") String ids) {
        Map<String, Object> body = new HashMap<>();
        body.put("ids", parseIntSet(ids));
        return executeDelete("deleteDmhPermissionsBatch", "/backend/dmh-access/permissions/batch", body);
    }

    @Tool(description = "复制源用户权限到目标用户。"
            + "参数：source_email（源用户邮箱，必填）、target_email（目标用户邮箱，必填）")
    public String copyDmhRights(
            @ToolParam(description = "源用户邮箱") String sourceEmail,
            @ToolParam(description = "目标用户邮箱") String targetEmail) {
        Map<String, Object> body = new HashMap<>();
        body.put("source_email", sourceEmail);
        body.put("target_email", targetEmail);
        return executePost("copyDmhRights", "/backend/dmh-access/users/copy-rights", body);
    }

    @Tool(description = "搜索 DMH 子 CP，按名称或 ID 检索，用于 DMH 授权场景选择子 CP。"
            + "参数：keyword（搜索关键词，支持名称模糊匹配，纯数字时同时按子 CP ID 匹配，可选）、"
            + "page（页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE + "）、limit（每页条数，默认20，最大50）、"
            + "user_id（用户ID，可选，传入时结果排除该用户已有权限的子 CP）。"
            + "返回：分页列表。")
    public String searchDmhSubCp(
            @ToolParam(description = "搜索关键词，支持名称模糊匹配，纯数字时同时按子 CP ID 匹配，可选", required = false) String keyword,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大50", required = false) Integer limit,
            @ToolParam(description = "用户ID，可选，传入时结果排除该用户已有权限的子 CP", required = false) String userId) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        putIfNotNull(params, "user_id", userId);
        return executeGet("searchDmhSubCp", "/backend/dmh-access/subcp/search", params);
    }

    @Tool(description = "搜索 DMH 歌曲，按歌名或 ID 检索，用于 DMH 授权场景选择歌曲；keyword 为空时返回空结果。"
            + "参数：keyword（搜索关键词，支持歌名模糊匹配，纯数字时同时按歌曲 ID 匹配，可选）、"
            + "page（页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE + "）、limit（每页条数，默认20，最大50）、"
            + "user_id（用户ID，可选，传入时结果排除该用户已有权限的歌曲）。"
            + "返回：分页列表。")
    public String searchDmhSongs(
            @ToolParam(description = "搜索关键词，支持歌名模糊匹配，纯数字时同时按歌曲 ID 匹配，为空时返回空结果，可选", required = false) String keyword,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大50", required = false) Integer limit,
            @ToolParam(description = "用户ID，可选，传入时结果排除该用户已有权限的歌曲", required = false) String userId) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        putIfNotNull(params, "user_id", userId);
        return executeGet("searchDmhSongs", "/backend/dmh-access/songs/search", params);
    }

    @Tool(description = "按 TSID 校验 DMH 歌曲信息。参数：tsid（歌曲 TSID，必填，路径参数）")
    public String verifyDmhSong(
            @ToolParam(description = "歌曲 TSID") String tsid) {
        return executeGet("verifyDmhSong", "/backend/dmh-access/songs/verify/" + tsid, params());
    }

    // ==================== DmhAppleMusicToolsController：Apple Music 工具 ====================

    @Tool(description = "Apple Music 多维度搜索。支持按专辑/艺人/歌曲等类型检索 Apple Music 数据。"
            + "参数：search_type（搜索类型，可选）、search_value（搜索值，可选）、"
            + "task_type（任务类型：album/artist/track，默认 album）、country（国家码，默认 cn）、"
            + "album_id/album_name_keyword/album_artist_keyword/album_upc（专辑维度筛选，可选）、"
            + "artist_id（艺人ID，可选）、track_id/track_name_keyword/track_album_keyword/"
            + "track_artist_keyword/track_isrc（歌曲维度筛选，可选）、"
            + "album_tracks_album_id（专辑曲目专辑ID，可选）、limit（返回条数，默认40，最大500）、page（页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE + "）。"
            + "返回：分页列表。")
    public String searchAppleMusic(
            @ToolParam(description = "搜索类型，可选", required = false) String searchType,
            @ToolParam(description = "搜索值，可选", required = false) String searchValue,
            @ToolParam(description = "任务类型：album/artist/track，默认 album", required = false) String taskType,
            @ToolParam(description = "国家码，默认 cn", required = false) String country,
            @ToolParam(description = "专辑ID，可选", required = false) String albumId,
            @ToolParam(description = "专辑名关键词，可选", required = false) String albumNameKeyword,
            @ToolParam(description = "专辑艺人关键词，可选", required = false) String albumArtistKeyword,
            @ToolParam(description = "专辑UPC，可选", required = false) String albumUpc,
            @ToolParam(description = "艺人ID，可选", required = false) String artistId,
            @ToolParam(description = "歌曲ID，可选", required = false) String trackId,
            @ToolParam(description = "歌曲名关键词，可选", required = false) String trackNameKeyword,
            @ToolParam(description = "歌曲专辑关键词，可选", required = false) String trackAlbumKeyword,
            @ToolParam(description = "歌曲艺人关键词，可选", required = false) String trackArtistKeyword,
            @ToolParam(description = "歌曲ISRC，可选", required = false) String trackIsrc,
            @ToolParam(description = "专辑曲目的专辑ID，可选", required = false) String albumTracksAlbumId,
            @ToolParam(description = "返回条数，默认40，最大500", required = false) Integer limit,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page) {
        Map<String, String> params = params();
        putIfNotNull(params, "search_type", searchType);
        putIfNotNull(params, "search_value", searchValue);
        putIfNotNull(params, "task_type", taskType != null ? taskType : "album");
        putIfNotNull(params, "country", country != null ? country : "cn");
        putIfNotNull(params, "album_id", albumId);
        putIfNotNull(params, "album_name_keyword", albumNameKeyword);
        putIfNotNull(params, "album_artist_keyword", albumArtistKeyword);
        putIfNotNull(params, "album_upc", albumUpc);
        putIfNotNull(params, "artist_id", artistId);
        putIfNotNull(params, "track_id", trackId);
        putIfNotNull(params, "track_name_keyword", trackNameKeyword);
        putIfNotNull(params, "track_album_keyword", trackAlbumKeyword);
        putIfNotNull(params, "track_artist_keyword", trackArtistKeyword);
        putIfNotNull(params, "track_isrc", trackIsrc);
        putIfNotNull(params, "album_tracks_album_id", albumTracksAlbumId);
        putIfNotNull(params, "limit", limit != null ? limit : 40);
        putIfNotNull(params, "page", page != null ? page : 0);
        return executeGet("searchAppleMusic", "/backend/dmh/apple-music-tools/search", params);
    }

    // ==================== ExternalTrackDataController：外部曲目数据 ====================

    @Tool(description = "按 ID 与平台查询外部曲目基本信息。"
            + "参数：id（歌曲ID，必填）、platform（平台，必填，43=网易云等）")
    public String getExternalSongInfo(
            @ToolParam(description = "外部平台歌曲ID，字符串") String id,
            @ToolParam(description = "平台，如 43=网易云") String platform) {
        Map<String, String> params = params();
        params.put("id", id);
        params.put("platform", platform);
        return executeGet("getExternalSongInfo", "/backend/lab/external/song-info", params);
    }

    @Tool(description = "按关键词与时间范围查询外部曲目播放统计。"
            + "参数：keyword（关键词，必填）、startDate（开始日期 yyyy-MM-dd，必填）、"
            + "endDate（结束日期 yyyy-MM-dd，必填）、platform（平台，默认43，可选）。"
            + "返回：汇总数值。")
    public String getExternalStatistics(
            @ToolParam(description = "关键词") String keyword,
            @ToolParam(description = "开始日期 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE) String endDate,
            @ToolParam(description = "平台，默认43=网易云，可选", required = false) String platform) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        params.put("startDate", startDate);
        params.put("endDate", endDate);
        putIfNotNull(params, "platform", platform != null ? platform : "43");
        return executeGet("getExternalStatistics", "/backend/lab/external/statistics", params);
    }

    @Tool(description = "按关键词与时间范围查询外部曲目图表数据。"
            + "参数：keyword（关键词，必填）、startDate（开始日期，必填）、"
            + "endDate（结束日期，必填）、platform（平台，默认43，可选）。"
            + "返回：按日期排列的走势序列数据。")
    public String getExternalChartData(
            @ToolParam(description = "关键词") String keyword,
            @ToolParam(description = "开始日期 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE) String endDate,
            @ToolParam(description = "平台，默认43，可选", required = false) String platform) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        params.put("startDate", startDate);
        params.put("endDate", endDate);
        putIfNotNull(params, "platform", platform != null ? platform : "43");
        return executeGet("getExternalChartData", "/backend/lab/external/chart-data", params);
    }

    @Tool(description = "按关键词与时间范围分页查询外部曲目表格数据。"
            + "参数：keyword（关键词，必填）、startDate（开始日期，必填）、endDate（结束日期，必填）、"
            + "platform（平台，必填）、current（当前页，必填）、pageSize（每页条数，必填）。"
            + "返回：分页列表。")
    public String getExternalTableData(
            @ToolParam(description = "关键词") String keyword,
            @ToolParam(description = "开始日期 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE) String endDate,
            @ToolParam(description = "平台") String platform,
            @ToolParam(description = "当前页码") Integer current,
            @ToolParam(description = "每页条数，最大500") Integer pageSize) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        params.put("startDate", startDate);
        params.put("endDate", endDate);
        params.put("platform", platform);
        params.put("current", String.valueOf(current));
        params.put("pageSize", String.valueOf(pageSize));
        return executeGet("getExternalTableData", "/backend/lab/external/table-data", params);
    }

    @Tool(description = "网易云外部数据聚合查询：一次返回统计卡、走势图、明细表三块数据，"
            + "避免分别调用 statistics/chart-data/table-data 三次请求重复触发爬虫。"
            + "当用户想看某关键词在网易云的整体外部数据表现时使用。"
            + "参数：keyword（关键词，必填）、startDate（开始日期 yyyy-MM-dd，可选）、"
            + "endDate（结束日期 yyyy-MM-dd，可选）")
    public String getExternalNeteaseOverview(
            @ToolParam(description = "关键词") String keyword,
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        putIfNotNull(params, "startDate", startDate);
        putIfNotNull(params, "endDate", endDate);
        return executeGet("getExternalNeteaseOverview", "/backend/lab/external/netease-overview", params);
    }

    // ==================== MarketNewsController：市场新闻 ====================

    @Tool(description = "查询市场新闻分类列表。无需传入任何参数。")
    public String getMarketNewsCategories() {
        return executeGet("getMarketNewsCategories", "/backend/market/news/categories", params());
    }

    @Tool(description = "查询市场新闻列表，支持按分类、是否中国相关、关注领域、关键词筛选。"
            + "参数：category（分类，默认 all）、china_related（是否中国相关，默认 true）、"
            + "focus_area（关注领域，默认 all）、keyword（关键词，默认空）、"
            + "page（页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE + "）、size（每页条数，默认20，最大500）。"
            + "返回：分页列表。")
    public String getMarketNewsData(
            @ToolParam(description = "分类，默认 all", required = false) String category,
            @ToolParam(description = "是否中国相关，默认 true", required = false) Boolean chinaRelated,
            @ToolParam(description = "关注领域，默认 all", required = false) String focusArea,
            @ToolParam(description = "关键词，默认空", required = false) String keyword,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer size) {
        Map<String, String> params = params();
        putIfNotNull(params, "category", category != null ? category : "all");
        putIfNotNull(params, "china_related", chinaRelated != null ? chinaRelated : true);
        putIfNotNull(params, "focus_area", focusArea != null ? focusArea : "all");
        putIfNotNull(params, "keyword", keyword != null ? keyword : "");
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "size", size != null ? size : 20);
        return executeGet("getMarketNewsData", "/backend/market/news/data", params);
    }

    // ==================== McpAccessController：MCP 访问管理 ====================

    @Tool(description = "查询当前用户的 MCP 访问令牌数据。无需传入任何参数。")
    public String getMcpAccessData() {
        return executeGet("getMcpAccessData", "/backend/ai-mcp-access/tokens", params());
    }

    @Tool(description = "分页查询 MCP 调用历史。"
            + "参数：service（服务名，默认 all）、tool（工具名，可选）、"
            + "status（状态，默认 all）、start_date（开始日期 yyyy-MM-dd，可选）、"
            + "end_date（结束日期 yyyy-MM-dd，可选）、page_num（页码，默认1）、page_size（每页条数，默认20，最大500）。"
            + "返回：分页列表。")
    public String queryMcpHistory(
            @ToolParam(description = "服务名，默认 all", required = false) String service,
            @ToolParam(description = "工具名，可选", required = false) String tool,
            @ToolParam(description = "状态，默认 all", required = false) String status,
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "service", service != null ? service : "all");
        putIfNotNull(params, "tool", tool);
        putIfNotNull(params, "status", status != null ? status : "all");
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        return executeGet("queryMcpHistory", "/backend/ai-mcp-access/history", params);
    }

    @Tool(description = "查询 MCP 调用历史详情。"
            + "参数：timestamp（时间戳，必填）、tool_name（工具名，必填）")
    public String getMcpVisitDetail(
            @ToolParam(description = "时间戳") String timestamp,
            @ToolParam(description = "工具名") String toolName) {
        Map<String, String> params = params();
        params.put("timestamp", timestamp);
        params.put("tool_name", toolName);
        return executeGet("getMcpVisitDetail", "/backend/ai-mcp-access/history/detail", params);
    }

    @Tool(description = "申请 MCP 访问令牌。参数：service_type（服务类型，必填）")
    public String applyMcpToken(
            @ToolParam(description = "服务类型") String serviceType) {
        Map<String, Object> body = new HashMap<>();
        body.put("service_type", serviceType);
        return executePost("applyMcpToken", "/backend/ai-mcp-access/token/apply", body);
    }

    @Tool(description = "重新生成 MCP 访问令牌。参数：service_type（服务类型，必填）")
    public String regenerateMcpToken(
            @ToolParam(description = "服务类型") String serviceType) {
        Map<String, Object> body = new HashMap<>();
        body.put("service_type", serviceType);
        return executePost("regenerateMcpToken", "/backend/ai-mcp-access/token/regenerate", body);
    }

    @Tool(description = "撤销当前用户的 MCP 访问令牌。参数：service_type（服务类型，必填）")
    public String revokeMcpToken(
            @ToolParam(description = "服务类型") String serviceType) {
        Map<String, Object> body = new HashMap<>();
        body.put("service_type", serviceType);
        return executePost("revokeMcpToken", "/backend/ai-mcp-access/token/revoke", body);
    }

    @Tool(description = "管理员查询 MCP 总览汇总。无需传入任何参数。")
    public String getMcpAdminSummary() {
        return executeGet("getMcpAdminSummary", "/backend/ai-mcp-access/admin/summary", params());
    }

    @Tool(description = "管理员分页查询 MCP 用户列表。"
            + "参数：token_type（令牌类型，默认 all）、email（邮箱，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40，最大500）。"
            + "返回：分页列表。")
    public String queryMcpAdminUsers(
            @ToolParam(description = "令牌类型，默认 all", required = false) String tokenType,
            @ToolParam(description = "邮箱，可选", required = false) String email,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "token_type", tokenType != null ? tokenType : "all");
        putIfNotNull(params, "email", email);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("queryMcpAdminUsers", "/backend/ai-mcp-access/admin/users", params);
    }

    @Tool(description = "管理员分页查询 MCP 用量明细。"
            + "参数：email（邮箱，可选）、token_type（令牌类型，默认 all）、tool（工具名，可选）、"
            + "start_date（开始日期 yyyy-MM-dd，可选）、end_date（结束日期 yyyy-MM-dd，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40，最大500）。"
            + "返回：分页列表。")
    public String queryMcpAdminUsage(
            @ToolParam(description = "邮箱，可选", required = false) String email,
            @ToolParam(description = "令牌类型，默认 all", required = false) String tokenType,
            @ToolParam(description = "工具名，可选", required = false) String tool,
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "email", email);
        putIfNotNull(params, "token_type", tokenType != null ? tokenType : "all");
        putIfNotNull(params, "tool", tool);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("queryMcpAdminUsage", "/backend/ai-mcp-access/admin/usage", params);
    }

    @Tool(description = "管理员查询指定用户的 MCP 详情。参数：user_email（用户邮箱，必填）")
    public String getMcpAdminUserDetail(
            @ToolParam(description = "用户邮箱") String userEmail) {
        Map<String, String> params = params();
        params.put("user_email", userEmail);
        return executeGet("getMcpAdminUserDetail", "/backend/ai-mcp-access/admin/users/detail", params);
    }

    @Tool(description = "管理员撤销指定用户的 MCP 令牌。"
            + "参数：user_email（用户邮箱，必填）、service_type（服务类型，必填）")
    public String adminRevokeMcpToken(
            @ToolParam(description = "用户邮箱") String userEmail,
            @ToolParam(description = "服务类型") String serviceType) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_email", userEmail);
        body.put("service_type", serviceType);
        return executePost("adminRevokeMcpToken", "/backend/ai-mcp-access/admin/token/revoke", body);
    }

    // ==================== SubCpImportMgtController：子 CP 引入管理 ====================

    @Tool(description = "查询子 CP 引入列表。"
            + "参数：cp_id（CP ID，必填）、year（年份，可选）")
    public String querySubCpImport(
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "年份，如 2026，可选", required = false) Integer year) {
        Map<String, String> params = params();
        params.put("cp_id", String.valueOf(cpId));
        putIfNotNull(params, "year", year);
        return executeGet("querySubCpImport", "/backend/sub-cp-import-mgt/query", params);
    }

    @Tool(description = "查询子 CP 引入记录详情（含层级、引入日期、部门类型、创建时间等引入信息）。"
            + "参数：cp_id（CP ID，必填）、sub_cp_id（子 CP ID，必填）")
    public String getSubCpImportByCpIdAndSubCpId(
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID") Integer subCpId) {
        Map<String, String> params = params();
        params.put("cp_id", String.valueOf(cpId));
        params.put("sub_cp_id", String.valueOf(subCpId));
        return executeGet("getSubCpImportByCpIdAndSubCpId",
                "/backend/sub-cp-import-mgt/get-by-cp-id-and-sub-cp-id", params);
    }

    @Tool(description = "查询子 CP 本身的基础信息（仅 ID/名称/类型，不含引入记录信息；如需引入信息用 getSubCpImportByCpIdAndSubCpId）。"
            + "参数：cp_id（CP ID，必填）、sub_cp_id（子 CP ID，必填）")
    public String getSubCp(
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID") Integer subCpId) {
        Map<String, String> params = params();
        params.put("cp_id", String.valueOf(cpId));
        params.put("sub_cp_id", String.valueOf(subCpId));
        return executeGet("getSubCp", "/backend/sub-cp-import-mgt/get-sub-cp", params);
    }

    @Tool(description = "新增子 CP 引入记录。"
            + "参数：cp_id（CP ID，必填）、sub_cp_id（子 CP ID，必填）、lvl（层级，必填）、"
            + "import_date（引入日期 yyyy-MM-dd，必填）、dept_type（部门类型，必填）、user_id（用户ID，必填）")
    public String addSubCpImport(
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID") Integer subCpId,
            @ToolParam(description = "层级") Integer lvl,
            @ToolParam(description = "引入日期 yyyy-MM-dd") String importDate,
            @ToolParam(description = "部门类型") Integer deptType,
            @ToolParam(description = "用户ID") Integer userId) {
        Map<String, Object> body = new HashMap<>();
        body.put("cp_id", cpId);
        body.put("sub_cp_id", subCpId);
        body.put("lvl", lvl);
        body.put("import_date", importDate);
        body.put("dept_type", deptType);
        body.put("user_id", userId);
        return executePost("addSubCpImport", "/backend/sub-cp-import-mgt", body);
    }

    @Tool(description = "查询子 CP 引入管理可选用户列表。无需传入任何参数。")
    public String querySubCpImportUser() {
        return executeGet("querySubCpImportUser", "/backend/sub-cp-import-mgt/query-user", params());
    }

    // ==================== SubCpPlayDataController：子 CP 播放数据 ====================

    @Tool(description = "查询子 CP 播放数据可选渠道 ID 列表。无需传入任何参数。")
    public String querySubCpPlayDataSpId() {
        return executeGet("querySubCpPlayDataSpId", "/backend/sub-cp-play-data/query-sp-id", params());
    }

    @Tool(description = "查询子 CP 月度播放量汇总。"
            + "参数：src（数据源，必填）、cp_id（CP ID，必填）、"
            + "sub_cp_id_arr（子 CP ID 列表，可选）、sp_id_arr（渠道 ID 列表，可选）、"
            + "min_year_mth（最小年月，格式 yyyy-MM，可选）、max_year_mth（最大年月，可选）、"
            + "min_import_year_mth（最小引入年月，可选）、max_import_year_mth（最大引入年月，可选）。"
            + "返回：按月汇总数据。")
    public String querySubCpMthPlayCnt(
            @ToolParam(description = "数据源") Integer src,
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID 列表，逗号分隔，如 1,2,3，可选", required = false) String subCpIdArr,
            @ToolParam(description = "渠道 ID 列表，逗号分隔，可选", required = false) String spIdArr,
            @ToolParam(description = "最小年月 yyyy-MM，可选", required = false) String minYearMth,
            @ToolParam(description = "最大年月 yyyy-MM，可选", required = false) String maxYearMth,
            @ToolParam(description = "最小引入年月 yyyy-MM，可选", required = false) String minImportYearMth,
            @ToolParam(description = "最大引入年月 yyyy-MM，可选", required = false) String maxImportYearMth) {
        Map<String, String> params = params();
        params.put("src", String.valueOf(src));
        params.put("cp_id", String.valueOf(cpId));
        putIfNotNull(params, "sub_cp_id_arr", subCpIdArr);
        putIfNotNull(params, "sp_id_arr", spIdArr);
        putIfNotNull(params, "min_year_mth", minYearMth);
        putIfNotNull(params, "max_year_mth", maxYearMth);
        putIfNotNull(params, "min_import_year_mth", minImportYearMth);
        putIfNotNull(params, "max_import_year_mth", maxImportYearMth);
        return executeGet("querySubCpMthPlayCnt", "/backend/sub-cp-play-data/query-mth-play-cnt", params);
    }

    @Tool(description = "分页查询子 CP CP 维度明细。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认10，最大500）、"
            + "src（数据源，必填）、cp_id（CP ID，必填）、"
            + "sub_cp_id_arr（子 CP ID 列表，可选）、sp_id_arr（渠道 ID 列表，可选）、"
            + "min_year_mth/max_year_mth（年月范围，可选）、"
            + "min_import_year_mth/max_import_year_mth（引入年月范围，可选）。"
            + "返回：分页列表。")
    public String querySubCpCpDetail(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "数据源") Integer src,
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID 列表，逗号分隔，可选", required = false) String subCpIdArr,
            @ToolParam(description = "渠道 ID 列表，逗号分隔，可选", required = false) String spIdArr,
            @ToolParam(description = "最小年月 yyyy-MM，可选", required = false) String minYearMth,
            @ToolParam(description = "最大年月 yyyy-MM，可选", required = false) String maxYearMth,
            @ToolParam(description = "最小引入年月 yyyy-MM，可选", required = false) String minImportYearMth,
            @ToolParam(description = "最大引入年月 yyyy-MM，可选", required = false) String maxImportYearMth) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        params.put("src", String.valueOf(src));
        params.put("cp_id", String.valueOf(cpId));
        putIfNotNull(params, "sub_cp_id_arr", subCpIdArr);
        putIfNotNull(params, "sp_id_arr", spIdArr);
        putIfNotNull(params, "min_year_mth", minYearMth);
        putIfNotNull(params, "max_year_mth", maxYearMth);
        putIfNotNull(params, "min_import_year_mth", minImportYearMth);
        putIfNotNull(params, "max_import_year_mth", maxImportYearMth);
        return executeGet("querySubCpCpDetail", "/backend/sub-cp-play-data/query-cp-detail", params);
    }

    @Tool(description = "分页查询子 CP 歌曲维度明细（与 querySubCpCpDetail 同参数，本工具按歌曲粒度返回）。"
            + "参数同 querySubCpCpDetail。返回：分页列表。")
    public String querySubCpTrackDetail(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "数据源") Integer src,
            @ToolParam(description = "CP ID") Integer cpId,
            @ToolParam(description = "子 CP ID 列表，逗号分隔，可选", required = false) String subCpIdArr,
            @ToolParam(description = "渠道 ID 列表，逗号分隔，可选", required = false) String spIdArr,
            @ToolParam(description = "最小年月 yyyy-MM，可选", required = false) String minYearMth,
            @ToolParam(description = "最大年月 yyyy-MM，可选", required = false) String maxYearMth,
            @ToolParam(description = "最小引入年月 yyyy-MM，可选", required = false) String minImportYearMth,
            @ToolParam(description = "最大引入年月 yyyy-MM，可选", required = false) String maxImportYearMth) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        params.put("src", String.valueOf(src));
        params.put("cp_id", String.valueOf(cpId));
        putIfNotNull(params, "sub_cp_id_arr", subCpIdArr);
        putIfNotNull(params, "sp_id_arr", spIdArr);
        putIfNotNull(params, "min_year_mth", minYearMth);
        putIfNotNull(params, "max_year_mth", maxYearMth);
        putIfNotNull(params, "min_import_year_mth", minImportYearMth);
        putIfNotNull(params, "max_import_year_mth", maxImportYearMth);
        return executeGet("querySubCpTrackDetail", "/backend/sub-cp-play-data/query-track-detail", params);
    }

    // ==================== TaskCenterController：任务中心 ====================

    @Tool(description = "分页查询任务中心任务列表。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认20，最大500）、"
            + "biz_type（业务类型，可选）、status_code（状态码，可选）、"
            + "task_name（任务名关键词，支持模糊匹配，可选）、start_date（开始时间 yyyy-MM-dd HH:mm:ss，可选）、"
            + "end_date（结束时间 yyyy-MM-dd HH:mm:ss，可选）。返回：分页列表。")
    public String queryTasksByPage(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize,
            @ToolParam(description = "业务类型，可选", required = false) Integer bizType,
            @ToolParam(description = "状态码，可选", required = false) Integer statusCode,
            @ToolParam(description = "任务名关键词，支持模糊匹配，可选", required = false) String taskName,
            @ToolParam(description = "开始时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String startDate,
            @ToolParam(description = "结束时间 yyyy-MM-dd HH:mm:ss，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        putIfNotNull(params, "biz_type", bizType);
        putIfNotNull(params, "status_code", statusCode);
        putIfNotNull(params, "task_name", taskName);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("queryTasksByPage", "/backend/task-center/query-by-page", params);
    }

    @Tool(description = "获取任务下载链接。参数：task_id（任务 ID，必填）、file_type（文件类型，必填）")
    public String downloadTask(
            @ToolParam(description = "任务 ID") Integer taskId,
            @ToolParam(description = "文件类型") Integer fileType) {
        Map<String, String> params = params();
        params.put("task_id", String.valueOf(taskId));
        params.put("file_type", String.valueOf(fileType));
        return executeGet("downloadTask", "/backend/task-center/download", params);
    }

    @Tool(description = "查询任务中心可选任务类型列表。无需传入任何参数。")
    public String getTaskTypes() {
        return executeGet("getTaskTypes", "/backend/task-center/task-types", params());
    }

    @Tool(description = "查询当前用户的任务中心统计信息，包括已导入、执行中、失败数量。无需传入任何参数。")
    public String getTaskStats() {
        return executeGet("getTaskStats", "/backend/task-center/stats", params());
    }

    @Tool(description = "创建任务中心任务。注意：本工具无法上传文件，仅支持无需上传文件的场景，"
            + "即 type=7（评估三年播放量）且传入 parent_task_id（复用父任务的导入文件）时使用；"
            + "其他任务类型因必须上传 Excel 文件，请引导用户到任务中心页面手动创建。"
            + "参数：type（任务类型编码，必填，可通过 getTaskTypes 查询）、"
            + "taskName（任务名，可选；注意本接口请求参数名为 taskName，与 queryTasksByPage 的 task_name 不同）、"
            + "parentTaskId（父任务 ID，type=7 不上传文件时必填）、"
            + "yearDecline（年度衰减比例，可选）")
    public String addTask(
            @ToolParam(description = "任务类型编码，如 7=评估三年播放量") Integer type,
            @ToolParam(description = "任务名，可选；请求参数名为 taskName", required = false) String taskName,
            @ToolParam(description = "父任务 ID，type=7 不上传文件时必填", required = false) Integer parentTaskId,
            @ToolParam(description = "年度衰减比例，可选", required = false) String yearDecline) {
        Map<String, String> params = params();
        params.put("type", String.valueOf(type));
        putIfNotNull(params, "taskName", taskName);
        putIfNotNull(params, "parentTaskId", parentTaskId);
        putIfNotNull(params, "yearDecline", yearDecline);
        return executePostQuery("addTask", "/backend/task-center/add", params);
    }

    // ==================== TmeTrackCompareController：TME 版权歌曲比对 ====================

    @Tool(description = "分页查询 TME 版权歌曲比对数据。GET 查询参数（camelCase）均可选："
            + "startDate/endDate（日期范围）、trackName/albumName/artistName（歌曲/专辑/艺人名，支持模糊匹配）、"
            + "dmhCode/cloudMapId/tmeCenterId（编码）、cpId/subCpId/subCpName（CP 信息，填 subCpId 需同时给 cpId）、"
            + "trackOwn（归属）、isOnlyTmeId/isOnlyDmhCode（0=仅无/1=仅有/2=不限）、"
            + "isSummary（0=按单日单歌曲/1=按歌曲汇总）、payMode/launchStatus/hideReason"
            + "（付费模式/上架状态/隐藏原因，数值选项）、recordCopyright/wordCopyright/songCopyright"
            + "（各版权）、isQuery、sortFields/sortOrders（排序字段/方向，逗号分隔）。"
            + "返回：分页列表。")
    public String queryTmeTrackData(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String trackName,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artistName,
            @ToolParam(description = "DMH 编码，可选", required = false) String dmhCode,
            @ToolParam(description = "云图 ID，可选", required = false) String cloudMapId,
            @ToolParam(description = "TME 中心 ID，可选", required = false) String tmeCenterId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "子 CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "子 CP 名称，可选", required = false) String subCpName,
            @ToolParam(description = "归属，可选", required = false) String trackOwn,
            @ToolParam(description = "TME ID 匹配：0=仅无TME ID，1=仅有TME ID，2=不限，可选", required = false) Integer isOnlyTmeId,
            @ToolParam(description = "唯一码匹配：0=仅无唯一码，1=仅有唯一码，2=不限，可选", required = false) Integer isOnlyDmhCode,
            @ToolParam(description = "展示方式：0=按单日单歌曲，1=按歌曲汇总展示，可选", required = false) Integer isSummary,
            @ToolParam(description = "付费模式，可选", required = false) String payMode,
            @ToolParam(description = "上架状态，可选", required = false) String launchStatus,
            @ToolParam(description = "隐藏原因，可选", required = false) String hideReason,
            @ToolParam(description = "录音版权，可选", required = false) String recordCopyright,
            @ToolParam(description = "词版权，可选", required = false) String wordCopyright,
            @ToolParam(description = "曲版权，可选", required = false) String songCopyright,
            @ToolParam(description = "是否查询，可选", required = false) Boolean isQuery,
            @ToolParam(description = "排序字段，逗号分隔，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，可选", required = false) String sortOrders) {
        Map<String, String> params = params();
        putIfNotNull(params, "startDate", startDate);
        putIfNotNull(params, "endDate", endDate);
        putIfNotNull(params, "trackName", trackName);
        putIfNotNull(params, "albumName", albumName);
        putIfNotNull(params, "artistName", artistName);
        putIfNotNull(params, "dmhCode", dmhCode);
        putIfNotNull(params, "cloudMapId", cloudMapId);
        putIfNotNull(params, "tmeCenterId", tmeCenterId);
        putIfNotNull(params, "cpId", cpId);
        putIfNotNull(params, "subCpId", subCpId);
        putIfNotNull(params, "subCpName", subCpName);
        putIfNotNull(params, "trackOwn", trackOwn);
        putIfNotNull(params, "isOnlyTmeId", isOnlyTmeId);
        putIfNotNull(params, "isOnlyDmhCode", isOnlyDmhCode);
        putIfNotNull(params, "isSummary", isSummary);
        putIfNotNull(params, "payMode", payMode);
        putIfNotNull(params, "launchStatus", launchStatus);
        putIfNotNull(params, "hideReason", hideReason);
        putIfNotNull(params, "recordCopyright", recordCopyright);
        putIfNotNull(params, "wordCopyright", wordCopyright);
        putIfNotNull(params, "songCopyright", songCopyright);
        putIfNotNull(params, "isQuery", isQuery);
        putIfNotNull(params, "sortFields", sortFields);
        putIfNotNull(params, "sortOrders", sortOrders);
        return executeGet("queryTmeTrackData", "/backend/lab-dmh-data/tme/track-data", params);
    }

    @Tool(description = "查询 TME 比对 CP 列表。无需传入任何参数。")
    public String getTmeCpList() {
        return executeGet("getTmeCpList", "/backend/lab-dmh-data/tme/cp-list", params());
    }

    @Tool(description = "查询 TME 比对歌曲归属列表。无需传入任何参数。")
    public String getTmeTrackOwnList() {
        return executeGet("getTmeTrackOwnList", "/backend/lab-dmh-data/tme/track-own-list", params());
    }

    @Tool(description = "导出 TME 版权歌曲比对数据（异步任务，返回任务ID）。"
            + "参数同 queryTmeTrackData；导出任务创建后需到任务中心查看进度。")
    public String exportTmeTrackData(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String trackName,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artistName,
            @ToolParam(description = "DMH 编码，可选", required = false) String dmhCode,
            @ToolParam(description = "云图 ID，可选", required = false) String cloudMapId,
            @ToolParam(description = "TME 中心 ID，可选", required = false) String tmeCenterId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "子 CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "子 CP 名称，可选", required = false) String subCpName,
            @ToolParam(description = "归属，可选", required = false) String trackOwn) {
        Map<String, String> params = params();
        putIfNotNull(params, "startDate", startDate);
        putIfNotNull(params, "endDate", endDate);
        putIfNotNull(params, "trackName", trackName);
        putIfNotNull(params, "albumName", albumName);
        putIfNotNull(params, "artistName", artistName);
        putIfNotNull(params, "dmhCode", dmhCode);
        putIfNotNull(params, "cloudMapId", cloudMapId);
        putIfNotNull(params, "tmeCenterId", tmeCenterId);
        putIfNotNull(params, "cpId", cpId);
        putIfNotNull(params, "subCpId", subCpId);
        putIfNotNull(params, "subCpName", subCpName);
        putIfNotNull(params, "trackOwn", trackOwn);
        return executeGet("exportTmeTrackData", "/backend/lab-dmh-data/tme/export-track-data", params);
    }

    @Tool(description = "按歌曲名模糊查询 TME 歌曲列表，用于联想输入。参数：name（歌曲名，支持模糊匹配，必填）。"
            + "返回：歌曲名候选列表。")
    public String getTmeTrackByFuzzyName(
            @ToolParam(description = "歌曲名，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("getTmeTrackByFuzzyName", "/backend/lab-dmh-data/tme/track-fuzzy-name", params);
    }

    @Tool(description = "按专辑名模糊查询 TME 专辑列表，用于联想输入。参数：name（专辑名，支持模糊匹配，必填）。"
            + "返回：专辑名候选列表。")
    public String getTmeAlbumByFuzzyName(
            @ToolParam(description = "专辑名，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("getTmeAlbumByFuzzyName", "/backend/lab-dmh-data/tme/album-fuzzy-name", params);
    }

    @Tool(description = "按艺人名模糊查询 TME 艺人列表，用于联想输入。参数：name（艺人名，支持模糊匹配，必填）。"
            + "返回：艺人名候选列表。")
    public String getTmeArtistByFuzzyName(
            @ToolParam(description = "艺人名，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("getTmeArtistByFuzzyName", "/backend/lab-dmh-data/tme/artist-fuzzy-name", params);
    }

    @Tool(description = "更新 TME 版权歌曲比对数据。参数：param（更新参数 JSON 字符串，必填，"
            + "snake_case 字段，第三代ID关联用 third_id/tsid、变更前ID用 old_third_id/old_tsid，"
            + "另有 date_range/track_name/album_name/artist_name/isrc/upc 等可批量覆盖，见前端 UpdateTrackComVo）")
    public String updateTmeTrackData(
            @ToolParam(description = "更新参数 JSON 字符串，snake_case 字段，如 "
                    + "{\"third_id\":\"...\",\"tsid\":\"...\",\"old_third_id\":\"...\",\"old_tsid\":\"...\","
                    + "\"date_range\":\"...\",\"track_name\":\"...\",\"album_name\":\"...\",\"artist_name\":\"...\""
                    + ",\"isrc\":\"...\",\"upc\":\"...\"}") String param) {
        return executePost("updateTmeTrackData", "/backend/lab-dmh-data/tme/update-track-data", param);
    }

    @Tool(description = "查询 TME 比对子 CP 列表，支持按名称筛选。"
            + "参数：keyword（子 CP 名称关键词，支持模糊匹配，可选）。"
            + "返回：子 CP ID 与名称的键值对列表。")
    public String getTmeSubCpList(
            @ToolParam(description = "子 CP 名称关键词，支持模糊匹配，可选", required = false) String keyword) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        return executeGet("getTmeSubCpList", "/backend/lab-dmh-data/tme/sub-cp-list", params);
    }

    // ==================== TrackDataDailyAuditController：日数据审计 ====================

    @Tool(description = "按日期查询歌曲日数据审计信息。"
            + "参数：use_date（使用日期 yyyy-MM-dd，必填）")
    public String queryTrackDataAudit(
            @ToolParam(description = "使用日期 yyyy-MM-dd") String useDate) {
        Map<String, String> params = params();
        params.put("use_date", useDate);
        return executeGet("queryTrackDataAudit", "/backend/track-data-daily-audit/query-track-data-audit", params);
    }

    @Tool(description = "查询终态数据的最大使用日期。无需传入任何参数。")
    public String getFinalMaxUseDate() {
        return executeGet("getFinalMaxUseDate", "/backend/track-data-daily-audit/get-final-max-use-date", params());
    }

    @Tool(description = "查询所有数据的最大使用日期。无需传入任何参数。")
    public String getAllMaxUseDate() {
        return executeGet("getAllMaxUseDate", "/backend/track-data-daily-audit/get-all-max-use-date", params());
    }

    @Tool(description = "提交歌曲日数据审计。"
            + "参数：use_date（使用日期 yyyy-MM-dd，必填）、audit_type（审计类型 APPROVE/WITHDRAW，即通过/撤回，必填）")
    public String auditTrackData(
            @ToolParam(description = "使用日期 yyyy-MM-dd") String useDate,
            @ToolParam(description = "审计类型，APPROVE 或 WITHDRAW（即通过/撤回）") String auditType) {
        Map<String, Object> body = new HashMap<>();
        body.put("use_date", useDate);
        body.put("audit_type", auditType);
        return executePost("auditTrackData", "/backend/track-data-daily-audit/audit", body);
    }

    // ==================== TrackLibraryEvaluationController：曲库评估 ====================

    @Tool(description = "查询当前用户的曲库评估任务统计，包括已导入、执行中、失败数量。无需传入任何参数。")
    public String getTrackLibraryEvaluationStats() {
        return executeGet("getTrackLibraryEvaluationStats",
                "/backend/lab/track-library-evaluation/stats", params());
    }

    // ==================== DmhVictorController：DMH Victor 白名单 ====================

    @Tool(description = "保存 DMH Victor 白名单。"
            + "参数：asset_id（资产 ID，必填）、plat_id（平台 ID，内部 Plat 编号，必填）、third_code（第三方编码，必填）")
    public String saveVictorWhitelist(
            @ToolParam(description = "资产 ID") String assetId,
            @ToolParam(description = "平台 ID（内部 Plat 编号：43=TME、3=网易云、7=抖音、42=汽水等）") Integer platId,
            @ToolParam(description = "第三方编码") String thirdCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        body.put("plat_id", platId);
        body.put("third_code", thirdCode);
        return executePost("saveVictorWhitelist", "/dmh-victor-whitelist", body);
    }

    // ==================== TdcArController：AR 艺人粉丝 ====================

    @Tool(description = "记录 AR 私信日志（RPA 类型）。"
            + "参数：plat_id（平台 ID，内部 Plat 编号，必填）、artist_third_id（艺人第三方 ID，必填）、"
            + "fans_third_id（粉丝第三方 ID，必填）、send_ts（发送时间戳，毫秒，必填）")
    public String recordTdcArMsgLog(
            @ToolParam(description = "平台 ID（内部 Plat 编号：43=TME、3=网易云、7=抖音、42=汽水等）") Integer platId,
            @ToolParam(description = "艺人第三方 ID") String artistThirdId,
            @ToolParam(description = "粉丝第三方 ID") String fansThirdId,
            @ToolParam(description = "发送时间戳，毫秒") Long sendTs) {
        Map<String, Object> body = new HashMap<>();
        body.put("plat_id", platId);
        body.put("artist_third_id", artistThirdId);
        body.put("fans_third_id", fansThirdId);
        body.put("send_ts", sendTs);
        return executePost("recordTdcArMsgLog", "/tdc-ar/tdc-ar-msg-log", body);
    }

    @Tool(description = "记录爬虫异常用户。"
            + "参数：user_id（爬虫平台用户标识，对应渠道的用户 ID，字符串，必填）、plat_id（平台 ID，内部 Plat 编号，必填）")
    public String recordErrorUser(
            @ToolParam(description = "爬虫平台用户标识（对应渠道的用户 ID，字符串）") String userId,
            @ToolParam(description = "平台 ID（内部 Plat 编号：43=TME、3=网易云、7=抖音、42=汽水等）") Integer platId) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_id", userId);
        body.put("plat_id", platId);
        return executePost("recordErrorUser", "/tdc-ar/error-user", body);
    }

    @Tool(description = "新增 AR 艺人粉丝列表。"
            + "参数：plat_id（平台 ID，内部 Plat 编号，必填）、artist_id_type（艺人 ID 类型，必填）、"
            + "artist_third_id（艺人第三方 ID，必填）、user_detail_arr（用户详情列表 JSON，必填）、"
            + "create_ts（创建时间戳，毫秒，必填）")
    public String addTdcArArtistFans(
            @ToolParam(description = "平台 ID（内部 Plat 编号：43=TME、3=网易云、7=抖音、42=汽水等）") Integer platId,
            @ToolParam(description = "艺人 ID 类型") Integer artistIdType,
            @ToolParam(description = "艺人第三方 ID") String artistThirdId,
            @ToolParam(description = "用户详情列表 JSON 字符串") String userDetailArr,
            @ToolParam(description = "创建时间戳，毫秒") Long createTs) {
        Map<String, Object> body = new HashMap<>();
        body.put("plat_id", platId);
        body.put("artist_id_type", artistIdType);
        body.put("artist_third_id", artistThirdId);
        body.put("user_detail_arr", userDetailArr);
        body.put("create_ts", createTs);
        return executePost("addTdcArArtistFans", "/tdc-ar/add-tdc-ar-artist-fans", body);
    }

    // ==================== 内部辅助方法 ====================

    /**
     * 向 body Map 中放入非 null 值（用于 POST/PUT/DELETE 请求体）。
     * 与基类 putIfNotNull（用于 GET query 参数）区分。
     */
    private void putIfNotNullBody(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
