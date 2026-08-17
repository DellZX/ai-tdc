package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import com.aitdc.mcp.tool.ChartTools;
import com.aitdc.mcp.tool.CopyrightKpiTools;
import com.aitdc.mcp.tool.DashiTrackTools;
import com.aitdc.mcp.tool.DmhTrackDataTools;
import com.aitdc.mcp.tool.DouyinMonitorTools;
import com.aitdc.mcp.tool.MiscTools;
import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.NeteaseCrawlerTools;
import com.aitdc.mcp.tool.ShowstartTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.mcp.tool.TdcTools;
import com.aitdc.mcp.tool.TmeRadarTools;
import com.aitdc.mcp.tool.TrackMktKpiTools;
import com.aitdc.mcp.tool.TrendHotspotTools;
import com.aitdc.service.mcp.DynamicToolService;

/**
 * 聊天运行时工具注册表。
 *
 * <p>先统一收敛静态工具与按权限生成的动态工具，后续再继续扩展成多 preset 的工具装配中心。</p>
 */
@Service
public class ChatToolRegistry {

    private final TdcTools tdcTools;
    private final DmhTrackDataTools dmhTrackDataTools;
    private final MusicTools musicTools;
    private final SkillTools skillTools;
    private final TmeRadarTools tmeRadarTools;
    private final DouyinMonitorTools douyinMonitorTools;
    private final CopyrightKpiTools copyrightKpiTools;
    private final NeteaseCrawlerTools neteaseCrawlerTools;
    private final DashiTrackTools dashiTrackTools;
    private final ChartTools chartTools;
    private final TrendHotspotTools trendHotspotTools;
    private final TrackMktKpiTools trackMktKpiTools;
    private final ShowstartTools showstartTools;
    private final MiscTools miscTools;
    private final DynamicToolService dynamicToolService;

    public ChatToolRegistry(TdcTools tdcTools,
                            DmhTrackDataTools dmhTrackDataTools,
                            MusicTools musicTools,
                            SkillTools skillTools,
                            TmeRadarTools tmeRadarTools,
                            DouyinMonitorTools douyinMonitorTools,
                            CopyrightKpiTools copyrightKpiTools,
                            NeteaseCrawlerTools neteaseCrawlerTools,
                            DashiTrackTools dashiTrackTools,
                            ChartTools chartTools,
                            TrendHotspotTools trendHotspotTools,
                            TrackMktKpiTools trackMktKpiTools,
                            ShowstartTools showstartTools,
                            MiscTools miscTools,
                            DynamicToolService dynamicToolService) {
        this.tdcTools = tdcTools;
        this.dmhTrackDataTools = dmhTrackDataTools;
        this.musicTools = musicTools;
        this.skillTools = skillTools;
        this.tmeRadarTools = tmeRadarTools;
        this.douyinMonitorTools = douyinMonitorTools;
        this.copyrightKpiTools = copyrightKpiTools;
        this.neteaseCrawlerTools = neteaseCrawlerTools;
        this.dashiTrackTools = dashiTrackTools;
        this.chartTools = chartTools;
        this.trendHotspotTools = trendHotspotTools;
        this.trackMktKpiTools = trackMktKpiTools;
        this.showstartTools = showstartTools;
        this.miscTools = miscTools;
        this.dynamicToolService = dynamicToolService;
    }

    public List<ToolCallback> resolveTools(Authentication authentication, ChatRuntimePreset preset) {
        LinkedHashMap<String, ToolCallback> toolMap = new LinkedHashMap<>();
        if (preset.enableStaticTools()) {
            addCallbacks(toolMap, tdcTools);
            addCallbacks(toolMap, dmhTrackDataTools);
            addCallbacks(toolMap, musicTools);
            addCallbacks(toolMap, skillTools);
            addCallbacks(toolMap, tmeRadarTools);
            addCallbacks(toolMap, douyinMonitorTools);
            addCallbacks(toolMap, copyrightKpiTools);
            addCallbacks(toolMap, neteaseCrawlerTools);
            addCallbacks(toolMap, dashiTrackTools);
            addCallbacks(toolMap, chartTools);
            addCallbacks(toolMap, trendHotspotTools);
            addCallbacks(toolMap, trackMktKpiTools);
            addCallbacks(toolMap, showstartTools);
            addCallbacks(toolMap, miscTools);
        }

        if (preset.enableDynamicTools() && authentication != null) {
            for (ToolCallback callback : dynamicToolService.getToolCallbacksForUser(authentication)) {
                toolMap.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }

        return new ArrayList<>(toolMap.values());
    }

    private void addCallbacks(LinkedHashMap<String, ToolCallback> toolMap, Object toolBean) {
        for (ToolCallback callback : Arrays.asList(ToolCallbacks.from(toolBean))) {
            toolMap.putIfAbsent(callback.getToolDefinition().name(), callback);
        }
    }
}
