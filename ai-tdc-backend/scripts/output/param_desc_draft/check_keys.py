# -*- coding: utf-8 -*-
import json

path = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\param_desc_draft\task_25_result.json"
with open(path, encoding="utf-8") as f:
    result = {t["id"]: t for t in json.load(f)}

# Controller 实际键集(人工核对自源码)
expect = {
    667: {"query_date_start","query_date_end","dashi_track_ids","publish_month_start","publish_month_end","record_company","plat_id","auth_valid","link_valid","keyword","hot_song_filter","infringement_type"},
    672: {"query_date_start","query_date_end","dashi_track_ids","publish_month_start","publish_month_end","record_company","plat_id","auth_valid","link_valid","keyword","hot_song_filter","infringement_type"},
    665: {"page_num","page_size","query_date_start","query_date_end","dashi_track_ids","publish_month_start","publish_month_end","public_time","record_company","plat_id","auth_valid","link_valid","keyword","monitor_song_name","monitor_artist","sort_field","sort_order","hot_song_filter","infringement_type"},
    661: {"page_num","page_size","keyword","monitor_status"},
    720: {"top_n"},
    666: {"dashi_track_id","monitor_song_name","monitor_artist","company_name","public_time","is_license_valid"},
    662: {"id","is_monitor"},
    730: {"id","song_name","original_singer","lyricist","composer","category","ratio","lyric"},
    719: {"third_id","is_monitor_stats"},
    596: {"period"},
    597: {"plat_id","chart_id","start","end","xaxis_type"},
    671: {"plat_id","chart_id","track_own","track_name","third_id","export_plat_id","start","end"},
    599: {"plat_id","chart_id","track_own","track_name","start","end","limit","page"},
    669: {"plat_id","third_id","chart_id","chart_date"},
    598: {"plat_id","chart_id","track_own","track_name","start","end"},
    601: {"platform","id","start","end","chart_type","chart"},
    717: {"dashi_track_id","monitor_song_name","monitor_artist","company_name","public_time"},
    718: {"third_id"},
    673: {"keyword"},
    668: {"keyword"},
    780: {"file"},
    663: {"file"},
    781: set(),
    664: set(),
    674: set(),
}
for tid, keys in expect.items():
    actual = set(result[tid]["param_desc"].keys())
    assert actual == keys, "id=%d mismatch: extra=%s missing=%s" % (tid, actual - keys, keys - actual)
print("task_25 key-set check: 25/25 OK")
