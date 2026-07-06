package com.aitdc.config;

import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.cli.command.AiTdcCommand;

import picocli.CommandLine;
import picocli.CommandLine.IFactory;

/**
 * picocli CommandLine 配置。
 *
 * <p>项目未引入 picocli-spring-boot-starter，故通过自定义 {@link IFactory}
 * 将命令实例的创建委托给 Spring 容器，使子命令（{@link AiTdcCommand} 声明的
 * {@code subcommands}）能够注入 Spring Bean（ChatClient、TdcTools）。
 * 容器中不存在的类（如 picocli 内置帮助组件）回退到反射无参构造。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class CliConfig {

    @Bean
    public CommandLine commandLine(AiTdcCommand mainCommand, ApplicationContext applicationContext) {
        return new CommandLine(mainCommand, new SpringBeanFactory(applicationContext));
    }

    /**
     * 委托 Spring 容器创建命令实例的 picocli 工厂。
     */
    private static final class SpringBeanFactory implements IFactory {

        private final ApplicationContext context;

        private SpringBeanFactory(ApplicationContext context) {
            this.context = context;
        }

        @Override
        public <K> K create(Class<K> cls) throws Exception {
            try {
                return context.getBean(cls);
            } catch (BeansException e) {
                try {
                    return cls.getDeclaredConstructor().newInstance();
                } catch (Exception ex) {
                    throw new CommandLine.InitializationException(
                        "Could not create " + cls.getName() + ": " + ex.getMessage(), ex);
                }
            }
        }
    }
}
