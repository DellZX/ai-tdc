package com.aitdc.service.permission;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.mapper.BackendAuthMapper;
import com.aitdc.mapper.BackendGroupAuthMapper;
import com.aitdc.mapper.BackendGroupMapper;
import com.aitdc.mapper.BackendGroupRoleMapper;
import com.aitdc.mapper.BackendOperationMapper;
import com.aitdc.mapper.BackendRoleAuthMapper;
import com.aitdc.mapper.BackendRoleMapper;
import com.aitdc.mapper.BackendUserAuthMapper;
import com.aitdc.mapper.BackendUserGroupMapper;
import com.aitdc.mapper.BackendUserRoleMapper;
import com.aitdc.model.BackendAuth;
import com.aitdc.model.BackendGroup;
import com.aitdc.model.BackendGroupAuth;
import com.aitdc.model.BackendGroupRole;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.BackendRole;
import com.aitdc.model.BackendRoleAuth;
import com.aitdc.model.BackendUserAuth;
import com.aitdc.model.BackendUserGroup;
import com.aitdc.model.BackendUserRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * BackendAuthService 权限解析链测试（复现线上真实拓扑）。
 *
 * <p>背景: liuqi02(user 110) 在页面上可见"大石侵权歌曲监控", 但 AI 工具链曾报无权限。
 * 根因: 旧版 queryRelByUserId 只查直属组/直挂角色, 丢失了组树与角色树的向下继承;
 * 拥有父组 59(大石版权) 时, 挂在子组 60(大石版权运营) 上的角色 dmh_lyrics 拿不到,
 * 导致叶子操作码 dashi_copyright:query 缺失。</p>
 *
 * <p>本测试按线上真实数据拓扑(10.16.10.82/center_data)构造 mock:
 * user 110 → 直属组 {59, 2} → 组树 26→59→60 → 组60 挂角色 99(dmh_lyrics)
 * → 角色99 挂 auth 387 → 操作 198(dashi_copyright) → 叶子 199(dashi_copyright:query)。</p>
 *
 * @author ai-tdc
 * @date 2026-10-19
 */
class BackendAuthServicePermissionChainTest {

    /** 关键 auth id: 角色 dmh_lyrics(99) → 操作 198(dashi_copyright 父码) */
    private static final int DASHI_AUTH_ID = 387;

    private BackendUserAuthMapper backendUserAuthMapper;
    private BackendUserGroupMapper backendUserGroupMapper;
    private BackendGroupAuthMapper backendGroupAuthMapper;
    private BackendGroupRoleMapper backendGroupRoleMapper;
    private BackendUserRoleMapper backendUserRoleMapper;
    private BackendRoleAuthMapper backendRoleAuthMapper;
    private BackendAuthMapper backendAuthMapper;
    private BackendGroupMapper backendGroupMapper;
    private BackendRoleMapper backendRoleMapper;
    private BackendOperationMapper backendOperationMapper;

    private BackendAuthService backendAuthService;

    @BeforeEach
    void setUp() {
        backendUserAuthMapper = Mockito.mock(BackendUserAuthMapper.class);
        backendUserGroupMapper = Mockito.mock(BackendUserGroupMapper.class);
        backendGroupAuthMapper = Mockito.mock(BackendGroupAuthMapper.class);
        backendGroupRoleMapper = Mockito.mock(BackendGroupRoleMapper.class);
        backendUserRoleMapper = Mockito.mock(BackendUserRoleMapper.class);
        backendRoleAuthMapper = Mockito.mock(BackendRoleAuthMapper.class);
        backendAuthMapper = Mockito.mock(BackendAuthMapper.class);
        backendGroupMapper = Mockito.mock(BackendGroupMapper.class);
        backendRoleMapper = Mockito.mock(BackendRoleMapper.class);
        backendOperationMapper = Mockito.mock(BackendOperationMapper.class);

        backendAuthService = new BackendAuthService(backendUserAuthMapper, backendUserGroupMapper,
                backendGroupAuthMapper, backendGroupRoleMapper, backendUserRoleMapper,
                backendRoleAuthMapper, backendAuthMapper, backendGroupMapper, backendRoleMapper);
    }

    // ---------- 构造器辅助 ----------

