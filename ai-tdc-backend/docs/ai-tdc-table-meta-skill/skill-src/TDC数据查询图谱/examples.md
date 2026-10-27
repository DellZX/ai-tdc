# 正确 vs 错误 SQL 口径对照

## 例 1：歌曲近 7 天播放量

```sql
-- 错：用明细表 + 无时间收敛（亿级表全扫 + 与终表口径不一致）
SELECT count(*) FROM view_data.dmh_track_play_log_day;

-- 对：日终表 + use_date 收敛
SELECT use_date, sum(play_cnt) AS play_cnt
FROM view_data.dmh_track_play_log_day_final
WHERE track_id = 123 AND use_date >= '2026-09-16' AND use_date < '2026-09-23'
GROUP BY use_date
ORDER BY use_date;
```

## 例 2：太合曲库 TOP 20 播放

```sql
-- 错：对雷达全量直接 TOP N（混入非在架歌曲）
SELECT track_name, sum(play_cnt) FROM tme_radar_play_log_day GROUP BY track_name ORDER BY 2 DESC LIMIT 20;

-- 对：先曲库收敛，再关联播放
SELECT t.track_name, sum(p.play_cnt) AS play_cnt
FROM (
    SELECT track_id FROM center_data.dmh_taihe_track_list_detail WHERE <有效条件>
) k
JOIN view_data.dmh_track_play_log_day_final p ON p.track_id = k.track_id
    AND p.use_date >= '2026-09-16' AND p.use_date < '2026-09-23'
JOIN <曲目维表> t ON t.track_id = k.track_id
GROUP BY t.track_name
ORDER BY play_cnt DESC
LIMIT 20;
```

## 例 3：网易云渠道播放量

```sql
-- 错：DMH 全量表按渠道切片近似
SELECT sum(play_cnt) FROM view_data.dmh_track_play_log_day_final WHERE plat_id = <网易>;

-- 对：专用渠道表（日粒度）
SELECT use_date, sum(play_cnt) AS play_cnt
FROM view_data.dmh_wy_song_playcnt
WHERE use_date >= '2026-09-16' AND use_date < '2026-09-23'
GROUP BY use_date
ORDER BY use_date;
```

## 例 4：汽水渠道播放量

```sql
-- 错：不带 metric_type，混入非播放量指标
SELECT sum(metric_value) FROM view_data.qs_metric_log WHERE use_date >= '2026-09-16';

-- 对：必须带 metric_type=2（播放量）
SELECT sum(metric_value) AS play_cnt
FROM view_data.qs_metric_log
WHERE metric_type = 2
  AND use_date >= '2026-09-16' AND use_date < '2026-09-23';
```

## 例 5：跨平台定位太合歌曲（third_id → tsid）

```sql
-- 错：漏掉 is_active=1，命中多条历史映射
SELECT asset_id FROM view_data.dmh_plat_track WHERE third_id = 888;

-- 对：third_id + plat_id + is_active=1 唯一定位 asset_id（即 tsid）
SELECT asset_id
FROM view_data.dmh_plat_track
WHERE third_id = 888 AND plat_id = <平台 id> AND is_active = 1;
```

## 例 6：版税金额

```sql
-- 错：播放量 × 单价估算
SELECT sum(play_cnt) * 0.001 FROM view_data.dmh_track_play_log_day_final WHERE ...;

-- 对：结算链路原值
SELECT settlement_month, sum(royalty_amount)
FROM center_data.DMH_ROYALTY_DETAIL
WHERE cp_id = 456
GROUP BY settlement_month;
```

## 自检清单（写完 SQL 过一遍）

- [ ] 播放量统一用 `_day_final`，同一回答未混用同族表
- [ ] 亿级表带了时间范围条件
- [ ] 曲库统计先收敛再关联
- [ ] 渠道播放量用了专表：网易 `dmh_wy_song_playcnt`、汽水 `qs_metric_log` + `metric_type=2`
- [ ] 跨平台关联带了 `plat_id` + `is_active=1`
- [ ] 元数据字段取自 `*_track` / `dmh_taihe_track_list_detail`，未从日志表取
- [ ] 金额来自结算表而非播放量估算
- [ ] 两个口径对比在回答中标注了各自来源表
