package com.aitdc.config.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.mcp.tool.DmhTrackDataTools;
import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.mcp.tool.TdcTools;

@Configuration
public class McpToolConfig {

    @Bean
    public List<ToolCallback> tdcToolCallbacks(TdcTools tdcTools,
                                                DmhTrackDataTools dmhTrackDataTools,
                                                MusicTools musicTools,
                                                SkillTools skillTools) {
        List<ToolCallback> callbacks = new ArrayList<>();
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(tdcTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(dmhTrackDataTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(musicTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(skillTools)));
        return callbacks;
    }
}