    private BackendGroup group(int id, Integer parentId) {
        BackendGroup g = new BackendGroup();
        g.setId(id);
        g.setParentId(parentId);
        return g;
    }

    private BackendRole role(int id, Integer parentId) {
        BackendRole r = new BackendRole();
        r.setId(id);
        r.setParentId(parentId);
        return r;
    }

    private BackendAuth auth(int id, int itemId, int type) {
        BackendAuth a = new BackendAuth();
        a.setId(id);
        a.setItemId(itemId);
        a.setType(type);
        return a;
    }

    private BackendOperation op(int id, int parentId, String name) {
        BackendOperation o = new BackendOperation();
        o.setId(id);
        o.setParentId(parentId);
        o.setName(name);
        return o;
    }

    private BackendUserGroup userGroup(int userId, int groupId) {
        BackendUserGroup ug = new BackendUserGroup();
        ug.setUserId(userId);
        ug.setGroupId(groupId);
        return ug;
    }

    private BackendUserAuth userAuth(int userId, int authId) {
        BackendUserAuth ua = new BackendUserAuth();
        ua.setUserId(userId);
        ua.setAuthId(authId);
        return ua;
    }

    private BackendUserRole userRole(int userId, int roleId) {
        BackendUserRole ur = new BackendUserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        return ur;
    }

    private BackendGroupAuth groupAuth(int groupId, int authId) {
        BackendGroupAuth ga = new BackendGroupAuth();
        ga.setGroupId(groupId);
        ga.setAuthId(authId);
        return ga;
    }

    private BackendGroupRole groupRole(int groupId, int roleId) {
        BackendGroupRole gr = new BackendGroupRole();
        gr.setGroupId(groupId);
        gr.setRoleId(roleId);
        return gr;
    }

    private BackendRoleAuth roleAuth(int roleId, int authId) {
        BackendRoleAuth ra = new BackendRoleAuth();
        ra.setRoleId(roleId);
        ra.setAuthId(authId);
        return ra;
    }

    // ---------- 线上真实数据拓扑 stub ----------

    /**
     * 组树(线上真实结构):
     * 26(数字音乐部) → 59(大石版权) → 60(大石版权运营);  2(普通员工) 独立。
     */
    private void stubGroupTree() {
        when(backendGroupMapper.selectAll()).thenReturn(List.of(
                group(26, 0), group(59, 26), group(60, 59), group(2, 0)));
    }

