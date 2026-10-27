# A 类分支：业务接口取数路径（标准业务口径）

> 本文档只在**A 类·标准业务口径路径**下阅读（有现成业务接口的数据问题）。
> 你的取数路径是 `search_tools` 检索业务工具 → `call_tool` 调用，**没有第二条路**。

## 第一步·排查接口权限（强制，先于一切映射）

`search_tools` 检索返回的工具列表 = 当前用户**有权**的业务能力范围（检索结果即权限边界）：

1. 先按业务域关键词检索（如：歌曲、播放量、榜单、版权/版税、结算、雷达、演出、抖音、短链）；
2. 检索结果为空或没有对应域的工具 = 当前用户**无该接口权限**；
3. **权限不足的处理（禁止绕弯）**：直接告知用户并引导申请，话术参考——
   「您当前没有 XX 数据的接口权限，如需查询可向管理员申请开通对应接口权限；
   如需数据库明细级查数，可向管理员申请对应表的授权」。
4. 禁止动作：反复换关键词试探、编造数据、把无权限说成"暂时查不到"。

## A→B 转换出口（一次转换即定，禁止反复横跳）

`search_tools` 检索不到对口工具、且问题确属**自由数据分析**（跨表聚合、趋势统计、
口径自由组合、看板搭建）而非标准业务口径时，转读 `references/deep-mode.md` 走
数据库路径（数据库四件套全体会话挂载，能查的表由表授权实时决定）。
转换后不得再回本分支反复检索同一批关键词。

## 第二步·业务需求 → 工具族映射

按业务域检索对应工具族（工具名以下划线分段，同一族共享前缀）：

| 业务需求 | search_tools 关键词 | 工具族（前缀匹配） |
|----------|--------------------|--------------------|
| 歌曲详情/曲库检索 | 歌曲检索 / 曲库 | `search_track_details`、`search_filter_entities`、`search_artist_candidates` |
| 播放量/使用量统计与趋势 | 播放量 / 使用量 | `get_track_usage_summary`、`get_track_trend_series`、`get_track_usage_by_*`（按歌曲/平台/艺人/CP/子CP） |
| 版税/结算/分成金额 | 版税 / 结算 / 分成 | `get_track_settlement_summary`、`get_track_settlement_*`（按月/歌曲/平台/艺人/CP）、`get_track_settlement_sale_type_breakdown` |
| 平台榜单/在榜历史 | 榜单 / 排名 | `get_chart_catalog`、`get_chart_summary`、`get_chart_detail`、`get_chart_track_history` |
| TME 雷达（Top1000 歌曲/艺人） | 雷达 / TME | `search_tme_radar`、`get_tme_radar_song_*`、`get_tme_radar_artist_*`（含画像/趋势/推广/榜单记录） |
| 网易广告歌曲 | 网易 / 广告 | `get_netease_ad_song_*`（详情/画像/付费生命周期/趋势/榜单）、`enqueue_netease_ad_song_trend_index` |
| 演出/秀动 | 演出 / 秀动 / 演唱会 | `search_show_*`、`get_show_activity_*`、`get_showstart_*` |
| 抖音监控 | 抖音 / 监控 | `get_douyin_monitor_*`、`get_douyin_video_*`、`parse_douyin_video_url`、`add_douyin_monitor_video` |
| 短链 | 短链 / 短网址 | `get_short_url_*`、`create_short_url`、`update_short_url` |
| 平台/渠道字典 | 字典 / 平台 | `getPlatDict`、`getSpChannelDict`（查询前必须先查字典，禁止硬编码 ID） |

## 第三步·参数口径注意事项

- **平台 ID 两套体系禁止混用**：Plat 体系（plat_id）与 DMH 渠道体系（sp_id）ID 不同
  （同是"抖音"：Plat=7，渠道=149），调用前先用字典工具查确切 ID；
- **时间参数**：相对时间（今天/上周/本月）先按当前日期换算成明确起止日期再传参；
- **分页**：Top N 场景直接传 page_size=N（如"前十"传 10）；
- **snake_case**：动态工具参数名一般为 snake_case，以工具描述中的 params_schema 为准。

## 权限不足时的完整话术模板

```
您当前没有查询「XX 数据」的接口权限。可以：
1. 向管理员申请开通对应业务接口权限；
2. 如需数据库明细级查数（自定义维度聚合），可向管理员申请对应表的授权。
```

告知后停止探索，不要继续换关键词检索或回答"数据暂时不可用"。
