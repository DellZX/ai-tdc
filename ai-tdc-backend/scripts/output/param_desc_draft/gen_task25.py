# -*- coding: utf-8 -*-
"""生成 task_25(music 模块 25 条工具)的 param_desc 结果文件"""
import json

DASHI_COMMON = {
    "query_date_start": "监控数据更新区间的起点，格式 yyyy-MM-dd HH:mm:ss；前端按查询周选择后取该周周日 00:00:00，与 query_date_end 构成半开区间 [起, 止)，示例：2026-10-05 00:00:00",
    "query_date_end": "监控数据更新区间的终点，格式 yyyy-MM-dd HH:mm:ss；取所选周次日 00:00:00（半开区间，不含该点），需与 query_date_start 成对传入，示例：2026-10-12 00:00:00",
    "dashi_track_ids": "大石监控曲目 ID 列表（侵权页监控歌曲ID列的值），整数数组，用于只处理指定曲目，不传查全部，示例：[1001,1002]",
    "publish_month_start": "歌曲发行月份区间的起始，格式 yyyy-MM-dd HH:mm:ss，取所选月 1 日 00:00:00，与 publish_month_end 构成半开区间，需成对传入，示例：2026-01-01 00:00:00",
    "publish_month_end": "歌曲发行月份区间的终点，格式 yyyy-MM-dd HH:mm:ss，取结束月的次月 1 日 00:00:00（半开区间，不含该点），需与 publish_month_start 成对传入，示例：2026-02-01 00:00:00",
    "record_company": "唱片公司名称（前端唱片公司下拉，选项来自 /music/dashi/infringing/record-companies 接口），精确匹配，最长 100 字符，示例：环球音乐",
    "plat_id": "监控平台 ID（前端平台下拉，选项来自 /music/dashi/infringing/platforms 接口）：1=QQ音乐、3=网易云音乐、8=酷我音乐、9=酷狗音乐，不传查全部平台",
    "auth_valid": "授权有效性筛选（前端授权有效下拉）：true=授权有效、false=授权无效，不传查全部",
    "link_valid": "链接有效性筛选（前端链接有效下拉）：true=链接有效、false=链接失效，不传查全部",
    "keyword": "关键词模糊检索，按监控平台歌曲名/艺人名模糊匹配，最长 100 字符，示例：晴天",
    "hot_song_filter": "热度歌曲筛选（前端热度歌曲下拉）：rising=QQ音乐收藏量连续上涨，不传查全部",
    "infringement_type": "侵权类型筛选（前端侵权类型下拉）：creator=作词作曲侵权（未收录作词作曲信息）、lyric=歌词信息侵权（歌词信息非空），不传查全部",
}

TAIHE_PLAT = "平台筛选，可选值：all(全部平台，默认)、1(QQ音乐)、3(网易云音乐)、8(酷我音乐)、9(酷狗音乐)"
TAIHE_CHART = ("榜单筛选，可选值：all(全部榜单，默认)或具体榜单 ID——QQ音乐 26=热歌榜、27=新歌榜、62=飙升榜；"
               "网易云音乐 3778678=热歌榜、3779629=新歌榜、19723756=飙升榜；酷我 489927=热歌榜、489928=新歌榜、489929=飙升榜；"
               "酷狗 8888=TOP500、6666=飙升榜、74534=新歌榜，示例：26")
TAIHE_TRACK_OWN = "版权归属筛选（前端版权归属多选）：0=代理、1=自有、2=共享，可多选，默认 [1,0,2] 全选，示例：[1]"
TAIHE_START = "统计开始日期（含当天），格式 yyyy-MM-dd，必填，示例：2026-09-01"
TAIHE_END = "统计结束日期（含当天），格式 yyyy-MM-dd，必填，示例：2026-09-30"

tools = []

tools.append({
    "id": 667, "path": "/center-data/backend/music/dashi/infringing/export",
    "param_desc": dict(DASHI_COMMON),
    "changed": True,
    "notes": "补全枚举(hot_song_filter/infringement_type)、周/月区间语义与平台/字典取值来源；删除 Controller 不存在的 public_time 键"
})

