# -*- coding: utf-8 -*-
r"""
apply_param_desc.py

将 merged_param_desc.json(524 条)批量写入 PG ai_td_tool_registry.param_desc:
  - param_desc 整体覆盖
  - source='manual'(每小时自动同步不再覆盖人工内容)
  - embedding=NULL(等待增量向量化)
逐条 UPDATE,事务提交,打印统计。执行前已确认基线备份存在:
  scripts/output/tool_registry_export_20260915.csv

用法:python apply_param_desc.py [--dry-run]
"""
import json
import os
import sys

import psycopg2
import psycopg2.extras

BASE = os.path.dirname(os.path.abspath(__file__))
PATCH = os.path.join(BASE, "output", "merged_param_desc.json")

DB_CONFIG = {
    "host": "10.10.101.17",
    "port": 5432,
    "user": "admin",
    "password": "REDACTED_PG_PASSWORD",
    "dbname": "ai_tdc",
}


def main():
    dry_run = "--dry-run" in sys.argv
    entries = json.load(open(PATCH, encoding="utf-8"))
    print("待入库: %d 条, 模式: %s" % (len(entries), "DRY-RUN" if dry_run else "正式"))

    conn = psycopg2.connect(**DB_CONFIG)
    updated, missing = 0, 0
    try:
        with conn.cursor() as cur:
            for e in entries:
                # 先确认该 id 存在,防止误报成功
                cur.execute("SELECT id FROM ai_td_tool_registry WHERE id = %s", (e["id"],))
                if cur.fetchone() is None:
                    print("  [MISS] id=%s 不存在,跳过" % e["id"])
                    missing += 1
                    continue
                if dry_run:
                    continue
                cur.execute(
                    "UPDATE ai_td_tool_registry SET param_desc = %s::jsonb, "
                    "source = 'manual', embedding = NULL, updated_at = CURRENT_TIMESTAMP "
                    "WHERE id = %s",
                    (json.dumps(e["param_desc"], ensure_ascii=False), e["id"]),
                )
                updated += cur.rowcount
        if not dry_run:
            conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()

    print("完成: 更新 %d 条, 缺失 %d 条" % (updated if not dry_run else 0, missing))
    if not dry_run:
        # 验证:统计 source=manual 且待向量的条数
        conn = psycopg2.connect(**DB_CONFIG)
        with conn.cursor() as cur:
            cur.execute(
                "SELECT COUNT(*) FROM ai_td_tool_registry "
                "WHERE source = 'manual' AND embedding IS NULL"
            )
            pending = cur.fetchone()[0]
        conn.close()
        print("当前 source=manual 且待向量化条数: %d" % pending)


if __name__ == "__main__":
    main()
