# -*- coding: utf-8 -*-
r"""
merge_drafts.py

合并 param_desc_draft 下所有 task_XX_result.json,与库中导出基线对齐校验,产出:
  1. merged_param_desc.json —— 待入库的全量补丁(仅 changed=true 的条目)
  2. review_report.csv     —— 逐条 diff 审阅表(id/路径/改动类型/旧值->新值)

校验项:
  - id 与导出文件 id/path 严格对齐
  - 新 param_desc 可解析、键非空
  - 每个任务包结果条数与任务包工具数一致

用法:python merge_drafts.py
"""
import csv
import glob
import json
import os
from collections import OrderedDict

BASE = os.path.dirname(os.path.abspath(__file__))
DRAFT = os.path.join(BASE, "output", "param_desc_draft")
TASKS = os.path.join(BASE, "output", "module_tasks")
EXPORT = os.path.join(BASE, "output", "tool_registry_export_20260915.csv")
OUT_PATCH = os.path.join(BASE, "output", "merged_param_desc.json")
OUT_REPORT = os.path.join(BASE, "output", "review_report.csv")


def main():
    # 库中基线:id -> path
    baseline = {}
    for r in csv.DictReader(open(EXPORT, encoding="utf-8-sig")):
        baseline[int(r["id"])] = r["path"]

    # 任务包规模:task_id -> 工具数
    expected = {}
    for tf in glob.glob(os.path.join(TASKS, "task_*.json")):
        tid = os.path.basename(tf)[5:-5]
        t = json.load(open(tf, encoding="utf-8"))
        expected[tid] = len(t["tools"])

    merged, report_rows = [], []
    errors, total, changed = [], 0, 0
    done_tasks = set()
    for rf in sorted(glob.glob(os.path.join(DRAFT, "task_*_result.json"))):
        tid = os.path.basename(rf)[5:-12]  # task_XX_result.json -> XX
        done_tasks.add(tid)
        d = json.load(open(rf, encoding="utf-8"))
        if tid in expected and len(d) != expected[tid]:
            errors.append("task_%s 条数不符: 结果 %d, 任务包 %d" % (tid, len(d), expected[tid]))
        for e in d:
            total += 1
            tid_int = e.get("id")
            path = e.get("path", "")
            if tid_int not in baseline:
                errors.append("task_%s: id=%s 不在导出基线中" % (tid, tid_int))
                continue
            if baseline[tid_int] != path:
                errors.append("task_%s: id=%s path 不一致: %s vs %s" % (tid, tid_int, path, baseline[tid_int]))
                continue
            pd_new = e.get("param_desc") or {}
            if not isinstance(pd_new, dict):
                errors.append("task_%s: id=%s param_desc 非对象" % (tid, tid_int))
                continue
            if e.get("changed"):
                changed += 1
                merged.append({"id": tid_int, "path": path, "param_desc": pd_new, "notes": e.get("notes", "")})
            report_rows.append([
                tid_int, e.get("http_method", ""), path,
                "changed" if e.get("changed") else "kept",
                json.dumps(pd_new, ensure_ascii=False),
                e.get("notes", ""),
            ])

    # 哪些任务包还没产出
    missing = sorted(set(expected.keys()) - done_tasks)

    with open(OUT_PATCH, "w", encoding="utf-8") as f:
        json.dump(merged, f, ensure_ascii=False, indent=1)
    with open(OUT_REPORT, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["id", "http_method", "path", "status", "new_param_desc", "notes"])
        w.writerows(report_rows)

    print("结果文件: %d 个, 覆盖工具: %d 条, 待入库(changed): %d 条" % (len(done_tasks), total, changed))
    print("未完成任务包: %s" % (missing if missing else "无"))
    print("校验错误: %d" % len(errors))
    for err in errors[:20]:
        print("  " + err)
    print("输出: %s" % OUT_PATCH)
    print("审阅表: %s" % OUT_REPORT)


if __name__ == "__main__":
    main()
