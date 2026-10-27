# 榜单表族：榜单明细 / 榜单去重 / 小时榜

## 同族三表选择规则

| 表 | 粒度 | 用途 |
|----|------|------|
| `chart_detail`（首选） | 日榜明细 | 默认用这张：在榜天数、最高排名、上榜歌曲数 |
| `chart_detail_only` | 日榜去重 | 仅当用户明确要"去重后榜单"时使用 |
| `chart_detail_hour_only` | 小时榜 | 仅当用户明确要小时粒度时使用 |

同族默认取第一张（铁律 5）：用户说"榜单"而未指明粒度时，一律 `chart_detail`；
只有明确出现"小时榜""实时榜"字样才切换 `chart_detail_hour_only`，且同一回答不得混用两表。

## 太合歌曲上榜历史：tdc_chart_detail

`view_data.tdc_chart_detail` 是太合歌曲在各大平台的上榜历史。查"某首太合歌曲上过哪些平台榜单 /
上榜时间段 / 榜单排名历史"用这张；它记录的是太合歌曲维度，与上面的通用榜单明细表互为补充：

- 问"某平台某天的榜单" → 同族三表（chart_detail 优先）
- 问"某首太合歌曲的上榜历史/在榜情况" → `tdc_chart_detail`

## 太合曲库收敛子查询（重要）

榜单表是"打榜行为"，不是"太合曲库全集"。凡涉及「曲库覆盖率」「TOP N 占比」：

```sql
-- 先收敛太合曲库（子查询），再与榜单/播放关联
SELECT ... FROM chart_detail c
WHERE c.track_id IN (
    SELECT track_id FROM center_data.dmh_taihe_track_list_detail
    WHERE <在架/有效条件>
)
```

## 常见错误

- 错：直接对 `tme_radar_play_log_*` 做排名 → 雷达全量含非在架歌曲，不是榜单
- 错：用小时榜表回答"本周在榜天数" → 粒度错误导致行数膨胀
- 对：先确认粒度需求 → 选表 → 曲库收敛 → 时间范围过滤
