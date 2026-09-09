package com.aitdc.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import com.github.tobato.fastdfs.domain.conn.TrackerConnectionManager;

/**
 * FastDFS 客户端手动装配。
 *
 * <p>背景：tobato fastdfs-client 1.27.2 的自动配置
 * （{@code com.github.tobato.fastdfs.FdfsClientConfig}）通过
 * {@code spring.factories} 注册，该机制在 Spring Boot 3.0+ 已移除，
 * Boot 4.0 下不会自动生效，因此这里手动扫描其包内 @Component 完成装配。</p>
 *
 * <p>装配后连接配置由 {@code fdfs.tracker-list} 绑定到
 * TrackerConnectionManager（@ConfigurationProperties("fdfs")），与 center-data 配置方式一致。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Configuration
@ComponentScan(basePackageClasses = com.github.tobato.fastdfs.FdfsClientConfig.class)
public class FastdfsClientConfig {

    /**
     * 补偿 tobato 在 Boot 4 下的初始化缺口。
     *
     * <p>TrackerConnectionManager 依赖 javax 的 @PostConstruct 触发 initTracker()
     * 创建 TrackerLocator，而 Boot 4（Spring Framework 7）已彻底移除 javax.annotation
     * 支持，该方法不会执行，导致 trackerLocator 为 null、上传/删除直接 NPE。
     * 这里在 Bean 初始化后手动补调（tobato 全包仅此一处 javax @PostConstruct）。</p>
     */
    @Bean
    static BeanPostProcessor trackerConnectionManagerInitializer() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof TrackerConnectionManager manager && manager.getTrackerList() != null) {
                    manager.initTracker();
                }
                return bean;
            }
        };
    }
}
