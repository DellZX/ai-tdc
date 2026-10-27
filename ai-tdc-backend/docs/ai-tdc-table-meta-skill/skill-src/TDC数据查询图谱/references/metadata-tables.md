# 歌曲元数据与跨平台关联表族

## 元数据表怎么选

| 需求 | 唯一正确表 |
|------|-----------|
| DMH/公司歌曲全集信息（含 CP、部门、负责人、发行时间） | `center_data.dmh_taihe_track_list_detail`（`tsid` 唯一键） |
| 某平台的歌曲元数据 | `view_data.<平台>_track`（见下表） |

## 平台元数据表族（`*_track` 命名规律）

`*_track` 即某平台歌曲元数据表，按平台直接对号入座：

| 表 | 平台 |
|----|------|
| `view_data.digital_track` | TME 数字平台 |
| `view_data.dmh_track` | DMH（太合） |
| `view_data.kugou_track` | 酷狗音乐 |
| `view_data.kuwo_track` | 酷我音乐 |
| `view_data.netease_track` | 网易云音乐 |
| `view_data.qishui_track` | 汽水音乐 |
| `view_data.qq_track` | QQ 音乐 |

## 跨平台关联：third_id → asset_id（tsid）

平台元数据表与太合曲库通过 `view_data.dmh_plat_track` 关联：

```sql
-- 用平台元数据表的 third_id + plat_id + is_active=1 唯一定位 asset_id（即 tsid）
SELECT asset_id
FROM view_data.dmh_plat_track
WHERE third_id = <平台表 third_id>
  AND plat_id = <平台 id>
  AND is_active = 1
```

要点：

1. `is_active = 1` 必须带上，否则会命中多条历史映射，无法唯一定位；
2. 拿到 `asset_id` 即等于 `dmh_taihe_track_list_detail.tsid`，可直接关联太合曲库与播放量表；
3. 元数据字段（歌名/歌手/发行时间）优先取自元数据表，不要从播放日志表取（见 play-log-tables.md）。

## 分发记录

`view_data.dmh_track_release_history`：太合所有歌曲的分发记录，含起止时间。
查"某首歌什么时候分发到某平台/分发时间段"用这张，不要用发行时间近似。

## 常见错误

- 错：用播放日志表取歌名/歌手等元数据字段 → 应从 `*_track` 或 `dmh_taihe_track_list_detail` 取
- 错：跨平台找歌时漏掉 `is_active=1` → 映射不唯一，关联后行数膨胀
- 错：把 `tme_radar_play_log_*` 当太合曲库全集 → 雷达是 Top1000 全量（含非在架），曲库全集必须用 `dmh_taihe_track_list_detail` 收敛
