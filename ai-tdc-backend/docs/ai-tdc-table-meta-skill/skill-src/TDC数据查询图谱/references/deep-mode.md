# B 类分支：数据库选表与口径铁律（自由数据分析路径）

> 本文档只在**B 类·自由数据分析路径**下阅读（跨表聚合、趋势统计、口径自由组合、
> 看板卡片搭建等；数据库四件套全体登录会话挂载，能查什么由表授权实时决定）。
> 表名与口径说明仅对数据库取数路径有意义。

## 第一步·排查表权限（强制，先于一切选表）

`searchTables` / `listDbTables` 返回的表 = 当前用户**有权**查询的表集合（系统已按表授权过滤，返回清单即权限边界）：

1. 选表第一步先 `searchTables` 按业务问题语义检索，返回命中即有权表；
2. 目标表检索不到、或 `describeTable`/`queryDb` 提示"不在授权范围"= 当前用户**无该表权限**；
3. **权限不足的处理（禁止绕弯）**：直接告知用户并引导申请，话术参考——
   「该表不在您当前的授权范围内，如需查询可向管理员申请表授权」。
4. 禁止动作：换口径相近但未经检索确认的表碰运气、对无权表反复重试、浏览全表清单找替代表、变造表名硬凑。

## 第二步·选表铁律

1. 歌曲播放量统计一律用 `view_data.dmh_track_play_log_day_final`；同一回答内多处播放量对比必须复用同一张表，禁止混用 `_day`/`_month`/`_all` 同族表。
2. 「网易云渠道播放量」只用 `view_data.dmh_wy_song_playcnt`（太合歌曲在网易的日粒度播放量），禁止用 DMH 全量表按 plat_id 切片近似；汽水渠道播放量用 `view_data.qs_metric_log` 且必须带 `metric_type=2`。
3. 「太合曲库全集」（TOP N/覆盖率）必须先用 `center_data.dmh_taihe_track_list_detail` 收敛；`tme_radar_play_log_*` 是雷达全量（含非在架），不可当太合曲库。
4. 播放量日对比锁 `use_date`，月对比锁月粒度表，禁止跨粒度表做同比。
5. 同族多表（chart_detail / chart_detail_only / chart_detail_hour_only）默认取第一张，仅用户明确要小时粒度才换。
6. 大表必须先时间收敛再聚合，具体约束以 searchTables 输出中的「查询约束」为准。
7. 同域多表命中时，若无法判断该用哪张，先读本技能对应 references 文件，禁止随机选一张。
8. 爬虫域数据（汽水/网易/TME雷达）优先用对应业务工具，不要直接 queryDb 裸查 ClickHouse。
9. 搜索结果为空时先检查时间范围与曲库收敛，不要立刻改换口径不同的表碰运气。
10. 涉及金额/版税必须用 `center_data.DMH_ROYALTY_DETAIL` 链路，禁止用播放量估算。
11. `showstart2` 库（演出 BI）在独立 ClickHouse 实例上，禁止与其余库同句 JOIN：需要跨库时拆成两步查询；演出热度/搜索日志/埋点明细查 showstart2（一律用 `_all` 表），订单与退款查 ordercenter。

## 第三步·高频表速查

### center_data 库（核心两表）

| 表 | 用途 |
|----|------|
| `center_data.DMH_ROYALTY_DETAIL` | DMH 公司结算表，凡涉及计算金额的数据看这张 |
| `center_data.dmh_taihe_track_list_detail` | DMH/公司所有歌曲信息映射表，`tsid` 唯一键；含歌曲元数据、`cp_name`/`sub_cp_name`、发行时间、所属部门与负责人。找 DMH 或公司歌曲信息直接用这张 |

### view_data 库

**平台歌曲元数据表族**：`*_track` 即某平台歌曲元数据表——

