# -*- coding: utf-8 -*-
"""查看草稿 CSV 的列结构与指定 id 行内容。"""
import csv

DRAFT = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\backend_api_description_draft.csv"

with open(DRAFT, "r", encoding="utf-8-sig", newline="") as f:
    rows = list(csv.DictReader(f))

print("COLUMNS:", list(rows[0].keys()))
print()
for r in rows:
    if r["id"] in ("2", "45", "56"):
        for k, v in r.items():
            print("  %s = %s" % (k, v))
        print("-" * 60)
