package com.aitdc.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisSentinelConfiguration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis 配置类。
 *
 * <p>配置两个 Redis 连接：</p>
 * <ul>
 *   <li>{@code stringRedisTemplate}（@Primary）：ai-tdc 自身使用的 Redis（对话记忆、缓存等），
 *       连接 42.192.210.146:6379</li>
 *   <li>{@code tdcStringRedisTemplate}：center-data 共享 Redis（Sentinel 模式），
 *       用于读取 center-data 写入的 token，连接 Sentinel 集群 database 7</li>
 * </ul>
 *
 * <p>由于项目使用 spring-data-redis 直接依赖而非 spring-boot-starter-data-redis，
 * Spring Boot 的 Redis 自动配置不会激活，本类手动创建 LettuceConnectionFactory 和 StringRedisTemplate bean。</p>
 *
 * @author ai-tdc
 * @date 2026-07-07
 */
@Configuration
public class RedisConfig {

    @Value("${spring.data.redis.host:localhost}")
    private String host;

    @Value("${spring.data.redis.port:6379}")
    private int port;

    @Value("${spring.data.redis.password:}")
    private String password;

    @Value("${spring.data.redis.database:0}")
    private int database;

    @Value("${tdc.redis.database:7}")
    private int tdcDatabase;

    @Value("${tdc.redis.sentinel-master:}")
    private String tdcSentinelMaster;

    @Value("${tdc.redis.sentinel-nodes:}")
    private List<String> tdcSentinelNodes;

    /**
     * ai-tdc 自身 Redis 连接工厂（standalone 模式）。
     *
     * @return Lettuce connection factory for ai-tdc's own Redis
     */
    @Bean
    @Primary
    public LettuceConnectionFactory redisConnectionFactory() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        config.setDatabase(database);
        if (password != null && !password.isEmpty()) {
            config.setPassword(password);
        }
        LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder().build();
        return new LettuceConnectionFactory(config, clientConfig);
    }

    /**
     * ai-tdc 自身 StringRedisTemplate（@Primary）。
     *
     * @return StringRedisTemplate for ai-tdc's own Redis
     */
    @Bean
    @Primary
    public StringRedisTemplate stringRedisTemplate() {
        return new StringRedisTemplate(redisConnectionFactory());
    }

    /**
     * center-data 共享 Redis 连接工厂（Sentinel 模式）。
     *
     * <p>连接 center-data 的 Redis Sentinel 集群，读取 database 7。
     * 用于读取 center-data 写入的 token（key: {@code center_data:token:<token>}）。</p>
     *
     * @return Lettuce connection factory for center-data's shared Redis
     */
    @Bean("tdcRedisConnectionFactory")
    public LettuceConnectionFactory tdcRedisConnectionFactory() {
        boolean hasSentinelNodes = tdcSentinelNodes != null && tdcSentinelNodes.stream()
                .anyMatch(n -> n != null && !n.isBlank());
        if (hasSentinelNodes && tdcSentinelMaster != null && !tdcSentinelMaster.isBlank()) {
            RedisSentinelConfiguration sentinelConfig = new RedisSentinelConfiguration();
            sentinelConfig.master(tdcSentinelMaster);
            for (String node : tdcSentinelNodes) {
                if (node == null || node.isBlank()) {
                    continue;
                }
                String[] parts = node.split(":", 2);
                String nodeHost = parts[0].trim();
                int nodePort = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 26379;
                sentinelConfig.sentinel(nodeHost, nodePort);
            }
            sentinelConfig.setDatabase(tdcDatabase);
            LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder().build();
            return new LettuceConnectionFactory(sentinelConfig, clientConfig);
        }
        RedisStandaloneConfiguration standaloneConfig = new RedisStandaloneConfiguration(host, port);
        standaloneConfig.setDatabase(tdcDatabase);
        if (password != null && !password.isEmpty()) {
            standaloneConfig.setPassword(password);
        }
        LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder().build();
        return new LettuceConnectionFactory(standaloneConfig, clientConfig);
    }

    /**
     * center-data 共享 StringRedisTemplate。
     *
     * <p>BearerTokenAuthenticationFilter 使用此 template 读取 center-data 写入的 token。</p>
     *
     * @return StringRedisTemplate for center-data's shared Redis
     */
    @Bean("tdcStringRedisTemplate")
    public StringRedisTemplate tdcStringRedisTemplate() {
        return new StringRedisTemplate(tdcRedisConnectionFactory());
    }

    private String tdncRedisMaster() {
        return tdcSentinelMaster != null ? tdcSentinelMaster : "redis-pro-centerservice-all";
    }
}
