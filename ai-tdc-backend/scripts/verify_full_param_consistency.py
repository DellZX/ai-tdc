# -*- coding: utf-8 -*-
r"""
verify_full_param_consistency.py

全量（非抽查）校验：backend_api_description_update.sql 里每一条 UPDATE 的 description
与 center-data / ai-tdc 源码解析出的真实参数名做双向比对。

  正向（编造检查）：描述参数段里出现的每个标识符，必须能在源码参数名
                    （含 @RequestBody 嵌套字段叶子名）或白名单/源码默认值里找到；
  反向（遗漏检查）：源码每个顶层参数名（query/path/body 顶层字段）必须出现在描述里，
                    截断条目允许缺失"截断丢弃段"里的参数。

只读校验，不改任何文件；输出 output\full_param_verify_report.csv。
"""

import csv
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import generate_backend_api_param_desc as gen  # 复用源码解析逻辑，保证口径一致

OUT_DIR = os.path.join(HERE, "output")
DRAFT_CSV = os.path.join(OUT_DIR, "backend_api_description_draft.csv")
SQL_PATH = os.path.join(OUT_DIR, "backend_api_description_update.sql")
TRUNC_CSV = os.path.join(OUT_DIR, "truncation_report.csv")
REPORT_CSV = os.path.join(OUT_DIR, "full_param_verify_report.csv")

SRC_ROOTS = [
    r"e:\workSpace\trae-solo\refact\center-data\src\main\java",
    r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\src\main\java",
]

# 描述参数段里合法的非参数标识符（类型/格式说明、简写、@RequestBody 形参名等）
WHITELIST = {
    # 日期格式碎片（yyyy-MM-dd HH:mm:ss 被连字符/冒号切开；统一小写比对）
    "yyyy", "mm", "dd", "hh", "ss",
    # 通用缩写
    "id", "ids", "sp", "cp", "dmh", "plat", "rag", "sse", "bi", "api", "n",
    # @RequestBody 形参名（组标签，如 "req: videoId,..."）
    "req", "param", "request", "body",
    # 成对简写：query_date_start/end、change_rate_min/max、排序方向
    "start", "end", "min", "max", "desc", "asc",
    # 布尔取值
    "true", "false",
}

IDENT_TOKEN_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*")
# 参数名位置：冒号左侧的标识符（含逗号列表），如 "a,b,c: 说明" 里的 a/b/c。
# 冒号右侧是说明文字（类型/取值/注释），其中出现的单词不视为参数名
NAME_POS_RE = re.compile(r"([A-Za-z_][\w.]*(?:\s*,\s*[A-Za-z_][\w.]*)*)\s*:")
SQL_ROW_RE = re.compile(r"UPDATE backend_api SET description = '(.*?)' WHERE id = (\d+);", re.S)