tools.append({
    "id": 717, "path": "/center-data/backend/music/dashi/infringing/link-detail",
    "param_desc": {
        "dashi_track_id": "大石监控曲目 ID，必填，取侵权列表行监控歌曲ID列的值，示例：123456",
        "monitor_song_name": "监控平台的歌曲名（与列表行一致，同 dashi_track_id 一起定位聚合组），最长 200 字符，示例：起风了",
        "monitor_artist": "监控平台的艺人名（与列表行一致，用于定位聚合组），最长 200 字符，示例：买辣椒也用券",
        "company_name": "版权公司名称（与列表行一致，用于定位聚合组），最长 200 字符，示例：某某音乐文化有限公司",
        "public_time": "发行时间（与列表行一致，用于定位聚合组），格式 yyyy-MM-dd HH:mm:ss，示例：2024-05-01 12:00:00",
    },
    "changed": True,
    "notes": "补全各字段定位聚合组的作用与取值来源（列表行回传）"
})

tools.append({
    "id": 781, "path": "/center-data/backend/music/dashi/infringing/link-valid-template",
    "param_desc": {},
    "changed": False,
    "notes": "无参数接口，保持空"
})

tools.append({
    "id": 665, "path": "/center-data/backend/music/dashi/infringing/list",
    "param_desc": {
        "page_num": "页码，整数，从 1 开始，默认 1",
        "page_size": "每页条数，整数，1~500，默认 10",
    },
    "param_desc": {
        "page_num": "页码，整数，从 1 开始，默认 1",
        "page_size": "每页条数，整数，1~500，默认 10",
        **DASHI_COMMON,
        "public_time": "发行时间单值筛选（歌曲详情页跳转场景），格式 yyyy-MM-dd，按该日全天 [当日, 次日) 匹配发行时间，示例：2024-05-01",
        "monitor_song_name": "监控平台歌曲名（歌曲详情页跳转场景），精确匹配，最长 100 字符，示例：起风了",
        "monitor_artist": "监控平台艺人名（歌曲详情页跳转场景），精确匹配，最长 100 字符，示例：买辣椒也用券",
        "sort_field": "排序字段，可选值：qqCommentCount(QQ评论数)、qqFavoriteCount(QQ收藏数)；须与 sort_order 成对传入，缺省走默认排序",
        "sort_order": "排序方向，可选值：asc(升序)、desc(降序)；须与 sort_field 成对传入，缺省走默认排序",
    },
    "changed": True,
    "notes": "补全 sort_field/sort_order/hot_song_filter/infringement_type 枚举、周区间语义、public_time/monitor 字段精确匹配语义"
})

tools.append({
    "id": 673, "path": "/center-data/backend/music/dashi/infringing/monitor-songs",
    "param_desc": {
        "keyword": "监控歌曲名模糊搜索关键字（侵权页监控歌曲下拉的搜索框，按大石监控曲目名匹配），最长 100 字符，不传返回全量，示例：起风了",
    },
    "changed": True,
    "notes": "补全下拉用途与数据来源说明"
})

tools.append({
    "id": 674, "path": "/center-data/backend/music/dashi/infringing/platforms",
    "param_desc": {},
    "changed": False,
    "notes": "无参数接口，保持空"
})

tools.append({
    "id": 718, "path": "/center-data/backend/music/dashi/infringing/qq-metrics-trend",
    "param_desc": {
        "third_id": "歌曲第三方 ID，必填，取侵权列表行的 third_id 字段（QQ音乐侧歌曲 ID），用于查询该歌的收藏量/评论数逐日趋势，示例：1234567890",
    },
    "changed": True,
    "notes": "补全 third_id 取值来源（侵权列表行 third_id 字段）"
})

tools.append({
    "id": 668, "path": "/center-data/backend/music/dashi/infringing/record-companies",
    "param_desc": {
        "keyword": "唱片公司名称模糊搜索关键字（侵权页唱片公司下拉的搜索框，按已监控公司名 distinct 匹配），最长 100 字符，不传返回全量，示例：环球",
    },
    "changed": True,
    "notes": "补全下拉用途与数据来源说明"
})

