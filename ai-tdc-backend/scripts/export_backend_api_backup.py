# -*- coding: utf-8 -*-
r"""
export_backend_api_backup.py

导出 center_data.backend_api 全量数据为 CSV，用于 description 更新前的回滚备份。
只读操作，不写库。

用法：
  D:\python1111\python.exe export_backend_api_backup.py
输出：
  scripts\output\backend_api_backup_20260918.csv
"""
import csv
import os

import pymysql

# 连接信息取自 ai-tdc-backend application.yml（center_data 数据源）
DB_CONFIG = {
    "host": "10.16.10.82",
    "port": 3306,
    "user": "centerdata_wr",
    "password": "REDACTED_DB_PASSWORD",
    "database": "center_data",
    "charset": "utf8mb4",
}

OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "output")
OUT_FILE = os.path.join(OUT_DIR, "backend_api_backup_20260918.csv")


def main():
    conn = pymysql.connect(**DB_CONFIG)
    try:
        with conn.cursor() as cur:
            # 只读导出全部行，按 id 排序保证可复现
            cur.execute(
                "SELECT id, pattern, http_method_id, description, created_at, updated_at "
                "FROM backend_api ORDER BY id"
            )
            rows = cur.fetchall()
    finally:
        conn.close()

    os.makedirs(OUT_DIR, exist_ok=True)
    # utf-8-sig：带 BOM，Excel 直接打开不乱码；csv.writer 自动给含逗号/引号字段加引号
    with open(OUT_FILE, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["id", "pattern", "http_method_id", "description", "created_at", "updated_at"])
        writer.writerows(rows)

    print("导出行数: %d" % len(rows))
    if rows:
        print("id 范围: %d ~ %d" % (rows[0][0], rows[-1][0]))
    print("输出文件: %s" % OUT_FILE)


if __name__ == "__main__":
    main()