def extract_endpoint_param_names(path, simple_index, fqcn_index):
    """解析单个 Controller 文件，返回 {(full_path, method): 参数名集合}。

    参数名集合含三类信息：
      top:    顶层参数名（@RequestParam 对外名 / @PathVariable / body 顶层字段名）
      leaves: 嵌套字段名（含 a.b 全路径与每一段叶子名），供编造检查用
      defaults: 源码里出现的 defaultValue / 格式串碎片，允许出现在描述里
    """
    src = gen.read_text(path)
    imports = {}
    for im in gen.IMPORT_RE.finditer(src):
        imports.setdefault(im.group(1).split(".")[-1], im.group(1))
    pkg_m = gen.PACKAGE_RE.search(src[:2000])
    resolve = gen.make_resolver(imports, simple_index, fqcn_index,
                                pkg=pkg_m.group(1) if pkg_m else None)

    class_decl = re.search(r"\b(?:class|interface)\s+\w+", src)
    class_pos = class_decl.start() if class_decl else 0
    class_prefix = ""
    for m in gen.REQUEST_MAPPING_RE.finditer(src):
        if m.start() < class_pos:
            class_prefix = gen.find_string_arg(m.group(2) or "") or ""

    method_level_rm = [m for m in gen.REQUEST_MAPPING_RE.finditer(src) if m.start() >= class_pos]
    mappings = list(gen.MAPPING_ANN_RE.finditer(src)) + list(method_level_rm)

    result = {}
    for m in mappings:
        try:
            if m.re is gen.MAPPING_ANN_RE:
                http_method = m.group(1).upper()
                args = m.group(3) or ""
                m_path = gen.find_string_arg(args) or ""
                ann_end = m.end()
            else:
                args = m.group(2) or ""
                mm = re.search(r"RequestMethod\.(\w+)", args)
                if not mm:
                    continue
                http_method = mm.group(1).upper()
                m_path = gen.find_string_arg(args) or ""
                ann_end = m.end()

            if src[ann_end:ann_end + 1] == "(":
                inner, close = gen.scan_balanced(src, ann_end)
                m_path = gen.find_string_arg(inner) or m_path
                ann_end = close + 1

            paren = src.find("(", ann_end)
            if paren == -1:
                continue
            params_text, _ = gen.scan_balanced(src, paren)

            top, leaves, defaults = set(), set(), set()
            for chunk in gen.split_top_level(params_text):
                anns, rest = gen.build_ann_index(chunk)
                tokens = rest.split()
                if len(tokens) < 2:
                    continue
                var_name = tokens[-1]
                type_text = " ".join(tokens[:-1])
                stype = gen.simple_type(type_text)

                # 收集注解参数里的 defaultValue / pattern 碎片，作为描述中的合法词
                for ann_name, ann_arg in anns:
                    if not ann_arg:
                        continue
                    for dv in re.finditer(r'"([^"]*)"', ann_arg):
                        for frag in re.split(r"[^A-Za-z0-9_.]+", dv.group(1)):
                            if frag:
                                defaults.add(frag)

                if gen.ann_lookup(anns, "RequestParam") is not None:
                    top.add(gen.get_query_name(anns, var_name))
                elif gen.ann_lookup(anns, "PathVariable") is not None:
                    pv_arg = gen.ann_lookup(anns, "PathVariable") or ""
                    m2 = re.search(r'\bname\s*=\s*"([^"]*)"', pv_arg)
                    top.add(m2.group(1) if m2 else (gen.find_string_arg(pv_arg) or var_name))
                elif gen.ann_lookup(anns, "RequestBody") is not None:
                    # 形参名会被生成脚本用作描述里的组标签（如 "addParam: name: ..."），属合法词
                    defaults.add(var_name)
                    cls = gen.simple_type(type_text)
                    cls_path = resolve(cls)
                    if cls_path:
                        for item in gen.parse_param_class_fields(cls_path, resolve, fqcn_index, 0):
                            name = item.split(":", 1)[0].strip()
                            name = re.sub(r"\(必填\)$", "", name).strip()
                            leaves.add(name)
                            for part in name.split("."):
                                leaves.add(part)
                            if "." not in name:
                                top.add(name)
                elif gen.ann_lookup(anns, "RequestPart") is not None:
                    top.add(gen.get_query_name(anns, var_name))
                elif gen.ann_lookup(anns, "RequestHeader") is not None:
                    qname = gen.get_query_name(anns, var_name)
                    if qname not in gen.SKIP_HEADER_NAMES:
                        top.add(qname)
                elif stype in gen.SKIP_PARAM_TYPES:
                    continue

            full_path = gen.join_path(class_prefix, m_path)
            result[(full_path, http_method)] = {"top": top, "leaves": leaves, "defaults": defaults}
        except Exception:
            continue
    return result


