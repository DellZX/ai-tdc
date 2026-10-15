# -*- coding: utf-8 -*-
"""生成 task_28(plat-chart 模块 6 条工具)的 param_desc 结果文件"""
import json

PLAT_CHART_PLAT = "音乐平台 ID，必填，正整数；榜单页支持的平台：1=QQ音乐、3=网易云音乐、7=抖音、8=酷我音乐、9=酷狗音乐、16=由你音乐、42=汽水音乐，其余平台无榜单数据，示例：1"
CHART_DISTINCTION = "榜单分类，必填，正整数，可选值：1=日榜、2=周榜；某平台支持的分类可先调用查询榜单分类接口获取，示例：1"
CHART_ID = "榜单 ID，字符串，必填，取值来自查询榜单接口返回的该平台榜单列表（如 QQ音乐 26=热歌榜），示例：26"
CHART_DATE = "榜单日期，格式 yyyy-MM-dd，必填；一般取昨天，酷狗平台数据滞后一天（最多到前天），示例：2026-10-14"
WEEK_NUM = "周编号，格式 yyyy-ww（年-周数），必填，以周日为一周起点、该年首个周日所在周为第 1 周，前端取上周，示例：2026-41"

tools = []

tools.append({
    "id": 624, "path": "/center-data/backend/plat-chart/query-chart",
    "param_desc": {
        "plat_id": PLAT_CHART_PLAT,
        "chart_distinction": CHART_DISTINCTION,
    },
    "changed": True,
    "notes": "补全 chart_distinction 枚举(1=日榜/2=周榜)与 plat_id 榜单页支持的平台清单"
})

tools.append({
    "id": 619, "path": "/center-data/backend/plat-chart/query-chart-detail-by-daily",
    "param_desc": {
        "plat_id": PLAT_CHART_PLAT,
        "chart_id": CHART_ID,
        "chart_date": CHART_DATE,
    },
    "changed": True,
    "notes": "补全 chart_id 取值来源(查询榜单接口)与 chart_date 时效性(昨天/酷狗滞后一天)"
})

tools.append({
    "id": 620, "path": "/center-data/backend/plat-chart/query-chart-detail-by-weekly",
    "param_desc": {
        "plat_id": PLAT_CHART_PLAT,
        "chart_id": CHART_ID,
        "week_num": WEEK_NUM,
    },
    "changed": True,
    "notes": "补全 week_num 格式(yyyy-ww)与周起点定义(周日为一周起点)"
})

tools.append({
    "id": 623, "path": "/center-data/backend/plat-chart/query-chart-distinction",
    "param_desc": {
        "plat_id": PLAT_CHART_PLAT,
    },
    "changed": True,
    "notes": "补全 plat_id 榜单页支持的平台清单"
})

tools.append({
    "id": 621, "path": "/center-data/backend/plat-chart/query-qq-chart-detail-by-daily",
    "param_desc": {
        "plat_id": "音乐平台 ID，必填，正整数；本接口前端在 QQ音乐(1)场景使用，相较通用日榜接口额外返回音乐指数 score，示例：1",
        "chart_id": CHART_ID,
        "chart_date": CHART_DATE,
    },
    "changed": True,
    "notes": "补全 chart_id 取值来源、chart_date 时效性，并说明 QQ 场景与音乐指数 score 差异"
})

tools.append({
    "id": 622, "path": "/center-data/backend/plat-chart/query-qq-chart-detail-by-weekly",
    "param_desc": {
        "plat_id": "音乐平台 ID，必填，正整数；本接口前端在 QQ音乐(1)场景使用，相较通用周榜接口额外返回音乐指数 score（取该周最高值），示例：1",
        "chart_id": CHART_ID,
        "week_num": WEEK_NUM,
    },
    "changed": True,
    "notes": "补全 week_num 格式、周起点定义，并说明 QQ 场景与音乐指数 score 差异"
})

out = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\param_desc_draft\task_28_result.json"
with open(out, "w", encoding="utf-8") as f:
    json.dump(tools, f, ensure_ascii=False, indent=2)
print("task_28: %d tools written" % len(tools))
