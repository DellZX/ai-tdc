# -*- coding: utf-8 -*-
r"""
match_tools.py

把 tool_registry_export CSV 的 672 条工具与 controller_path_map.json 匹配：
  - path 去 /center-data 前缀后逐字匹配（含 {param} 占位符）
  - {name} 占位符归一化：工具 path 与 controller path 都支持 {xxx}
输出：scripts/output/tool_match_result.json
  {id, tool_name, http_method, path, param_desc, match: {file, loc} | null}

用法：python match_tools.py
"""
import csv
import json
import os

BASE = os.path.dirname(os.path.abspath(__file__))
EXPORT = os.path.join(BASE, "output", "tool_registry_export_20260915.csv")
PATHMAP = os.path.join(BASE, "output", "controller_path_map.json")
OUT_FILE = os.path.join(BASE, "output", "tool_match_result.json")


def norm_path(p):
    """去掉 /center-data 前缀、归一化 {name} 与 * 占位符为 {}"""
    if p.startswith("/center-data"):
        p = p[len("/center-data"):]
    parts = []
    for seg in p.split("/"):
        if not seg:
            continue
        if (seg.startswith("{") and seg.endswith("}")) or seg == "*" or seg == "**":
            seg = "{}"
        parts.append(seg)
    return "/" + "/".join(parts)


def wildcard_match(tool_path, ctrl_path):
    """二轮通配匹配：Controller 的 {} 段可匹配任意工具段"""
    t, c = norm_path(tool_path), norm_path(ctrl_path)
    if t == c:
        return True
    ts, cs = t.split("/"), c.split("/")
    if len(ts) != len(cs):
        return False
    for a, b in zip(ts, cs):
        if b != "{}" and a != b:
            return False
    return True


def main():
    with open(PATHMAP, encoding="utf-8") as f:
        path_map = json.load(f)
    # 索引1：精确匹配；索引2：按 (method, ctrl_path) 建表供二轮通配
    index = {}
    by_method = {}
    for e in path_map:
        key = (e["method"], norm_path(e["path"]))
        index[key] = {"file": e["file"], "loc": e["loc"]}
        by_method.setdefault(e["method"], []).append(e)

    rows = list(csv.DictReader(open(EXPORT, encoding="utf-8-sig")))
    result, matched, unmatched = [], 0, []
    for r in rows:
        m = index.get((r["http_method"].upper(), norm_path(r["path"])))
        if m is None:
            # 二轮：Controller {} 段可匹配任意段（如 {kind} 展开的 host/site）
            method = r["http_method"].upper()
            tp = norm_path(r["path"])
            for e in by_method.get(method, []):
                if wildcard_match(tp, e["path"]):
                    m = {"file": e["file"], "loc": e["loc"]}
                    break
        entry = {
            "id": int(r["id"]),
            "tool_name": r["tool_name"],
            "http_method": r["http_method"],
            "path": r["path"],
            "description": r["description"],
            "param_desc": r["param_desc"],
            "match": m,
        }
        result.append(entry)
        if m:
            matched += 1
        else:
            unmatched.append(entry)

    with open(OUT_FILE, "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=1)

    print("工具总数: %d, 匹配: %d, 未匹配: %d" % (len(result), matched, len(unmatched)))
    print("输出: %s" % OUT_FILE)
    print()
    print("== 未匹配样本（前 15）==")
    for e in unmatched[:15]:
        print("%-6s %-6s %s" % (e["id"], e["http_method"], e["path"]))


if __name__ == "__main__":
    main()