tools.append({
    "id": 672, "path": "/center-data/backend/music/dashi/infringing/summary",
    "param_desc": dict(DASHI_COMMON),
    "changed": True,
    "notes": "补全枚举(hot_song_filter/infringement_type)与周/月区间语义；键集已与 Controller 对齐"
})

tools.append({
    "id": 664, "path": "/center-data/backend/music/dashi/monitor/import-template",
    "param_desc": {},
    "changed": False,
    "notes": "无参数接口，保持空"
})

tools.append({
    "id": 661, "path": "/center-data/backend/music/dashi/monitor/list",
    "param_desc": {
        "page_num": "页码，整数，从 1 开始，默认 1",
        "page_size": "每页条数，整数，1~500，默认 10",
        "keyword": "关键词模糊检索，按歌曲名/原唱艺人名模糊匹配，最长 100 字符，示例：晴天",
        "monitor_status": "监控开关状态筛选（前端监控状态下拉）：true=开启监控、false=关闭监控，不传查全部",
    },
    "changed": True,
    "notes": "补全 monitor_status 布尔语义与 keyword 匹配字段（歌曲名/艺人名）"
})

tools.append({
    "id": 720, "path": "/center-data/backend/music/dashi/infringing/batch-auto-collect",
    "param_desc": {
        "top_n": "批量开启定期采集的歌曲数量 Top N：先清空全部 QQ 平台歌曲的定期采集开关，再按 QQ 收藏量降序取前 N 首开启；可选值 200、300、400、500（前端选项），默认 200，正整数且不超过 500，示例：200",
    },
    "changed": True,
    "notes": "服务端仅使用 top_n 字段（Controller 注释明确忽略其他过滤条件），删除 24 个无效键，body 键名改为 snake_case 的 top_n"
})

tools.append({
    "id": 666, "path": "/center-data/backend/music/dashi/infringing/update-auth-valid",
    "param_desc": {
        "dashi_track_id": "大石监控曲目 ID，必填，取侵权列表行监控歌曲ID列的值，示例：123456",
        "monitor_song_name": "监控平台歌曲名（与列表行一致，同 dashi_track_id 定位聚合组），最长 200 字符，示例：起风了",
        "monitor_artist": "监控平台艺人名（与列表行一致，用于定位聚合组），最长 200 字符，示例：买辣椒也用券",
        "company_name": "版权公司名称（与列表行一致，用于定位聚合组），最长 200 字符，示例：某某音乐文化有限公司",
        "public_time": "发行时间（与列表行一致，用于定位聚合组），格式 yyyy-MM-dd HH:mm:ss，示例：2024-05-01 12:00:00",
        "is_license_valid": "要写入的授权有效标记（人工维护字段，Runner 刷新不覆盖）：true=授权有效、false=授权无效，必填，示例：true",
    },
    "changed": True,
    "notes": "body 键名由 camelCase 改为 snake_case（全局 Jackson SNAKE_CASE，前端实际传 snake_case），补全 is_license_valid 语义"
})

tools.append({
    "id": 780, "path": "/center-data/backend/music/dashi/infringing/update-link-valid",
    "param_desc": {
        "file": "待批量刷新链接状态的 Excel 清单（.xlsx，multipart/form-data 上传），列格式须与链接状态更新模板一致（大石歌曲ID/歌曲名/艺人名/唱片公司/发行时间共 5 列），模板可先调用链接状态更新模板下载接口获取，示例：dashi_links_20260101.xlsx",
    },
    "changed": True,
    "notes": "补全文件 5 列格式与模板来源"
})

tools.append({
    "id": 663, "path": "/center-data/backend/music/dashi/monitor/import",
    "param_desc": {
        "file": "待导入的大石监控歌曲清单（.xlsx，multipart/form-data 上传，必填），列格式须与监控导入模板一致（含示例行），模板可先调用监控导入模板下载接口获取，导入时逐行解析、去重后入库，示例：dashi_monitor_list.xlsx",
    },
    "changed": True,
    "notes": "补全模板来源与导入行为说明"
})

