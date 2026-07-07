package com.aitdc.config.datasource;

import javax.sql.DataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import com.zaxxer.hikari.HikariDataSource;

/**
 * TDC 主数据源配置。
 *
 * <p>连接 TDC 现有的 center_data 数据库，用于 backend_* 等 RBAC 权限表。
 * 此数据源为 {@code @Primary}，被 {@code @TdcDataSource} 标记的 Mapper 使用。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Configuration
@MapperScan(
    basePackages = "com.aitdc.mapper",
    annotationClass = TdcDataSource.class,
    sqlSessionFactoryRef = "tdcSqlSessionFactory"
)
public class TdcDataSourceConfig {

    /**
     * TDC 主数据源（HikariCP 连接池）。
     */
    @Bean
    @Primary
    @ConfigurationProperties(prefix = "spring.datasource.tdc")
    public DataSource tdcDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    /**
     * TDC SqlSessionFactory，扫描 Backend*Mapper.xml。
     */
    @Bean
    @Primary
    public SqlSessionFactory tdcSqlSessionFactory(@Qualifier("tdcDataSource") DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(
            new PathMatchingResourcePatternResolver()
                .getResources("classpath:mapper/Backend*.xml")
        );
        factory.setTypeAliasesPackage("com.aitdc.model");
        return factory.getObject();
    }

    /**
     * TDC 事务管理器。
     */
    @Bean
    @Primary
    public DataSourceTransactionManager tdcTransactionManager(@Qualifier("tdcDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }
}
