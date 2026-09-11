package com.aitdc.vo;

/**
 * 会话页码定位 VO（GET /ai-tdc/chat/sessions/locate 响应）。
 *
 * <p>响应字段由 Jackson 全局 snake_case 序列化配置处理（pageNum → page_num）。
 *
 * @author ai-tdc
 * @date 2026-09-11
 */
public class SessionLocateVo {

    /** 会话所在页码（从 1 开始；会话不存在时为 1） */
    private Integer pageNum;

    public SessionLocateVo() {
    }

    public SessionLocateVo(Integer pageNum) {
        this.pageNum = pageNum;
    }

    public Integer getPageNum() {
        return pageNum;
    }

    public void setPageNum(Integer pageNum) {
        this.pageNum = pageNum;
    }
}
