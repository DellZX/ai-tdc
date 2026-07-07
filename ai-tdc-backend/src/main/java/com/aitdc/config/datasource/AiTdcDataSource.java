package com.aitdc.config.datasource;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记使用 AI-TDC 新业务数据源（ai_tdc 库）的 Mapper。
 *
 * <p>用于多数据源路由：被此注解标记的 Mapper 接口将使用 {@code aiTdcSqlSessionFactory}，
 * 连接的是 42.192.210.146 上的 ai_tdc 数据库（music_history、mcp_tool_log、chat_history 等新表）。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AiTdcDataSource {
}
