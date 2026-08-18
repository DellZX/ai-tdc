package com.aitdc.handler;

import org.apache.ibatis.type.MappedTypes;

import com.aitdc.model.ChatHistoryContent;

/**
 * 专门处理 {@link ChatHistoryContent} 的 TypeHandler。
 *
 * <p>对应 PostgreSQL JSONB 字段,与 {@link JsonbTypeHandler} 配合使用,
 * 在 Mapper XML 中通过 {@code typeHandler} 显式指定或由 MyBatis 自动绑定。</p>
 */
@MappedTypes(ChatHistoryContent.class)
public class ChatHistoryContentHandler extends JsonbTypeHandler<ChatHistoryContent> {
    public ChatHistoryContentHandler() {
        super(ChatHistoryContent.class);
    }
}