| 表 | 平台 |
|----|------|
| `view_data.digital_track` | TME 数字平台 |
| `view_data.dmh_track` | DMH（太合） |
| `view_data.kugou_track` | 酷狗音乐 |
| `view_data.kuwo_track` | 酷我音乐 |
| `view_data.netease_track` | 网易云音乐 |
| `view_data.qishui_track` | 汽水音乐 |
| `view_data.qq_track` | QQ 音乐 |

**播放量/关联/榜单**：

| 表 | 用途 |
|----|------|
| `view_data.dmh_plat_track` | 各平台与 DMH（太合）歌曲关联关系表：`*_track.third_id` + `plat_id` + `is_active=1` 可唯一定位 `asset_id`（即 tsid） |
| `view_data.dmh_track_play_log_day` | 太合所有歌曲播放量日表（数据一来即入） |
| `view_data.dmh_track_play_log_month` | 太合所有歌曲播放量月表（数据一来即入） |
| `view_data.dmh_track_play_log_day_final` | 播放量去重终表（某平台播放量歌曲数达昨日 80% 才入表） |
| `view_data.dmh_track_play_growth` | 太合所有歌曲的同比、环比及总播放量 |
| `view_data.dmh_track_release_history` | 太合所有歌曲分发记录，含起止时间 |
| `view_data.dmh_wy_song_playcnt` | 太合歌曲在网易云音乐日粒度播放量 |
| `view_data.qs_metric_log` | 太合歌曲在汽水音乐的指标日志，`metric_type=2` 即播放量 |
| `view_data.tdc_chart_detail` | 太合歌曲在各大平台的上榜历史 |
| `view_data.tme_radar_play_log_all` | TME 雷达 Top1000 歌曲的 TME 播放量及酷我/酷狗/QQ 播放量，含 tme_id |
| `view_data.tme_radar_play_detail_log` | TME 雷达 Top1000 歌曲详情：播放量、付费播放量、付费比例、QQ/酷我/酷狗各占比等 |

## 看板卡片搭建（用户想把数据做成看板时，走 proposeWidget 提案）

用户说"做成看板/卡片/图表/我要看趋势面板"之类诉求时，先按上面铁律完成取数分析，
再调用 `proposeWidget` 工具把数据定义固化为卡片提案（前端渲染预览，用户确认后保存）。

数据定义 SQL 硬性规范（违反会被校验拒绝，修正后重新提案）：

1. **禁止自带 LIMIT**：分页与限行由看板执行层统一包装；
2. **line/bar 卡片必须 GROUP BY**：图表需要多个数据点；kpi 卡片用 SUM/COUNT
   等聚合返回单值或少量值（如年度总播放量）；
3. **table 卡片必须给 defaultOrderBy**（如 `play_count DESC, id ASC`）保证翻页稳定；
4. **可调参数用 `{param_name}` 占位符**写进 SQL（如 `WHERE stat_date >= {date_start}`），
   并在 filterSchema 声明（JSON 数组，每项 `{name,type,label}`，type 取
   date/number/string，date 格式 yyyy-MM-dd）；无参数传 `[]`；
5. SQL 引用的表必须先经 `searchTables` 确认在当前用户授权范围内。

提案成功后明确告诉用户：卡片预览已生成，请在前端确认预览并选择目标看板保存。

## 渐进式阅读路径（按域深读，禁止一次性预加载）

- 歌曲元数据/跨平台关联/tsid 映射/分发记录 → `references/metadata-tables.md`
- 播放量/日活/渠道量/同比环比 → `references/play-log-tables.md`
- 榜单/排名/在榜天数 → `references/chart-tables.md`
- 版税/结算/分成金额 → `references/copyright-tables.md`
- 粉丝画像/听众画像 → `references/fan-profile-tables.md`
- 秀动/演出/活动订单 → `references/show-tables.md`
- 汽水/网易/TME 雷达爬虫数据 → `references/crawler-api.md`
- 正确 vs 错误 SQL 对照 → `examples.md`

用 `listSkillFiles` 确认文件存在后，再 `readSkillFile` 按需读取。
