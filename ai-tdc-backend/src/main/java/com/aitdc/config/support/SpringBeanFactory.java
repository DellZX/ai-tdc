package com.aitdc.config.support;

import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;

import picocli.CommandLine;
import picocli.CommandLine.IFactory;

/**
 * 委托 Spring 容器创建命令实例的 picocli 工厂。
 *
 * <p>项目未引入 picocli-spring-boot-starter,通过自定义 {@link IFactory}
 * 将命令实例的创建委托给 Spring 容器,使子命令能够注入 Spring Bean。
 * 容器中不存在的类(如 picocli 内置帮助组件)回退到反射无参构造。</p>
 */
public final class SpringBeanFactory implements IFactory {

    private final ApplicationContext context;

    public SpringBeanFactory(ApplicationContext context) {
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
