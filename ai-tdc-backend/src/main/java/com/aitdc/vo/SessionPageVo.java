package com.aitdc.vo;

import java.util.List;

/**
 * 会话分页 VO（历史会话列表分页查询结果）。
 *
 * <p>响应字段全部使用 snake_case，由 Jackson 全局 snake_case 序列化配置处理。
 *
 * @author ai-tdc
 * @date 2026-09-10
 */
public class SessionPageVo {

    /** 当前页会话列表（每个会话取第一条 user 消息作为标题） */
    private List<ChatHistoryVo> list;

    /** 会话总数（分页 count 同口径） */
    private Long total;

    /** 当前页码（从 1 开始） */
    private Integer pageNum;

    /** 每页条数 */
    private Integer pageSize;

    public SessionPageVo() {
    }

    public SessionPageVo(List<ChatHistoryVo> list, Long total, Integer pageNum, Integer pageSize) {
        this.list = list;
        this.total = total;
        this.pageNum = pageNum;
        this.pageSize = pageSize;
    }

    public List<ChatHistoryVo> getList() {
        return list;
    }

    public void setList(List<ChatHistoryVo> list) {
        this.list = list;
    }

    public Long getTotal() {
        return total;
    }

    public void setTotal(Long total) {
        this.total = total;
    }

    public Integer getPageNum() {
        return pageNum;
    }

    public void setPageNum(Integer pageNum) {
        this.pageNum = pageNum;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }
}