tools.append({
    "id": 662, "path": "/center-data/backend/music/dashi/monitor/update-status",
    "param_desc": {
        "id": "大石监控歌曲记录 ID（监控管理列表行的 id），必填，示例：1024",
        "is_monitor": "监控开关标记：true=开启监控、false=关闭监控，必填，示例：true",
    },
    "changed": True,
    "notes": "body 键名改为 snake_case（is_monitor），补全 ID 取值来源"
})

tools.append({
    "id": 719, "path": "/center-data/backend/music/dashi/infringing/auto-collect",
    "param_desc": {
        "third_id": "歌曲第三方 ID（QQ音乐侧歌曲 ID），必填，取侵权列表行的 third_id 字段，示例：1234567890",
        "is_monitor_stats": "该歌曲 QQ 平台定期采集开关：true=开启定期采集、false=关闭定期采集，必填，示例：true",
    },
    "changed": True,
    "notes": "补全两参数取值来源与开关语义"
})

tools.append({
    "id": 730, "path": "/center-data/backend/music/dashi/monitor/update",
    "param_desc": {
        "id": "大石监控歌曲记录 ID（监控管理列表行的 id），必填，示例：1024",
        "song_name": "歌曲名称，最长 255 字符，示例：孤勇者",
        "original_singer": "原唱歌手名称，最长 255 字符，示例：陈奕迅",
        "lyricist": "作词人姓名，示例：唐恬",
        "composer": "作曲人姓名，示例：钱雷",
        "category": "歌曲分类标签，最长 100 字符，示例：流行",
        "ratio": "歌曲占比，最长 50 字符，支持 50% 或 0.5 两种写法，示例：50%",
        "lyric": "歌曲歌词内容，示例：都是勇敢的",
    },
    "changed": True,
    "notes": "body 键名改为 snake_case，补全各字段校验上限与 ratio 格式"
})

tools.append({
    "id": 596, "path": "/center-data/backend/music/charts/taihe/dashboard/summary",
    "param_desc": {
        "period": "汇总统计周期，可选值：day(昨日)、month(最近一月/近30天)、quarter(季度/近90天)、half(半年/近180天)、year(全年/近365天)，默认 day；返回当前周期与上一周期的占比对比，示例：month",
    },
    "changed": True,
    "notes": "补全 period 五个枚举值及各自统计窗口含义"
})

tools.append({
    "id": 597, "path": "/center-data/backend/music/charts/taihe/dashboard/trend",
    "param_desc": {
        "plat_id": "音乐平台 ID，必填：1=QQ音乐、3=网易云音乐、8=酷我音乐、9=酷狗音乐，示例：1",
        "chart_id": "榜单 ID，必填，取值随平台不同——QQ音乐 26=热歌榜、27=新歌榜、62=飙升榜；网易云音乐 3778678=热歌榜、3779629=新歌榜、19723756=飙升榜；酷我 489927=热歌榜、489928=新歌榜、489929=飙升榜；酷狗 8888=TOP500、6666=飙升榜、74534=新歌榜，示例：26",
        "start": "趋势开始日期，格式 yyyy-MM-dd，必填（前端默认取 1 年前），示例：2025-10-14",
        "end": "趋势结束日期，格式 yyyy-MM-dd，必填（前端默认取昨天），示例：2026-10-14",
        "xaxis_type": "横轴聚合粒度，可选值：day(按日)、month(按月)，前端默认按月，示例：month",
    },
    "changed": True,
    "notes": "补全 plat_id/chart_id 枚举、xaxis_type 枚举与默认时间范围"
})

