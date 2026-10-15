# -*- coding: utf-8 -*-
r"""
build_tasks.py

把匹配成功的工具按业务模块（path 第 4 段）分组，合并成均衡任务包：
  - 同一 Controller 的工具不跨包（共享源码上下文）
  - 单包目标 30~45 条，超出按 Controller 边界切分
输出：scripts/output/module_tasks/task_00.json ...

用法：python build_tasks.py
"""
import json
import os
from collections import OrderedDict

BASE = os.path.dirname(os.path.abspath(__file__))
MATCH = os.path.join(BASE, "output", "tool_match_result.json")
OUT_DIR = os.path.join(BASE, "output", "module_tasks")
MIN_SIZE, MAX_SIZE = 20, 48


def module_of(path):
    segs = [s for s in path.split("/") if s]
    # /center-data/backend/<module>/... 或 /center-data/<module>/...
    if len(segs) >= 3 and segs[0] == "center-data" and segs[1] == "backend":
        return segs[2]
    return "/".join(segs[:2]) if len(segs) >= 2 else path


def main():
    data = json.load(open(MATCH, encoding="utf-8"))
    matched = [e for e in data if e["match"]]

    # module -> controller -> tools
    by_module = {}
    for e in matched:
        m = module_of(e["path"])
        by_module.setdefault(m, OrderedDict()).setdefault(
            e["match"]["file"], []).append(e)

    tasks = []
    for m in sorted(by_module.keys()):
        ctrls = by_module[m]
        cur, cur_size = {"module": m, "controllers": [], "tools": []}, 0
        for f in sorted(ctrls.keys()):
            items = sorted(ctrls[f], key=lambda x: (x["http_method"], x["path"]))
            # 包已超过 MIN 且再加会超 MAX -> 开新包
            if cur_size and cur_size + len(items) > MAX_SIZE:
                tasks.append(cur)
                cur, cur_size = {"module": m, "controllers": [], "tools": []}, 0
            cur["controllers"].append(f)
            cur["tools"].extend(items)
            cur_size += len(items)
        if cur_size:
            tasks.append(cur)

    os.makedirs(OUT_DIR, exist_ok=True)
    for old in os.listdir(OUT_DIR):
        if old.endswith(".json"):
            os.remove(os.path.join(OUT_DIR, old))
    for i, t in enumerate(tasks):
        with open(os.path.join(OUT_DIR, "task_%02d.json" % i), "w", encoding="utf-8") as f:
            json.dump(t, f, ensure_ascii=False, indent=1)

    total = sum(len(t["tools"]) for t in tasks)
    print("匹配工具: %d, 任务包数: %d" % (total, len(tasks)))
    for i, t in enumerate(tasks):
        print("  task_%02d  %-30s tools=%2d ctrls=%d" % (
            i, t["module"], len(t["tools"]), len(t["controllers"])))


if __name__ == "__main__":
    main()
