package com.aitdc.config;

import java.util.List;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.BaseConfig;
import org.redisson.config.Config;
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
 * <p>统一使用 center-data 共享的 Redis Sentinel 集群（database 7）：</p>
 * <ul>
 *   <li>{@code stringRedisTemplate}（@Primary）：ai-tdc 业务数据（对话记忆、缓存等）</li>
 *   <li>{@code tdcStringRedisTemplate}：读取 center-data 写入的 token</li>
 *   <li>{@code redissonClient}：工具调用并发限流的分布式信号量</li>
 * </ul>
 *
 * <p>两者连接同一 Sentinel 集群同一 database，通过 key 前缀隔离
 * （业务 {@code ai_tdc:*}，token {@code center_data:token:*}）。
 * 本地开发无 Sentinel 配置时，回退 standalone（spring.data.redis.host，默认 localhost:6379）。</p>
 *
 * <p>由于项目使用 spring-data-redis 直接依赖而非 spring-boot-starter-data-redis，
 * Spring Boot 的 Redis 自动配置不会激活，本类手动创建 LettuceConnectionFactory 和 StringRedisTemplate bean。</p>
 *
 * @author ai-tdc
 * @date 2026-07-07
 */
@Configuration
public class RedisConfig {

    /** Redisson 连接/命令超时（毫秒）：取值偏短，Redis 异常时快速失败，由工具并发限流器 fail-open 放行 */
    private static final int REDIS_TIMEOUT_MS = 2_000;

    @Value("${spring.data.redis.host:localhost}")
    private String host;

    @Value("${spring.data.redis.port:6379}")
    private int port;

    @Value("${spring.data.redis.password:}")
    private String password;

    @Value("${tdc.redis.database:7}")
    private int tdcDatabase;

    @Value("${tdc.redis.sentinel-master:}")
    private String tdcSentinelMaster;

    @Value("${tdc.redis.sentinel-nodes:}")
    private List<String> tdcSentinelNodes;

    /**
     * ai-tdc 业务 StringRedisTemplate（@Primary），与 center-data token 共用同一 Sentinel 集群。
     *
     * @return StringRedisTemplate for ai-tdc business data
     */
    @Bean
    @Primary
    public StringRedisTemplate stringRedisTemplate() {
        return new StringRedisTemplate(tdcRedisConnectionFactory());
    }

    /**
     * 共享 Redis 连接工厂：Sentinel 优先，本地开发回退 standalone。
     *
     * <p>连接 center-data 的 Redis Sentinel 集群，database 7。
     * ai-tdc 业务数据与 center-data token（key: {@code center_data:token:<token>}）共用，
     * 通过 key 前缀隔离。</p>
     *
     * @return Lettuce connection factory for center-data's shared Redis
     */
    @Bean("tdcRedisConnectionFactory")
    public LettuceConnectionFactory tdcRedisConnectionFactory() {
        if (useSentinelConfiguration()) {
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

    /**
     * Redisson 客户端：承载工具调用并发限流的分布式可过期信号量（跨实例共享额度）。
     *
     * <p>与 Lettuce 连接工厂共用同一套 Redis 参数（Sentinel 优先、本地回退 standalone、database 7）。
     * 只构建客户端，不引入 redisson-spring-boot-starter（项目无 spring-boot-starter-data-redis，
     * starter 自动配置会启动失败）。</p>
     *
     * <p>超时取小值：Redis 异常时尽快失败，由限流器 fail-open 放行，避免工具调用被 Redis 拖住。</p>
     *
     * @return Redisson client for cross-instance tool concurrency limiting
     */
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        String redisPassword = password != null && !password.isEmpty() ? password : null;
        Config config = new Config();
        // 限流只用到数字/字符串许可 ID，固定 StringCodec，避免引入额外序列化行为
        config.setCodec(StringCodec.INSTANCE);

        BaseConfig<?> serverConfig;
        if (useSentinelConfiguration()) {
            List<String> sentinelAddresses = tdcSentinelNodes.stream()
                    .filter(node -> node != null && !node.isBlank())
                    .map(node -> node.trim().startsWith("redis://") || node.trim().startsWith("rediss://")
                            ? node.trim() : "redis://" + node.trim())
                    .toList();
            serverConfig = config.useSentinelServers()
                    .setMasterName(tdcSentinelMaster)
                    .addSentinelAddress(sentinelAddresses.toArray(new String[0]))
                    .setDatabase(tdcDatabase)
                    .setPassword(redisPassword);
        } else {
            serverConfig = config.useSingleServer()
                    .setAddress("redis://" + host + ":" + port)
                    .setDatabase(tdcDatabase)
                    .setPassword(redisPassword);
        }

        // 超时取小值：Redis 异常时尽快失败，由限流器 fail-open 放行，避免工具调用被 Redis 拖住
        serverConfig.setConnectTimeout(REDIS_TIMEOUT_MS);
        serverConfig.setTimeout(REDIS_TIMEOUT_MS);
        serverConfig.setRetryAttempts(1);
        serverConfig.setRetryInterval(500);
        return Redisson.create(config);
    }

    /**
     * 是否使用 Sentinel 配置：配置了有效的 master 名与至少一个节点时走 Sentinel，否则回退 standalone。
     */
    private boolean useSentinelConfiguration() {
        boolean hasSentinelNodes = tdcSentinelNodes != null && tdcSentinelNodes.stream()
                .anyMatch(node -> node != null && !node.isBlank());
        return hasSentinelNodes && tdcSentinelMaster != null && !tdcSentinelMaster.isBlank();
    }
}
