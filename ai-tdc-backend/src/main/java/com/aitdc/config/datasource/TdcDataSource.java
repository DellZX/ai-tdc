package com.aitdc.config.datasource;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记使用 TDC 主数据源（center_data 库）的 Mapper。
 *
 * <p>用于多数据源路由：被此注解标记的 Mapper 接口将使用 {@code tdcSqlSessionFactory}，
 * 连接的是 TDC 现有的 center_data 数据库（backend_* 等 RBAC 表）。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface TdcDataSource {
}
