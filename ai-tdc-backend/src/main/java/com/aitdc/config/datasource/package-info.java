/**
 * 多数据源配置包。
 *
 * <p>采用注解标记路由方式，通过 {@link com.aitdc.config.datasource.TdcDataSource}
 * 和 {@link com.aitdc.config.datasource.AiTdcDataSource} 注解区分 Mapper 所属数据源：
 *
 * <ul>
 *   <li><b>TDC 主库</b>（center_data @ 10.16.10.82:3306）— RBAC 权限表（backend_*），
 *       由 {@link com.aitdc.config.datasource.TdcDataSourceConfig} 配置，为 @Primary 数据源。</li>
 *   <li><b>AI-TDC 新业务库</b>（ai_tdc @ 42.192.210.146:3306）— 音乐历史、对话记录、
 *       MCP 工具日志等新表，由 {@link com.aitdc.config.datasource.AiTdcDataSourceConfig} 配置。</li>
 * </ul>
 *
 * <p>Redis（42.192.210.146:6379）用于 RAG 向量存储、对话记忆缓存。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
package com.aitdc.config.datasource;