def build_endpoint_index():
    """扫描全部源码，返回路径索引与通配索引（与生成脚本的匹配口径一致）。"""
    simple_index, fqcn_index = gen.build_class_index(SRC_ROOTS, open(os.devnull, "w"))
    by_raw, by_norm, wild_entries = {}, {}, []
    for root in SRC_ROOTS:
        for dirpath, _, filenames in os.walk(root):
            for fn in filenames:
                if not fn.endswith("Controller.java"):
                    continue
                for key, info in extract_endpoint_param_names(
                        os.path.join(dirpath, fn), simple_index, fqcn_index).items():
                    info["method"] = key[1]
                    by_raw.setdefault(key, info)
                    norm_key = (gen.norm_path(key[0]), key[1])
                    by_norm.setdefault(norm_key, info)
                    if "*" in norm_key[0]:
                        wild_entries.append((norm_key[0].strip("/").split("/"), info))
    return by_raw, by_norm, wild_entries


def load_sql_descriptions():
    """解析 UPDATE SQL，返回 {id: description}（还原 '' 转义）。"""
    with open(SQL_PATH, "r", encoding="utf-8") as f:
        content = f.read()
    result = {}
    for m in SQL_ROW_RE.finditer(content):
        result[int(m.group(2))] = m.group(1).replace("''", "'")
    return result


