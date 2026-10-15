# -*- coding: utf-8 -*-
r"""
export_tool_registry.py

从 PG ai_tdc.ai_td_tool_registry 导出全量动态工具（只读），用于 param_desc 完善前的基线导出。

用法：
  python export_tool_registry.py
输出：
  scripts\output\tool_registry_export_20260915.csv
"""
import csv
import os

import psycopg2
import psycopg2.extras

# 连接信息取自 ai-tdc-backend application.yml（ai-tdc 数据源）
DB_CONFIG = {
    "host": "10.10.101.17",
    "port": 5432,
    "user": "admin",
    "password": "REDACTED_PG_PASSWORD",
    "dbname": "ai_tdc",
}

OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "output")
OUT_FILE = os.path.join(OUT_DIR, "tool_registry_export_20260915.csv")


def main():
    conn = psycopg2.connect(**DB_CONFIG)
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute(
                "SELECT id, api_id, tool_name, description, keywords, param_desc, "
                "status, source, http_method, path, operation_names, updated_at "
                "FROM ai_td_tool_registry ORDER BY id"
            )
            rows = cur.fetchall()
    finally:
        conn.close()

    os.makedirs(OUT_DIR, exist_ok=True)
    with open(OUT_FILE, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["id", "api_id", "tool_name", "description", "keywords",
                         "param_desc", "status", "source", "http_method", "path",
                         "operation_names", "updated_at"])
        for r in rows:
            # param_desc dict -> 原始 JSON 字符串（保持参数名原样）
            writer.writerow([
                r["id"], r["api_id"], r["tool_name"], r["description"], r["keywords"],
                r["param_desc"] if not isinstance(r["param_desc"], dict)
                else json_dumps(r["param_desc"]),
                r["status"], r["source"], r["http_method"], r["path"],
                r["operation_names"], r["updated_at"],
            ])

    print("导出行数: %d" % len(rows))
    if rows:
        print("id 范围: %s ~ %s" % (rows[0]["id"], rows[-1]["id"]))
    print("输出文件: %s" % OUT_FILE)


def json_dumps(d):
    import json
    return json.dumps(d, ensure_ascii=False)


if __name__ == "__main__":
    main()
