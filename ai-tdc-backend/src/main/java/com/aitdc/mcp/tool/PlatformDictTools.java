package com.aitdc.mcp.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 平台/渠道 ID 字典工具（静态挂载）。
 *
 * <p>背景（2026-10-12 会话 0a64a13d 事故）：系统存在两套平台枚举体系，
 * 此前系统提示词把 DMH 渠道值（149=抖音）当通用 plat_id 注入，模型把渠道值
 * 套到 artist-manager 社交接口上报"无效的平台"。修复后：涉及平台/渠道 ID
 * 的查询必须先调用本工具查 ID，禁止凭记忆硬编码。</p>
 *
 * <p>两套体系说明：
 * ① Plat 体系（参数名 plat_id / platform_id）：艺人管理、艺人社交、爬虫、
 * 新歌营销KPI（track-mkt-kpi）、平台榜单等接口；
 * ② DMH 渠道体系（参数名 sp_id，或歌曲数据工作台类接口的 platform_id）：
 * 歌曲播放/上榜数据（dmh-track-data 工作台）等接口。</p>
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
@Component
public class PlatformDictTools {

    /** Plat 体系完整映射（与 center-data com.centerdata.model.Plat 一致，勿手改） */
    private static final String PLAT_DICT = """
            plat_id=值 → 平台名：
            1=QQ音乐 2=DMH(音乐数据仓库) 3=网易云音乐 4=秀动 5=OWHAT 6=微博 7=抖音
            8=酷我音乐 9=酷狗音乐 10=更多票务 11=票牛 12=大麦 13=虾米音乐 14=快手
            15=Billboard 16=YoBang 17=百度指数 18=B站 19=小红书 20=芒果TV
            21=豆瓣 22=豆瓣电影 23=豆瓣音乐 24=豆瓣站点 25=Spotify 26=YouTube
            27=Instagram 28=SoundCloud 29=Facebook 30=iTunes 31=Amazon 32=Deezer
            33=LastFM 34=Songkick 35=Chartmetric 36=DMH_B2B 37=咪咕音乐 38=TDC
            39=千千音乐 40=URBAN 41=SSPUB_CP 42=汽水音乐 43=TME(腾讯音乐)

            常用社交通用段（artist-manager 社交类接口如 social-feed 仅支持）：
            6=微博 7=抖音 18=B站 19=小红书
            """;

    /** DMH 渠道体系常用映射（与 center-data com.centerdata.model.SpOrg 常用渠道一致） */
    private static final String SP_CHANNEL_DICT = """
            sp_id=值 → 渠道名：
            86=TME(腾讯音乐) 112=网易云音乐 75=AppleMusic 149=抖音
            508=汽水音乐 341=华为音乐 98=Spotify 102=Youtube 132=咪咕音乐

            注意：抖音在此体系中是 149，与 Plat 体系的 7 不同，两套体系禁止混用。
            """;

    /**
     * 查询 Plat 体系平台 ID。
     *
     * @param keyword 平台名关键词（如"抖音""微博""B站"），留空返回全量
     * @return 平台 ID 字典
     */
    @Tool(description = "查询 Plat 体系平台 ID 字典（plat_id / platform_id 参数用）。"
        + "艺人管理、艺人社交内容（social-feed）、艺人粉丝、爬虫、新歌营销KPI（track-mkt-kpi）、"
        + "平台榜单等接口的平台参数都用这套。"
        + "凡是查询涉及平台（如抖音、微博、B站、小红书、QQ音乐等）且目标接口需要 plat_id/platform_id，"
        + "必须先调用本工具查确切 ID，禁止凭记忆硬编码（如抖音是 7 不是 149）。")
    public String getPlatDict(
            @ToolParam(required = false, description = "平台名关键词，如 抖音/微博/B站；留空返回全量") String keyword) {
        return filterDict(PLAT_DICT, keyword);
    }

    /**
     * 查询 DMH 渠道体系渠道 ID。
     *
     * @param keyword 渠道名关键词（如"TME""抖音"），留空返回全量
     * @return 渠道 ID 字典
     */
    @Tool(description = "查询 DMH 渠道体系渠道 ID 字典（sp_id 参数用，歌曲数据工作台类接口的 platform_id 也是这套口径）。"
        + "歌曲播放/上榜数据（dmh-track-data 工作台、歌曲趋势）等接口用这套。"
        + "凡是查询涉及渠道（TME、网易云、AppleMusic、抖音、汽水等）且目标接口需要 sp_id 或渠道口径 platform_id，"
        + "必须先调用本工具查确切 ID，禁止凭记忆硬编码（如抖音是 149 不是 7）。")
    public String getSpChannelDict(
            @ToolParam(required = false, description = "渠道名关键词，如 TME/抖音；留空返回全量") String keyword) {
        return filterDict(SP_CHANNEL_DICT, keyword);
    }

    /** 按关键词过滤字典行；空关键词返回全量（含标题与注意事项） */
    private String filterDict(String dict, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return dict.trim();
        }
        String result = dict.lines()
            .filter(line -> line.contains(keyword.trim()))
            .reduce((a, b) -> a + "\n" + b)
            .orElse("未找到与\"" + keyword.trim() + "\"相关的条目，请去掉关键词调用本工具查看全量字典");
        return result.trim();
    }
}