tools.append({
    "id": 671, "path": "/center-data/backend/music/charts/taihe/detail/export-track-data",
    "param_desc": {
        "plat_id": TAIHE_PLAT,
        "chart_id": TAIHE_CHART,
        "track_own": TAIHE_TRACK_OWN,
        "track_name": "歌曲名称，模糊匹配，可选，示例：漠河舞厅",
        "third_id": "平台侧歌曲第三方 ID，从上榜列表行发起导出时传入，用于只导出该歌曲的上榜明细与截图，可选，示例：123456789",
        "export_plat_id": "导出任务关联的平台 ID，从上榜列表行发起导出时传该行 plat_id，可选，示例：1",
        "start": TAIHE_START,
        "end": TAIHE_END,
    },
    "changed": True,
    "notes": "补全 plat_id/chart_id 枚举、track_own 三值语义(0代理/1自有/2共享)、third_id 与 export_plat_id 取值来源"
})

tools.append({
    "id": 599, "path": "/center-data/backend/music/charts/taihe/detail/list",
    "param_desc": {
        "plat_id": TAIHE_PLAT,
        "chart_id": TAIHE_CHART,
        "track_own": TAIHE_TRACK_OWN,
        "track_name": "歌曲名称，模糊匹配，可选，示例：漠河舞厅",
        "start": TAIHE_START,
        "end": TAIHE_END,
        "limit": "每页条数，整数，默认 40（前端可选 40/80/100），示例：40",
        "page": "页码，整数，从 0 开始（第 1 页传 0），默认 0，示例：0",
    },
    "changed": True,
    "notes": "修正 limit 默认值(40 非 20)与 page 从 0 开始的语义，补全枚举"
})

tools.append({
    "id": 669, "path": "/center-data/backend/music/charts/taihe/detail/screenshot-by-point",
    "param_desc": {
        "plat_id": "音乐平台 ID，必填：1=QQ音乐、3=网易云音乐、8=酷我音乐、9=酷狗音乐，示例：1",
        "third_id": "平台侧歌曲第三方 ID，必填，取上榜列表行或趋势点的 track_third_id，示例：123456789",
        "chart_id": "榜单 ID，必填，取趋势点的 chart_id（如 QQ音乐 26=热歌榜），示例：26",
        "chart_date": "上榜日期，格式 yyyy-MM-dd，必填，取趋势点的 chart_date，示例：2026-09-30",
    },
    "changed": True,
    "notes": "补全四个必填参数的枚举与取值来源（趋势点回传）"
})

tools.append({
    "id": 598, "path": "/center-data/backend/music/charts/taihe/detail/summary",
    "param_desc": {
        "plat_id": TAIHE_PLAT,
        "chart_id": TAIHE_CHART,
        "track_own": TAIHE_TRACK_OWN,
        "track_name": "歌曲名称，模糊匹配，可选，示例：夜曲",
        "start": TAIHE_START,
        "end": TAIHE_END,
    },
    "changed": True,
    "notes": "修正 track_own 枚举(0代理/1自有/2共享)，补全 plat_id/chart_id 枚举与日期含端点语义"
})

tools.append({
    "id": 601, "path": "/center-data/backend/music/charts/taihe/detail/trend",
    "param_desc": {
        "platform": "音乐平台 ID，必填：1=QQ音乐、3=网易云音乐、8=酷我音乐、9=酷狗音乐，示例：1",
        "id": "平台侧歌曲第三方 ID（上榜列表行的 track_third_id，缺失时可用 MID），必填，示例：123456789",
        "start": "趋势开始日期（含当天），格式 yyyy-MM-dd，必填，示例：2026-09-01",
        "end": "趋势结束日期（含当天），格式 yyyy-MM-dd，必填，示例：2026-09-30",
        "chart_type": "榜单数据粒度，可选值：day(日榜，默认)、hour(小时榜)，示例：day",
        "chart": "榜单范围，可选值：all(全部榜单，默认)、key_chart(各平台核心榜单)或具体榜单 ID（如 26），示例：all",
    },
    "changed": True,
    "notes": "补全 platform/id 取值来源、chart_type(day/hour)与 chart(all/key_chart/具体ID)枚举"
})

out = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\param_desc_draft\task_25_result.json"
with open(out, "w", encoding="utf-8") as f:
    json.dump(tools, f, ensure_ascii=False, indent=2)
print("task_25: %d tools written" % len(tools))
