# -*- coding: utf-8 -*-
r"""
scan_controllers.py

扫描 center-data 后端全部 Controller，构建「HTTP方法 + 完整路径 -> 文件:行号」映射表。
解析规则（轻量正则，不引依赖）：
  1. 类级 @RequestMapping("/xxx") 作为路径前缀
  2. 方法级 @GetMapping/@PostMapping/@PutMapping/@DeleteMapping/@RequestMapping 的 value
  3. path 变量 {id} 等原样保留

输出：scripts/output/controller_path_map.json
用法：python scan_controllers.py
"""
import json
import os
import re

BASE = os.path.dirname(os.path.abspath(__file__))
JAVA_ROOT = os.path.normpath(os.path.join(BASE, "..", "..", "..", "center-data", "src", "main", "java", "com", "centerdata", "controller"))
OUT_FILE = os.path.join(BASE, "output", "controller_path_map.json")

CLASS_MAPPING_RE = re.compile(r'@RequestMapping\(\s*(?:"([^"]*)"|value\s*=\s*"([^"]*)"|[A-Za-z_][\w.]*)')
METHOD_RE = re.compile(r'@(Get|Post|Put|Delete|Request)Mapping\(\s*(?:"([^"]*)"|value\s*=\s*"([^"]*)"|path\s*=\s*"([^"]*)")?\s*[,)]')


def strip_prefix(p):
    """拼接并归一化路径：去重复斜杠、去尾斜杠"""
    p = "/" + "/".join(x for x in p.split("/") if x)
    return p


def scan_file(fp):
    """单个 java 文件 -> [(http_method, path)] 列表"""
    rel = os.path.relpath(fp, JAVA_ROOT)
    try:
        text = open(fp, encoding="utf-8").read()
    except Exception:
        return [], rel
    lines = text.split("\n")

    # 类级前缀：取第一个出现在 class 声明之前的 @RequestMapping
    class_prefix = ""
    class_line = 0
    for i, ln in enumerate(lines):
        if re.search(r'\b(class|interface|enum)\s+\w+', ln) and ("class " in ln or " interface " in ln):
            class_line = i
            break
    for i in range(class_line):
        m = CLASS_MAPPING_RE.search(lines[i])
        if m:
            class_prefix = m.group(1) or m.group(2) or ""
            break

    results = []
    for i, ln in enumerate(lines):
        m = METHOD_RE.search(ln.strip())
        if not m:
            continue
        kind = m.group(1)
        val = m.group(2) or m.group(3) or m.group(4) or ""
        method = {"Get": "GET", "Post": "POST", "Put": "PUT", "Delete": "DELETE"}.get(kind)
        # 方法级 @RequestMapping 需带 method = RequestMethod.GET/POST 才能识别
        if kind == "Request":
            mm = re.search(r'method\s*=\s*RequestMethod\.(\w+)', ln, re.I)
            method = mm.group(1).upper() if mm else None
        if method is None:
            continue
        full = strip_prefix(class_prefix + "/" + (val or ""))
        results.append((method, full, "%s#L%d" % (rel, i + 1), os.path.basename(fp)))
    return results, rel


def main():
    mapping = []  # [{method, path, loc, file}]
    n_files = 0
    for root, _dirs, files in os.walk(JAVA_ROOT):
        for fn in files:
            if fn.endswith(".java"):
                n_files += 1
                res, rel = scan_file(os.path.join(root, fn))
                for method, path, loc, base in res:
                    mapping.append({"method": method, "path": path, "loc": loc, "file": base})

    os.makedirs(os.path.dirname(OUT_FILE), exist_ok=True)
    with open(OUT_FILE, "w", encoding="utf-8") as f:
        json.dump(mapping, f, ensure_ascii=False, indent=1)

    print("扫描文件数: %d" % n_files)
    print("方法条目数: %d" % len(mapping))
    print("输出: %s" % OUT_FILE)


if __name__ == "__main__":
    main()
