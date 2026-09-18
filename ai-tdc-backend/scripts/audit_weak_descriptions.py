# -*- coding: utf-8 -*-
r"""
audit_weak_descriptions.py

审查草稿 CSV，捞出"语义弱"的待更新行，供人工研读代码后重写：
  A. 参数来源=路径兜底（用途句是按路径猜的，不是代码注释）
  B. 参数说明里有占位式弱描述（如 "xxx: 参数，可选"）
  C. 用途句为空兜底（"接口"结尾的泛化句）
输出：output/weak_ids.txt（分组 id 清单）
"""
import csv
import re

DRAFT = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\backend_api_description_draft.csv"

with open(DRAFT, "r", encoding="utf-8-sig", newline="") as f:
    rows = list(csv.DictReader(f))

upd = [r for r in rows if r["处置"] == "更新（追加参数）"]
print("更新总数: %d" % len(upd))

# 参数说明参考列（列名含括号，直接取）
PARAM_COL = [c for c in upd[0].keys() if c.startswith("生成param_desc")][0]

WEAK_PARAM_RE = re.compile(r": 参数([，,;；]|$)|: 参数$")
groups = {"A_路径兜底": [], "B_弱参数说明": [], "C_泛化用途": []}
for r in upd:
    rid = r["id"]
    if r["参数来源"] == "路径兜底":
        groups["A_路径兜底"].append(rid)
    if WEAK_PARAM_RE.search(r[PARAM_COL] or ""):
        groups["B_弱参数说明"].append(rid)
    if r["建议description"].rstrip("。") == "接口" or r["建议description"].startswith("后端接口"):
        groups["C_泛化用途"].append(rid)

for name, ids in groups.items():
    print("%s: %d 条 -> %s" % (name, len(ids), ",".join(ids)))
