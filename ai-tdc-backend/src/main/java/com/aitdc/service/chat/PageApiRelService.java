package com.aitdc.service.chat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aitdc.mapper.PageApiRelMapper;
import com.aitdc.model.PageApiRel;

/**
 * 页面关联接口映射服务：前端路由 → 注册中心接口集合。
 *
 * <p>会话准备阶段按当前路由解析出接口 path 集合（精确 + 最长前缀匹配，
 * 覆盖带路径参数的详情页路由），交给动态工具层按用户权限过滤后直挂。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
@Service
public class PageApiRelService {

    private final PageApiRelMapper pageApiRelMapper;

    public PageApiRelService(PageApiRelMapper pageApiRelMapper) {
        this.pageApiRelMapper = pageApiRelMapper;
    }

    /** 查询全部活跃映射（管理页展示） */
    public List<PageApiRel> listAll() {
        return pageApiRelMapper.selectAll();
    }

    /**
     * 全量覆盖某页面的映射：先软删该路由全部旧行，再逐条插入新行。
     *
     * <p>软删后同键可重新插入（部分唯一索引仅约束活跃行），事务保证覆盖过程不出现中间空窗。</p>
     */
    @Transactional
    public void replaceRoute(String pageRoute, List<PageApiRel> records) {
        pageApiRelMapper.softDeleteByRoute(pageRoute);
        for (PageApiRel record : records) {
            record.setPageRoute(pageRoute);
            pageApiRelMapper.insert(record);
        }
    }

    /** 逻辑删除某页面全部映射（管理页删页面） */
    public void deleteRoute(String pageRoute) {
        pageApiRelMapper.softDeleteByRoute(pageRoute);
    }

    /**
     * 按当前路由解析关联接口 path 集合。
     *
     * <p>匹配策略与页面上下文一致：先精确匹配；未命中按最长前缀匹配，
     * 让详情页路由（如 /show/showstart-bi/activity/:id）落到主页面映射。</p>
     *
     * @return 接口 path 集合；未配置映射时返回空集合
     */
    public Set<String> resolveApiPaths(String pageRoute) {
        Set<String> paths = new HashSet<>();
        if (pageRoute == null || pageRoute.isBlank()) {
            return paths;
        }

        String route = stripTrailingSlash(pageRoute.trim());
        List<PageApiRel> exact = pageApiRelMapper.selectByRoute(route);
        if (!exact.isEmpty()) {
            exact.forEach(rel -> paths.add(rel.getApiPath()));
            return paths;
        }

        // 前缀匹配：在全部映射里找与当前路由同前缀的最长配置路由（配置路由是当前路由的前缀）
        String bestRoute = null;
        for (PageApiRel rel : pageApiRelMapper.selectAll()) {
            String candidate = stripTrailingSlash(rel.getPageRoute());
            if (route.startsWith(candidate)
                    && (bestRoute == null || candidate.length() > bestRoute.length())) {
                bestRoute = candidate;
            }
        }
        if (bestRoute != null) {
            pageApiRelMapper.selectByRoute(bestRoute).forEach(rel -> paths.add(rel.getApiPath()));
        }
        return paths;
    }

    /** 去掉末尾斜杠，统一比较口径 */
    private static String stripTrailingSlash(String route) {
        if (route.length() > 1 && route.endsWith("/")) {
            return route.substring(0, route.length() - 1);
        }
        return route;
    }
}
