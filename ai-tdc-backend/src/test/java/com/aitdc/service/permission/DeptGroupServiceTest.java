package com.aitdc.service.permission;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.mapper.BackendGroupMapper;
import com.aitdc.mapper.BackendUserGroupMapper;
import com.aitdc.model.BackendGroup;
import com.aitdc.model.BackendUserGroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * DeptGroupService 可见部门链（纯向下口径）测试。
 *
 * <p>覆盖: 领导部门可见全部子孙、下属看不到上级、兄弟部门隔离、
 * 多节点并集去重、脏数据成环防御、非法入参与查询失败退化。</p>
 *
 * @author ai-tdc
 * @date 2026-10-15
 */
class DeptGroupServiceTest {

    private BackendGroupMapper backendGroupMapper;
    private BackendUserGroupMapper backendUserGroupMapper;
    private DeptGroupService deptGroupService;

    @BeforeEach
    void setUp() {
        backendGroupMapper = Mockito.mock(BackendGroupMapper.class);
        backendUserGroupMapper = Mockito.mock(BackendUserGroupMapper.class);
        deptGroupService = new DeptGroupService(backendGroupMapper, backendUserGroupMapper);
    }

    /** 构造部门节点 */
    private BackendGroup group(int id, Integer parentId) {
        BackendGroup g = new BackendGroup();
        g.setId(id);
        g.setParentId(parentId);
        g.setName("dept-" + id);
        return g;
    }

    /** 用户挂在某部门 */
    private BackendUserGroup link(int userId, int groupId) {
        BackendUserGroup l = new BackendUserGroup();
        l.setUserId(userId);
        l.setGroupId(groupId);
        return l;
    }

    /**
     * 测试树结构:
     * 1(总部) ─ 2(制作部) ─ 4(录音组) ─ 6(后期小组)
     *          └ 3(版权部) └ 5(商务组)
     */
    private void mockGroupTree() {
        when(backendGroupMapper.selectAll()).thenReturn(List.of(
                group(1, 0),
                group(2, 1), group(3, 1),
                group(4, 2), group(5, 3), group(6, 4)));
    }

    @Test
    @DisplayName("领导部门用户可见所属节点 + 全部子孙节点（多层）")
    void leaderSeesAllDescendants() {
        mockGroupTree();
        when(backendUserGroupMapper.selectByUserId(10)).thenReturn(List.of(link(10, 2)));

        List<Integer> visible = deptGroupService.getVisibleDeptIds(10);

        assertThat(visible).containsExactlyInAnyOrder(2, 4, 6);
    }

    @Test
    @DisplayName("下属部门用户看不到上级与兄弟部门的节点")
    void subordinateCannotSeeAncestorsOrSiblings() {
        mockGroupTree();
        when(backendUserGroupMapper.selectByUserId(20)).thenReturn(List.of(link(20, 4)));

        List<Integer> visible = deptGroupService.getVisibleDeptIds(20);

        assertThat(visible).containsExactlyInAnyOrder(4, 6);
        assertThat(visible).doesNotContain(1, 2, 3, 5);
    }

    @Test
    @DisplayName("用户挂多节点时取并集且去重")
    void multiGroupUnionDeduplicated() {
        mockGroupTree();
        when(backendUserGroupMapper.selectByUserId(30)).thenReturn(List.of(link(30, 3), link(30, 5)));

        List<Integer> visible = deptGroupService.getVisibleDeptIds(30);

        assertThat(visible).containsExactlyInAnyOrder(3, 5);
    }

    @Test
    @DisplayName("脏数据成环时 visited 防御，不抛栈溢出")
    void cycleDefended() {
        // 7 -> 8 -> 7 成环
        when(backendGroupMapper.selectAll()).thenReturn(List.of(group(7, 8), group(8, 7)));
        when(backendUserGroupMapper.selectByUserId(40)).thenReturn(List.of(link(40, 7)));

        List<Integer> visible = deptGroupService.getVisibleDeptIds(40);

        assertThat(visible).containsExactlyInAnyOrder(7, 8);
    }

    @Test
    @DisplayName("非法 userId / 无挂载 / 查询异常时返回空集合")
    void degradedScenariosReturnEmpty() {
        assertThat(deptGroupService.getVisibleDeptIds(null)).isEmpty();
        assertThat(deptGroupService.getVisibleDeptIds(0)).isEmpty();
        when(backendUserGroupMapper.selectByUserId(50)).thenReturn(List.of());
        assertThat(deptGroupService.getVisibleDeptIds(50)).isEmpty();
        when(backendUserGroupMapper.selectByUserId(60)).thenThrow(new RuntimeException("db down"));
        assertThat(deptGroupService.getVisibleDeptIds(60)).isEmpty();
    }
}
