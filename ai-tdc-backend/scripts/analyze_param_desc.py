# -*- coding: utf-8 -*-
r"""
analyze_param_desc.py

统计 tool_registry_export CSV 中 param_desc 的质量分布：
- 空/缺参数
- 描述是否含可选值提示（"可选值"字样）
- 按路径前缀分组

用法：
  python analyze_param_desc.py
"""
import csv
import json
import os
from collections import Counter, defaultdict

BASE = os.path.dirname(os.path.abspath(__file__))
IN_FILE = os.path.join(BASE, "output", "tool_registry_export_20260915.csv")


def main():
    rows = list(csv.DictReader(open(IN_FILE, encoding="utf-8-sig")))
    total = len(rows)
    empty_pd, no_values, has_values, parse_err = 0, 0, 0, 0
    by_prefix = defaultdict(lambda: {"total": 0, "empty": 0, "weak": 0, "ok": 0})
    weak_samples, ok_samples = [], []

    for r in rows:
        raw = (r["param_desc"] or "").strip()
        prefix = "/".join((r["path"] or "").strip("/").split("/")[:3])
        stat = by_prefix[prefix]
        stat["total"] += 1

        if not raw or raw in ("{}", "{}"):
            empty_pd += 1
            stat["empty"] += 1
            continue
        try:
            pd = json.loads(raw)
        except Exception:
            parse_err += 1
            continue
        if not isinstance(pd, dict) or not pd:
            empty_pd += 1
            stat["empty"] += 1
            continue

        # 判定质量：是否有参数描述包含"可选值"提示
        has_opt = any("可选值" in (str(v)) for v in pd.values())
        if has_opt:
            has_values += 1
            stat["ok"] += 1
            if len(ok_samples) < 3:
                ok_samples.append((r["id"], r["path"]))
        else:
            no_values += 1
            stat["weak"] += 1
            if len(weak_samples) < 8:
                weak_samples.append((r["id"], r["tool_name"], raw[:150]))

    print("总计: %d 条" % total)
    print("param_desc 空/{}: %d" % empty_pd)
    print("解析失败: %d" % parse_err)
    print("有可选值提示(强): %d" % has_values)
    print("无可选值提示(弱): %d" % no_values)
    print()
    print("== 按路径前缀(前3段) ==")
    for p, s in sorted(by_prefix.items(), key=lambda x: -x[1]["total"]):
        print("%-70s total=%4d empty=%4d weak=%4d ok=%d" % (p, s["total"], s["empty"], s["weak"], s["ok"]))
    print()
    print("== 弱描述样例 ==")
    for sid, name, raw in weak_samples:
        print("[%s] %s\n    %s" % (sid, name, raw))


if __name__ == "__main__":
    main()
