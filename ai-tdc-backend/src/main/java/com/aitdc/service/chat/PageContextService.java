package com.aitdc.service.chat;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.PageContextMapper;
import com.aitdc.model.PageContext;

/**
 * 页面上下文服务：悬浮球按当前路由查字典，产出注入 system prompt 的页面说明段。
 *
 * <p>匹配策略：先按路由精确匹配；未命中再按最长前缀匹配（覆盖带路径参数的
 * 详情页路由，如 /artist/plat_detail/:artistId 用 /artist/plat_detail/new 配置）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
@Service
public class PageContextService {

    /** 注入 system prompt 的页面说明段上限（控制 token） */
    private static final int MAX_SEGMENT_CHARS = 500;

    private final PageContextMapper pageContextMapper;

    public PageContextService(PageContextMapper pageContextMapper) {
        this.pageContextMapper = pageContextMapper;
    }

    /** 查询全部未删除页面（管理页展示） */
    public List<PageContext> listAll() {
        return pageContextMapper.selectAll();
    }

    /** 新增页面上下文（路由唯一，重复返回 false） */
    public boolean create(PageContext record) {
        if (pageContextMapper.selectByRoute(record.getPageRoute()) != null) {
            return false;
        }
        return pageContextMapper.insert(record) > 0;
    }

    /** 更新页面上下文 */
    public boolean update(PageContext record) {
        if (record.getId() == null || pageContextMapper.selectById(record.getId()) == null) {
            return false;
        }
        return pageContextMapper.update(record) > 0;
    }

    /** 逻辑删除页面上下文 */
    public boolean delete(Long id) {
        return pageContextMapper.deleteById(id) > 0;
    }

    /**
     * 按当前路由构建注入 system prompt 的页面上下文段。
     *
     * <p>匹配不到任何页面（含前缀）时返回 null，不注入。</p>
     *
     * @param pageRoute 前端当前路由（悬浮球携带），可空
     * @return 页面上下文段文本；未匹配到时返回 null
     */
    public String buildPromptSegment(String pageRoute) {
        if (pageRoute == null || pageRoute.isBlank()) {
            return null;
        }
        PageContext page = resolveRoute(pageRoute.trim());
        if (page == null) {
            return null;
        }

        StringBuilder segment = new StringBuilder();
        segment.append("页面：").append(page.getPageName()).append("。").append(page.getPageDesc());
        if (page.getDataHint() != null && !page.getDataHint().isBlank()) {
            segment.append(" 数据口径提示：").append(page.getDataHint()).append("。");
        }
        if (segment.length() > MAX_SEGMENT_CHARS) {
            segment.setLength(MAX_SEGMENT_CHARS);
        }
        return segment.toString();
    }

    /** 路由解析：先精确匹配，未命中按最长前缀匹配（覆盖详情页路由参数） */
    private PageContext resolveRoute(String route) {
        PageContext exact = pageContextMapper.selectByRoute(stripTrailingSlash(route));
        if (exact != null) {
            return exact;
        }

        String normalized = stripTrailingSlash(route);
        PageContext best = null;
        for (PageContext item : pageContextMapper.selectAll()) {
            String candidate = stripTrailingSlash(item.getPageRoute());
            if (normalized.startsWith(candidate)
                    && (best == null || candidate.length() > stripTrailingSlash(best.getPageRoute()).length())) {
                best = item;
            }
        }
        return best;
    }

    /** 去掉末尾斜杠，统一比较口径 */
    private static String stripTrailingSlash(String route) {
        if (route.length() > 1 && route.endsWith("/")) {
            return route.substring(0, route.length() - 1);
        }
        return route;
    }
}
