package com.aitdc.config.datasource;

import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import com.zaxxer.hikari.HikariDataSource;

/**
 * AI-TDC 新业务数据源配置。
 *
 * <p>连接 42.192.210.146 上的 ai_tdc 数据库，用于 ai_td_music_history、
 * ai_td_mcp_tool_log、ai_td_chat_history 等新建表。
 * 被 {@code @AiTdcDataSource} 标记的 Mapper 使用此数据源。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Configuration
@MapperScan(
    basePackages = "com.aitdc.mapper",
    annotationClass = AiTdcDataSource.class,
    sqlSessionFactoryRef = "aiTdcSqlSessionFactory"
)
public class AiTdcDataSourceConfig {

    /**
     * AI-TDC 新业务数据源（HikariCP 连接池）。
     */
    @Bean
    @ConfigurationProperties(prefix = "spring.datasource.ai-tdc")
    public DataSource aiTdcDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    /**
     * AI-TDC SqlSessionFactory，扫描非 Backend 的 Mapper XML。
     */
    @Bean
    public SqlSessionFactory aiTdcSqlSessionFactory(@Qualifier("aiTdcDataSource") DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        List<Resource> locations = new ArrayList<>();
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Agent*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Music*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Mcp*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Chat*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Skill*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Kb*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Rag*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Workspace*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Sandbox*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Scheduled*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/UserProfile*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Reflection*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Page*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Fab*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Dashboard*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Suggestion*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Requirement*.xml")));
        locations.addAll(List.of(resolver.getResources("classpath:mapper/Bridge*.xml")));
        factory.setMapperLocations(locations.toArray(new Resource[0]));
        factory.setTypeAliasesPackage("com.aitdc.model");
        return factory.getObject();
    }

    /**
     * AI-TDC 事务管理器。
     */
    @Bean
    public DataSourceTransactionManager aiTdcTransactionManager(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean("aiTdcJdbcTemplate")
    public JdbcTemplate aiTdcJdbcTemplate(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }
}