    /**
     * 模拟真实库的 IN 语义: 按请求到的 groupId 集合返回对应行。
     * 组59 只有 ai-tdc 相关 auth; 关键角色 99 挂在子组 60 上。
     */
    private void stubGroupAuthByDbBehavior() {
        when(backendGroupAuthMapper.selectByGroupIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendGroupAuth> rows = new ArrayList<>();
            if (ids.contains(59)) {
                rows.add(groupAuth(59, 422));
            }
            return rows;
        });
    }

    /** 模拟真实库: 组60 → 角色99(dmh_lyrics); 组2 → 角色54(normal_user, 干扰项) */
    private void stubGroupRoleByDbBehavior() {
        when(backendGroupRoleMapper.selectByGroupIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendGroupRole> rows = new ArrayList<>();
            if (ids.contains(60)) {
                rows.add(groupRole(60, 99));
            }
            if (ids.contains(2)) {
                rows.add(groupRole(2, 54));
            }
            return rows;
        });
    }

    /** 模拟真实库: 角色99 → auth 384(菜单) + auth 387(操作198, 关键); 角色54 → auth 301(干扰项) */
    private void stubRoleAuthByDbBehavior() {
        when(backendRoleAuthMapper.selectByRoleIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendRoleAuth> rows = new ArrayList<>();
            if (ids.contains(99)) {
                rows.add(roleAuth(99, 384));
                rows.add(roleAuth(99, DASHI_AUTH_ID));
            }
            if (ids.contains(54)) {
                rows.add(roleAuth(54, 301));
            }
            return rows;
        });
    }

    /** user 110 真实数据: 有直挂 user_auth(ai-tdc 系), 无直挂角色 */
    private void stubUser110DirectRel() {
        when(backendUserAuthMapper.selectByUserId(110)).thenReturn(List.of(userAuth(110, 227)));
        when(backendUserRoleMapper.selectByUserId(110)).thenReturn(List.of());
        when(backendUserGroupMapper.selectByUserId(110)).thenReturn(List.of(
                userGroup(110, 59), userGroup(110, 2)));
    }

    /** 模拟真实库: 按请求的 authId 集合回填 auth 行(IN 语义) */
    private void stubAuthRowsByDbBehavior() {
        when(backendAuthMapper.selectByIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendAuth> all = List.of(
                    auth(227, 227, BackendAuth.Type.OPERATION.getValue()),
                    auth(422, 227, BackendAuth.Type.OPERATION.getValue()),
                    auth(301, 123, BackendAuth.Type.OPERATION.getValue()),
                    auth(384, 195, BackendAuth.Type.MENU.getValue()),
                    auth(DASHI_AUTH_ID, 198, BackendAuth.Type.OPERATION.getValue()));
            return all.stream().filter(a -> ids.contains(a.getId())).collect(Collectors.toList());
        });
    }

    /**
     * 旧逻辑复刻(重构前的实现, 不做组树/角色树展开):
     * 用于证明 bug 存在 —— 同样的 mock 数据下旧逻辑拿不到 auth 387。
     */
    private Set<Integer> oldLogicAuthIds(int userId) {
        Set<Integer> authIds = new LinkedHashSet<>();

        // Path a: user_auth 直挂
        for (BackendUserAuth ua : backendUserAuthMapper.selectByUserId(userId)) {
            if (ua.getAuthId() != null) {
                authIds.add(ua.getAuthId());
            }
        }

        // Path b: user_group → 直属组的 group_auth / group_role (无子组展开)
        Set<Integer> roleIds = new LinkedHashSet<>();
        Set<Integer> groupIds = backendUserGroupMapper.selectByUserId(userId).stream()
                .map(BackendUserGroup::getGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!groupIds.isEmpty()) {
            for (BackendGroupAuth ga : backendGroupAuthMapper.selectByGroupIds(groupIds)) {
                if (ga.getAuthId() != null) {
                    authIds.add(ga.getAuthId());
                }
            }
            for (BackendGroupRole gr : backendGroupRoleMapper.selectByGroupIds(groupIds)) {
                if (gr.getRoleId() != null) {
                    roleIds.add(gr.getRoleId());
                }
            }
        }

        // Path c: user_role → role_auth (无子角色展开)
        for (BackendUserRole ur : backendUserRoleMapper.selectByUserId(userId)) {
            if (ur.getRoleId() != null) {
                roleIds.add(ur.getRoleId());
            }
        }
        if (!roleIds.isEmpty()) {
            for (BackendRoleAuth ra : backendRoleAuthMapper.selectByRoleIds(roleIds)) {
                if (ra.getAuthId() != null) {
                    authIds.add(ra.getAuthId());
                }
            }
        }
        return authIds;
    }

    // ---------- 测试用例 ----------

    @Test
    @DisplayName("旧逻辑(无树展开): 直属组{59,2}拿不到子组60上的 auth 387 —— 复现 bug")
    void oldLogicMissesDashiAuth() {
        stubGroupTree();
        stubGroupAuthByDbBehavior();
        stubGroupRoleByDbBehavior();
        stubRoleAuthByDbBehavior();
        stubUser110DirectRel();

        Set<Integer> oldAuthIds = oldLogicAuthIds(110);

        // 组59/组2 直查只命中角色54的 auth 301 与组59的 auth 422, 关键的 387 缺失
        assertThat(oldAuthIds).contains(301, 422);
        assertThat(oldAuthIds).doesNotContain(DASHI_AUTH_ID);
    }

    @Test
    @DisplayName("新逻辑: 组树展开 59→60 后, 拿到子组60角色 dmh_lyrics 的 auth 387")
    void newLogicResolvesDashiAuthViaGroupSubtree() {
        stubGroupTree();
        stubGroupAuthByDbBehavior();
        stubGroupRoleByDbBehavior();
        stubRoleAuthByDbBehavior();
        stubUser110DirectRel();
        stubAuthRowsByDbBehavior();

        Set<BackendAuth> auths = backendAuthService.queryRelByUserId(110);

        assertThat(auths).extracting(BackendAuth::getId).contains(DASHI_AUTH_ID);
    }

    @Test
    @DisplayName("新逻辑: 角色树展开 —— 直挂父角色50继承子角色51的 auth 900")
    void newLogicResolvesAuthViaRoleSubtree() {
        // 合成拓扑: 用户30 直挂角色50; 角色51 是 50 的子角色, auth 900 挂在 51 上
        when(backendRoleMapper.selectAll()).thenReturn(List.of(role(50, 0), role(51, 50)));
        when(backendGroupMapper.selectAll()).thenReturn(List.of());
        when(backendUserGroupMapper.selectByUserId(30)).thenReturn(List.of());
        when(backendUserRoleMapper.selectByUserId(30)).thenReturn(List.of(userRole(30, 50)));
        when(backendUserAuthMapper.selectByUserId(30)).thenReturn(List.of());
        when(backendGroupAuthMapper.selectByGroupIds(Mockito.anyCollection())).thenReturn(List.of());
        when(backendGroupRoleMapper.selectByGroupIds(Mockito.anyCollection())).thenReturn(List.of());
        when(backendRoleAuthMapper.selectByRoleIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendRoleAuth> rows = new ArrayList<>();
            if (ids.contains(51)) {
                rows.add(roleAuth(51, 900));
            }
            return rows;
        });
        // auth 回填: auth 900 → 操作 999(合成的子角色授权)
        when(backendAuthMapper.selectByIds(Mockito.anyCollection())).thenAnswer(inv -> {
            Collection<?> ids = inv.getArgument(0);
            List<BackendAuth> rows = new ArrayList<>();
            if (ids.contains(900)) {
                rows.add(auth(900, 999, BackendAuth.Type.OPERATION.getValue()));
            }
            return rows;
        });

        // 旧逻辑: 只查 {50}, 拿不到 900
        assertThat(oldLogicAuthIds(30)).doesNotContain(900);

        // 新逻辑: 展开 {50,51}, 拿到 900
        assertThat(backendAuthService.queryRelByUserId(30))
                .extracting(BackendAuth::getId).contains(900);
    }

    @Test
    @DisplayName("端到端: user 110 的叶子 authority 含 dashi_copyright:query(DynamicToolService 放行依据)")
    void endToEndLeafAuthorityContainsDashiCopyrightQuery() {
        stubGroupTree();
        stubGroupAuthByDbBehavior();
        stubGroupRoleByDbBehavior();
        stubRoleAuthByDbBehavior();
        stubUser110DirectRel();

        // auth 227 → 操作227(ai-tdc:chat, 干扰叶子); auth 387 → 操作198(父码)
        when(backendAuthMapper.selectByIds(Mockito.anyCollection())).thenReturn(List.of(
                auth(227, 227, BackendAuth.Type.OPERATION.getValue()),
                auth(422, 227, BackendAuth.Type.OPERATION.getValue()),
                auth(301, 123, BackendAuth.Type.OPERATION.getValue()),
                auth(384, 195, BackendAuth.Type.MENU.getValue()),
                auth(DASHI_AUTH_ID, 198, BackendAuth.Type.OPERATION.getValue())));

        // 操作树(线上真实结构): 198 → 199/200/201
        when(backendOperationMapper.selectAll()).thenReturn(List.of(
                op(198, 0, "dashi_copyright"),
                op(199, 198, "dashi_copyright:query"),
                op(200, 198, "dashi_copyright:update"),
                op(201, 198, "dashi_copyright:add"),
                op(227, 0, "ai-tdc:chat"),
                op(123, 0, "dmh_apple_music_tools")));

        // BackendOperationService 内部调用 backendAuthService.queryRelByUserId → 走新逻辑
        BackendOperationService operationService = new BackendOperationService(
                backendAuthService, backendAuthMapper, backendOperationMapper);
        Set<String> authorities = operationService.queryAuthorityNamesByUserId(110);

        // 父码 198 展开为三个叶子; DynamicToolService.hasPermission 以叶子名做交集判定
        assertThat(authorities).contains(
                "dashi_copyright:query", "dashi_copyright:update", "dashi_copyright:add");
    }
}
