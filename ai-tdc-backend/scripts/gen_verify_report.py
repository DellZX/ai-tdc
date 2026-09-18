# -*- coding: utf-8 -*-
r"""
gen_verify_report.py

生成人工核对报告：把每条待更新行与其源码方法并排，供逐条对照。
输出 verify_report.csv，列：
  id / pattern / method / controller(文件名) / 方法签名(源码原文) / 方法注释(javadoc首行)
  / 生成的参数说明 / 用的参数来源标记
报告按 controller 分组排序，方便分批研读。
"""
import csv
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# 复用主脚本的扫描器（保持解析逻辑一致）
import generate_backend_api_param_desc as g

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
DRAFT = os.path.join(SCRIPT_DIR, "output", "backend_api_description_draft.csv")
OUT = os.path.join(SCRIPT_DIR, "output", "verify_report.csv")

ROOTS = [
    r"E:\workSpace\trae-solo\refact\center-data\src\main\java",
    r"E:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\src\main\java",
]


def main():
    error_log = []
    endpoints = g.scan_sources(ROOTS, error_log)
    by_key = {}
    wild_entries = []
    for e in endpoints:
        key = (g.norm_path(e["full_path"]), e["http_method"])
        by_key.setdefault(key, e)
        if "*" in key[0]:
            wild_entries.append((key[0].strip("/").split("/"), e))

    # basename -> 完整路径（读源码用）
    file_map = {}
    for root in ROOTS:
        for dirpath, _, filenames in os.walk(root):
            for fn in filenames:
                if fn.endswith(".java"):
                    file_map.setdefault(fn, os.path.join(dirpath, fn))

    with open(DRAFT, "r", encoding="utf-8-sig", newline="") as f:
        rows = [r for r in csv.DictReader(f) if r["处置"] == "更新（追加参数）"]

    out_rows = []
    for r in rows:
        key = (g.norm_path(r["pattern"]), "GET" if r["http_method_id"] == "1" else
               ("POST" if r["http_method_id"] == "3" else
                ("PUT" if r["http_method_id"] == "4" else
                 ("DELETE" if r["http_method_id"] == "6" else "GET"))))
        ep = by_key.get(key) or g.wildcard_lookup(wild_entries, r["pattern"], key[1])
        if ep is None:
            continue
        src = g.read_text(file_map.get(ep["source_file"], ""))
        # 定位方法：按方法名 + 参数括号平衡截取签名原文
        signature, javadoc = "", ""
        m = re.search(r"\b%s\s*\(" % re.escape(ep["method_name"]), src)
        if m:
            body, _ = g.scan_balanced(src, m.end() - 1)
            line_start = src.rfind("\n", 0, m.start()) + 1
            signature = src[line_start:m.end() + 1 + len(body) + 1]
            signature = re.sub(r"\s+", " ", signature).strip()
            before = src[max(0, m.start() - 3000):m.start()]
            jds = list(g.JAVADOC_RE.finditer(before))
            if jds:
                last = jds[-1]
                gap = before[last.end():]
                if all(l.strip().startswith("@") or not l.strip() for l in gap.splitlines()):
                    javadoc = g.summarize_javadoc(last.group(1))[:200]
        out_rows.append({
            "id": r["id"],
            "pattern": r["pattern"],
            "http_method": ep["http_method"],
            "controller": ep["source_file"],
            "方法注释": javadoc,
            "方法签名": signature,
            "生成的参数说明": r["生成param_desc(参考)"],
        })

    out_rows.sort(key=lambda x: (x["controller"], int(x["id"])))
    with open(OUT, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["id", "pattern", "http_method", "controller", "方法注释", "方法签名", "生成的参数说明"])
        w.writeheader()
        w.writerows(out_rows)

    # 控制器分布统计
    from collections import Counter
    cnt = Counter(r["controller"] for r in out_rows)
    print("报告行数: %d，涉及 Controller %d 个" % (len(out_rows), len(cnt)))
    for name, n in cnt.most_common():
        print("  %-50s %d" % (name, n))
    print("输出:", OUT)


if __name__ == "__main__":
    main()