def load_patterns():
    """从草稿 CSV 取 id → (pattern, method)。"""
    result = {}
    with open(DRAFT_CSV, "r", encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            result[int(row["id"])] = (row["pattern"],
                                      gen.METHOD_BY_ID.get(int(row["http_method_id"]), "UNKNOWN"))
    return result


def load_truncation_allowed():
    """截断报告：id → 允许缺失的参数名集合（从丢弃段提取标识符）。"""
    allowed = {}
    if not os.path.exists(TRUNC_CSV):
        return allowed
    with open(TRUNC_CSV, "r", encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            names = set()
            for seg in (row.get("丢弃参数段") or "").split("|"):
                for tok in IDENT_TOKEN_RE.findall(seg):
                    names.add(tok.split(".")[-1])
                    names.add(tok)
            allowed[int(row["id"])] = names
    return allowed


def token_valid(tok, top, leaves, defaults):
    """编造检查：单个标识符是否合法（参数名/叶子名/默认值/白名单）。"""
    low = tok.lower()
    if low in WHITELIST:
        return True
    parts = tok.split(".")
    if tok in top or tok in leaves or tok in defaults:
        return True
    # a.b 全路径不在 leaves 时，逐段检查（如 artistHeader.name）
    if all(p in top or p in leaves or p in defaults or p.lower() in WHITELIST for p in parts):
        return True
    return False


def omission_ok(name, desc_low):
    """遗漏检查：允许 query_date_start/end、change_rate_min/max、
    queryDateStart/End（camelCase）等成对简写，以及
    "指标名+Start/End 成对（publishDate,…）" 的区间组合简写。"""
    low = name.lower()
    if low in desc_low:
        return True
    # snake_case / camelCase 的 _start/_end/_min/_max 成对简写
    for suffix, pair in (("_end", "start"), ("_start", "end"),
                         ("_max", "min"), ("_min", "max")):
        if low.endswith(suffix):
            base = re.escape(low[:-len(suffix)])
            if re.search(base + "_(" + pair + "|" + _flip(pair) + ")", desc_low):
                return True
    for suffix, pair in (("end", "Start"), ("start", "End"),
                         ("max", "Min"), ("min", "Max")):
        if name.endswith(suffix) and not name.endswith("_" + suffix):
            base = name[:-len(suffix)]
            if re.search(re.escape(base) + "(" + pair + "|" + _flip(pair) + ")", desc_low):
                return True
    # 区间组合简写：desc 里有 "Start/End" 说明且包含参数基名（publishDateStart → publishDate）
    for suffix in ("start", "end", "ratestart", "rateend", "qoqstart", "qoqend",
                   "wqoqstart", "wqoqend"):
        if low.endswith(suffix):
            base = low[:-len(suffix)]
            if base and base in desc_low and "start/end" in desc_low:
                return True
    return False


def _flip(word):
    """start↔end / min↔max 互换。"""
    return {"start": "end", "end": "start", "min": "max", "max": "min",
            "Start": "End", "End": "Start", "Min": "Max", "Max": "Min"}[word]


def wildcard_match(wild_entries, pattern, method):
    """库中具体路径与源码含 * 段的归一化路径逐段匹配（* 恰好匹配一段）。"""
    segs = [s for s in pattern.strip("/").split("/") if s]
    for wsegs, info in wild_entries:
        if (len(wsegs) == len(segs)
                and all(w == "*" or w == s for w, s in zip(wsegs, segs))
                and info.get("method") == method):
            return info
    return None


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    print("扫描源码（全量 %d 个根目录）..." % len(SRC_ROOTS))
    by_raw, by_norm, wild_entries = build_endpoint_index()
    print("源码端点索引构建完成")

    descriptions = load_sql_descriptions()
    patterns = load_patterns()
    trunc_allowed = load_truncation_allowed()
    print("SQL 中 UPDATE 条数: %d" % len(descriptions))

    rows = []
    n_pass = n_fabricated = n_missing = 0
    for rid in sorted(descriptions):
        desc = descriptions[rid]
        pattern, method = patterns.get(rid, ("", ""))
        ep = (by_raw.get((pattern, method))
              or by_norm.get((gen.norm_path(pattern), method))
              or wildcard_match(wild_entries, pattern, method))

        if ep is None:
            rows.append((rid, pattern, "未匹配端点", "", "",
                         len(desc), "源码中未找到对应端点，需人工核对"))
            n_missing += 1
            continue

        top, leaves, defaults = ep["top"], ep["leaves"], ep["defaults"]
        param_section = desc.split("参数：", 1)[1] if "参数：" in desc else desc
        desc_low = param_section.lower()

        # ---- 正向：编造检查（只检查冒号左侧"参数名位置"的标识符） ----
        fabricated = []
        for seg in param_section.split(";"):
            for group in NAME_POS_RE.findall(seg):
                for tok in IDENT_TOKEN_RE.findall(group):
                    if not token_valid(tok, top, leaves, defaults):
                        fabricated.append(tok)

        # ---- 反向：遗漏检查（顶层参数） ----
        allowed_missing = trunc_allowed.get(rid, set())
        # page_num/page_size 为大模型常识参数，与截断口径一致（此前 20 条截断仅丢分页参数），
        # 在 255 字符极限下允许省略
        missing = []
        for name in sorted(top):
            if name.lower() in ("page_num", "page_size", "pagenum", "pagesize"):
                continue
            if not omission_ok(name, desc_low) and name not in allowed_missing:
                missing.append(name)

        if fabricated:
            result, detail = "编造", ",".join(sorted(set(fabricated)))
            n_fabricated += 1
        elif missing:
            result, detail = "遗漏", ",".join(missing)
            n_missing += 1
        else:
            result, detail = "通过", ""
            n_pass += 1
        rows.append((rid, pattern, result, ",".join(sorted(set(fabricated))),
                     ",".join(missing), len(desc), detail))

    with open(REPORT_CSV, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["id", "pattern", "检查结果", "编造参数", "遗漏参数", "描述长度", "备注"])
        w.writerows(rows)

    print("\n===== 全量校验结果（共 %d 条，逐条比对，非抽查）=====" % len(rows))
    print("通过: %d" % n_pass)
    print("编造(描述里有源码没有的参数名): %d" % n_fabricated)
    print("遗漏(源码参数未出现在描述且非截断丢弃): %d" % n_missing)
    over_len = [r for r in rows if r[5] > 255]
    print("超 255 字符: %d" % len(over_len))
    print("输出: %s" % REPORT_CSV)

    bad = [r for r in rows if r[2] in ("编造", "遗漏", "未匹配端点")]
    if bad:
        print("\n问题明细（前 30 条）:")
        for r in bad[:30]:
            print("  id=%s [%s] %s 编造=[%s] 遗漏=[%s]" % (r[0], r[2], r[1], r[3], r[4]))


if __name__ == "__main__":
    main()
