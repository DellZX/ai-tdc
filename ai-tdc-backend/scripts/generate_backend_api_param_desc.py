# -*- coding: utf-8 -*-
r"""
generate_backend_api_param_desc.py

为 ai-tdc 动态工具链补参数元数据：
  功能A(默认模式)：递归扫描 center-data 的 *Controller.java，解析每个端点的
                   完整路径 / HTTP 方法 / 参数清单，按规则生成 param_desc 草稿。
  功能B(--match)  ：与 backend_api 表导出 CSV(id,pattern,http_method_id,description)
                   对齐，输出供人工审查的草稿 CSV 和 UPDATE SQL 草稿。
                   注意：脚本绝不连接数据库，绝不执行 UPDATE，仅生成本地草稿文件。

用法(Windows PowerShell)：
  # 功能A：扫描 center-data，生成 endpoints_param_desc.csv
  D:\python1111\python.exe generate_backend_api_param_desc.py

  # 功能B：与 backend_api 导出 CSV 对齐（可多次 --source 同时扫两个项目的源码）
  D:\python1111\python.exe generate_backend_api_param_desc.py --match output\backend_api_current.csv `
      --source E:\workSpace\trae-solo\refact\center-data\src\main\java `
      --source E:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\src\main\java

仅使用 Python 标准库；解析失败的单个文件记录到 output\parse_errors.log，不中断整体。
"""

import argparse
import csv
import os
import re
import sys
import traceback

# ---------------------------------------------------------------------------
# 常量
# ---------------------------------------------------------------------------

# backend_api.http_method_id 语义（取自列注释：1:GET;2:HEAD;3:POST;4:PUT;5:PATCH;6:DELETE;7:OPTIONS）
METHOD_BY_ID = {1: "GET", 2: "HEAD", 3: "POST", 4: "PUT", 5: "PATCH", 6: "DELETE", 7: "OPTIONS"}

# param_desc / suggested_description 输出长度上限（防止单条过长影响工具描述注入）
MAX_PARAM_DESC_LEN = 2000
MAX_SUGGEST_LEN = 500
# backend_api.description 为 varchar(255)（按字符计），合并描述不能超
MAX_DB_DESC_LEN = 255

# 未加注解且无需对外描述的框架注入类型（HttpServletResponse 等）
SKIP_PARAM_TYPES = {
    "HttpServletRequest", "HttpServletResponse", "Authentication", "Principal",
    "Model", "BindingResult", "Errors", "OutputStream", "Writer", "InputStream",
}

# @RequestParam 参数名语义推断规则（只做保守、通用的推断，禁止编造业务含义）
# 注意：具体规则必须放在通用 _id/_ids 规则之前，循环按顺序首中即停
NAME_SEMANTIC_RULES = [
    (re.compile(r"^page_num$", re.I), "页码，从1开始"),
    (re.compile(r"^page_size$", re.I), "每页条数"),
    (re.compile(r"^keyword$", re.I), "关键词，模糊匹配"),
    (re.compile(r"^plat_id$", re.I), "平台编号（Plat枚举值）"),
    (re.compile(r"^platform_id$", re.I), "平台编号"),
    (re.compile(r"^year$", re.I), "年份"),
    (re.compile(r"year_mth$", re.I), "年月，yyyy-MM"),
    (re.compile(r"^track_name$|^song_name$", re.I), "歌曲名，模糊匹配"),
    (re.compile(r"^asset_id$", re.I), "曲目资产ID"),
    (re.compile(r"^dept_id$", re.I), "部门ID"),
    (re.compile(r"^tme_id$|^third_id$", re.I), "第三方平台歌曲/艺人ID"),
    (re.compile(r"^cp_id$", re.I), "CP编号"),
    (re.compile(r"^sub_cp_id", re.I), "子CP编号"),
    (re.compile(r"^sp_id", re.I), "渠道SP编号"),
    (re.compile(r"^src$", re.I), "数据来源编号"),
    (re.compile(r"^idx$", re.I), "明细序号（第几条记录）"),
    (re.compile(r"_ids$", re.I), "ID数组"),
    (re.compile(r"_id$", re.I), "ID"),
    (re.compile(r"_start$", re.I), "起始"),
    (re.compile(r"^(start|begin)_", re.I), "起始"),
    (re.compile(r"^end_", re.I), "结束"),
    (re.compile(r"_end$", re.I), "结束"),
]

# 分页参数的默认值是模型常识，不追加"，默认x"（压缩文案长度）
PAGING_PARAM_NAMES = {"page_num", "page_size"}

# 手工精简描述覆盖表：参数过多、机械压缩仍超 255 的接口，按"保业务参数、同类型并组"人工撰写。
# key 为 backend_api.id；值为完整 description（含用途句）。写入时校验长度 ≤ MAX_DB_DESC_LEN。
# 参数事实均来自对应 Controller/Param 源码（见 verify_report.csv），仅措辞压缩、未增删语义。
OVERRIDE_DESC = {
    158: "Apple Music搜索。参数：search_type,search_value; 专辑: album_id,album_name_keyword,album_artist_keyword,album_upc; artist_id,album_tracks_album_id; track_id,track_name_keyword,track_album_keyword,track_artist_keyword,track_isrc; limit,task_type,country,page: 默认",
    162: "抖音监控-添加监控。参数：req: videoId,title,authorName,publishTime,description: 字符串; duration,ownerId,currentOwnerId,notifyType,notifyTimeType: 整数; incrementThresholds,totalThresholds: 阈值对象; monitorBeginTime,monitorEndTime: 字符串; like,comment,collect,share,bgm: 整数",
    165: "抖音监控-更新视频。参数：req: videoId,title,authorName,publishTime,description: 字符串; duration,ownerId,currentOwnerId,notifyType,notifyTimeType: 整数; incrementThresholds,totalThresholds: 阈值对象; monitorBeginTime,monitorEndTime: 字符串; like,comment,collect,share,bgm: 整数",
    191: "网易比对-曲目数据。参数：page_num,page_size: 分页; start_date,end_date: yyyy-MM-dd; track_name,album_name,artist_name,isrc,upc,dmh_code: 字符串; netease_track_id: ID; is_only_wy_id,is_only_dmh_code,is_summary,track_own: 整数; cp_id,sub_cp_id: CP编号; sort_fields,sort_orders",
    192: "网易比对-导出曲目数据。参数：start_date,end_date: yyyy-MM-dd; track_name,album_name,artist_name,isrc,upc,dmh_code: 字符串; netease_track_id: ID; is_only_wy_id,is_only_dmh_code,is_summary,track_own: 整数; cp_id,sub_cp_id: CP编号",
    295: "大石监控列表。参数：query_date_start/end,publish_month_start/end:yyyy-MM-dd HH:mm:ss;dashi_track_ids:ID数组;public_time;plat_id:平台;auth_valid,link_valid:布尔;keyword,record_company,monitor_song_name,monitor_artist,hot_song_filter,infringement_type;sort_field,sort_order",
    297: "大石监控列表导出。参数：query_date_start/end,publish_month_start/end: 起止，yyyy-MM-dd HH:mm:ss; dashi_track_ids: ID数组; record_company: 字符串; plat_id: 平台编号; auth_valid,link_valid: 布尔; keyword,hot_song_filter,infringement_type: 字符串",
    302: "大石侵权监控页汇总统计卡。参数：query_date_start/end,publish_month_start/end: 起止，yyyy-MM-dd HH:mm:ss; dashi_track_ids: ID数组; record_company: 字符串; plat_id: 平台编号; auth_valid,link_valid: 布尔; keyword,hot_song_filter,infringement_type: 字符串",
    352: "大石批量定期采集 TopN。参数：dashiTrackId,dashiTrackIdList,queryDateStart/End,publishMonthStart/End,topN,platIdList,monitorSongName,monitorArtist,keyword,publicTime,recordCompany,hotSongFilter,infringementType,sortField,sortOrder,authValid,linkValid,offset",
    368: "歌曲数据歌曲列表。参数：search_type,keyword,artist_name,follow_filter,change_rate_min/max,sort_field,sort_order;dept_id:部门;track_own,daily_play_min,daily_change_min/max;start_date,end_date,release_start_date,release_end_date:yyyy-MM-dd;sp_id_arr:SP;page_num,page_size",
    377: "歌曲数据保存个性化配置。参数：summaryMetrics/selectedPlatforms:整数数组;numberFormat:0=千分位,1=万/亿简写;topSongs:enabled,platforms,limit,changeRateThreshold(变化率阈值%);soaringSongs:enabled,platforms,metrics,thresholds,playThreshold(播放量下限);topArtists:同topSongs",
    383: "Create or update artist information and platform relationships。参数：param: artistId: 整数; artistHeader.name,image: 字符串; addedLinks: platformId(必填),thirdId(必填),thirdMid,thirdSnsid,platformUrl,name,image; deletedIds: 整数数组; lockChanges: platformId,isLocked",
    386: "对话消息流式发送 (SSE)。参数：request: message: 用户消息(必填); conversationId: 会话 id，为空则后端生成新会话; kbIds: RAG 知识库 id 列表，非空时启用 RAG; preset: 运行时预设名，为空时后端自动推断; model: 模型名，为空时用全局默认; thinking: 深度思考，true 切 deep-research; skill: 字符串; pageRoute: 前端当前路由，可选",
    416: "网易推歌列表查询。参数：pageNum,pageSize; keyword: 关键词; genres/languages/areas/oppTags: 多选; 区间过滤: 指标名+Start/End 成对(publishDate,effectivePlayIndex1d,playIndex7d,autoPlayIndex1d,searchPlayIndex1d,commentNum,modifiedLikeScore 等);orderField+orderDirection: 排序,默认1日播放指数降序",
    506: "演出中心 activities。参数：page_num,page_size: 分页; name,site_name,host_name,province_code,city_code: 字符串; type_id: ID; status_ids: ID数组; match_type: 整数; exclusive: 字符串数组; time_type: 默认none; start_date,end_date: yyyy-MM-dd; sort_type: 整数，默认1; sort_order: 默认desc",
    507: "演出中心 export。参数：page_num,page_size: 分页; name,site_name,host_name,province_code,city_code: 字符串; type_id: ID; status_ids: ID数组; match_type: 整数; exclusive: 字符串数组; time_type: 默认none; start_date,end_date: yyyy-MM-dd; sort_type: 整数，默认1; sort_order: 默认desc",
    618: "秀动BI演出列表。参数：activity_id/session_id/sell_identity: 数字ID; exclusive: 整数; title/performer/site_name/time_type: 字符串，默认no_time; activity_types/statuses: 整数数组; start_date/end_date: yyyy-MM-dd; sort_field/sort_order: 默认create_time/desc; page_num,page_size: 分页",
}

# Javadoc 摘要里需要整行丢弃的标签行
DROP_TAG_RE = re.compile(r"@(author|date|see|since|version|param|return|throws)\b")

# 注释解析：Javadoc 块注释、普通行注释（连续 // 合并为一段）
JAVADOC_RE = re.compile(r"/\*\*(.*?)\*/", re.S)
LINE_COMMENT_RE = re.compile(r"//[^\n]*")

# 方法级 mapping 注解（含可选括号参数，括号内允许一层嵌套括号）
MAPPING_ANN_RE = re.compile(r"@(Get|Post|Put|Delete|Patch)Mapping\s*(\(([^()]*(?:\([^()]*\)[^()]*)*)\))?")
REQUEST_MAPPING_RE = re.compile(r"@RequestMapping\s*(\(([^()]*(?:\([^()]*\)[^()]*)*)\))?")

# 类名 / 字段名等标识符
IDENT_RE = re.compile(r"[A-Za-z_$][\w$]*")


# ---------------------------------------------------------------------------
# 基础工具
# ---------------------------------------------------------------------------

def read_text(path):
    """读取源码文件，编码异常时宽松处理，保证整体流程不中断。"""
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        return f.read()


def collect_comments(src):
    """收集全部注释区间。

    返回列表，每项 dict(start, end, kind, text)：
      kind='javadoc' → Javadoc 块；kind='line' → 连续 // 合并成一段。
    start/end 为原文字符偏移，供后续"就近附着"判断。
    """
    comments = []

    for m in JAVADOC_RE.finditer(src):
        comments.append({"start": m.start(), "end": m.end(), "kind": "javadoc", "text": m.group(1)})

    # 连续的 // 行合并为一个区间，便于整段取用
    line_spans = []
    for m in LINE_COMMENT_RE.finditer(src):
        line_spans.append([m.start(), m.end()])
    merged = []
    for s, e in line_spans:
        if merged and src[merged[-1][1]:s].strip() == "":
            # 与上一条 // 之间只有空白（含换行）→ 视为同一段注释
            merged[-1][1] = e
        else:
            merged.append([s, e])
    for s, e in merged:
        comments.append({"start": s, "end": e, "kind": "line", "text": src[s:e]})

    comments.sort(key=lambda c: c["start"])
    return comments


def clean_comment_text(text, kind):
    """把注释原文清洗成一行可读说明。"""
    if kind == "javadoc":
        lines = []
        for raw in text.splitlines():
            line = raw.strip().lstrip("*").strip()
            if not line or DROP_TAG_RE.search(line):
                continue
            # 跳过项目规约里的创建者/创建日期等非业务说明行
            if re.search(r"创建者|创建日期", line):
                continue
            line = re.sub(r"</?[a-zA-Z][^>]*>", "", line)  # 去掉 <p> <li> 等 HTML 标签
            line = line.strip()
            if line:
                lines.append(line)
        return " ".join(lines)
    # 行注释去掉前导 //
    text = re.sub(r"^\s*//+", "", text)
    return re.sub(r"\s+", " ", text).strip()


def summarize_javadoc(text):
    """取 Javadoc 主摘要（第一个 @tag 之前的内容），用作 suggested_description。"""
    body = text.split("@", 1)[0] if "@param" in text or "@return" in text else text
    return clean_comment_text(body, "javadoc")


def javadoc_param_map(text):
    """解析 Javadoc 里的 @param name 描述，返回 {参数名: 描述}。"""
    result = {}
    for m in re.finditer(r"@param\s+(\S+)\s+([^\n@]*)", text):
        desc = re.sub(r"\s+", " ", m.group(2)).strip().strip("*").strip()
        if desc:
            result[m.group(1)] = desc
    return result


def find_attached_comment(src, comments, pos):
    """找紧贴在 pos 之前的注释（用于方法/字段说明）。

    规则：取 end <= pos 中最近的注释；注释与 pos 之间的间隔只允许空白
    或"仅含注解的行"（如 @Override、@NotNull(...)）。若间隔中出现普通代码行
    （如上一条字段声明，必含分号），则不附着，避免把上一个成员的注释安到当前成员头上。
    """
    best = None
    for c in comments:
        if c["end"] <= pos:
            best = c
        else:
            break
    if best is None:
        return None

    gap = src[best["end"]:pos]
    for line in gap.splitlines():
        t = line.strip()
        if not t:
            continue
        if t.startswith("@"):
            continue
        return None  # 间隔里有真实代码 → 注释不属于当前元素
    return best


def find_string_arg(text):
    """取注解参数里的第一个字符串字面量（路径 / 参数名等）。"""
    m = re.search(r'"([^"]*)"', text)
    return m.group(1) if m else None


def scan_balanced(src, open_idx):
    """从 open_idx 的 '(' 开始扫描到配对右括号，返回 (内容, 右括号偏移)。

    跳过字符串字面量，正确处理注解默认值里的括号嵌套。
    """
    depth = 0
    i = open_idx
    n = len(src)
    in_str = False
    while i < n:
        ch = src[i]
        if in_str:
            if ch == "\\":
                i += 2
                continue
            if ch == '"':
                in_str = False
        elif ch == '"':
            in_str = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return src[open_idx + 1:i], i
        i += 1
    return src[open_idx + 1:], n - 1


def split_top_level(text):
    """按顶层逗号切分参数列表（括号/尖括号/字符串内的逗号不切分）。"""
    parts = []
    depth = 0
    in_str = False
    cur = []
    i = 0
    while i < len(text):
        ch = text[i]
        if in_str:
            cur.append(ch)
            if ch == "\\" and i + 1 < len(text):
                cur.append(text[i + 1])
                i += 2
                continue
            if ch == '"':
                in_str = False
        elif ch == '"':
            in_str = True
            cur.append(ch)
        elif ch in "(<[":
            depth += 1
            cur.append(ch)
        elif ch in ")>]":
            depth -= 1
            cur.append(ch)
        elif ch == "," and depth == 0:
            parts.append("".join(cur))
            cur = []
        else:
            cur.append(ch)
        i += 1
    if "".join(cur).strip():
        parts.append("".join(cur))
    return [p.strip() for p in parts if p.strip()]


def simple_type(type_text):
    """取类型的简名：去掉泛型与包名，List<X> → X 也保留原判断由调用方处理。"""
    t = re.sub(r"<.*>", "", type_text).strip()
    t = t.split(".")[-1].strip()
    return t


def norm_path(path):
    """路径归一化：{xx}/{yy.z} → *，收敛多余斜杠，保证以 / 开头、不以 / 结尾。"""
    p = re.sub(r"\{[^}]*\}", "*", path)
    p = re.sub(r"/+", "/", p).strip("/")
    return "/" + p


def join_path(prefix, sub):
    """类级前缀 + 方法路径（两边都可能缺/多前导斜杠）。"""
    p = (prefix or "").strip().strip("/")
    s = (sub or "").strip().strip("/")
    full = ("/" + p if p else "") + ("/" + s if s else "")
    if not full:
        return "/"
    return re.sub(r"/+", "/", full)


# ---------------------------------------------------------------------------
# 端点参数描述生成
# ---------------------------------------------------------------------------

def build_ann_index(chunk):
    """解析单个参数片段上的注解：返回 [(名称, 括号参数或None)]，并返回去掉注解后的类型+形参名。"""
    anns = []
    spans = []
    for m in re.finditer(r"@([\w.]+)\s*(\(([^()]*(?:\([^()]*\)[^()]*)*)\))?", chunk):
        anns.append((m.group(1), m.group(3)))
        spans.append((m.start(), m.end()))
    rest = chunk
    for s, e in reversed(spans):
        rest = rest[:s] + " " + rest[e:]
    rest = re.sub(r"\s+", " ", rest).strip()
    return anns, rest


def ann_lookup(anns, name):
    """取指定注解的参数文本（可能有多个同名注解，取第一个有值的）。"""
    for n, arg in anns:
        if n == name:
            return arg or ""
    return None


def get_query_name(anns, var_name):
    """从 @RequestParam/@PathVariable/@RequestHeader 注解里取对外参数名。"""
    arg = ann_lookup(anns, "RequestParam")
    if arg is None:
        arg = ann_lookup(anns, "PathVariable")
    if arg is None:
        arg = ann_lookup(anns, "RequestHeader")
    if arg is None:
        arg = ann_lookup(anns, "RequestPart")
    if arg is None:
        return var_name
    m = re.search(r'\bname\s*=\s*"([^"]*)"', arg)
    if m:
        return m.group(1)
    m = re.search(r'\bvalue\s*=\s*"([^"]*)"', arg)
    if m:
        return m.group(1)
    s = find_string_arg(arg)
    if s:
        return s
    return var_name


# 框架/网关自动注入、模型不应主动传的请求头
SKIP_HEADER_NAMES = {"Authorization", "Cookie", "X-Requested-With"}


def is_skipped_header(anns):
    """@RequestHeader 注入的鉴权等头不由模型传，跳过不写进描述。"""
    arg = ann_lookup(anns, "RequestHeader")
    if arg is None:
        return False
    name = get_query_name(anns, "")
    return name in SKIP_HEADER_NAMES


def type_desc_for(type_text):
    """按类型给出事实性说明（不编造业务含义）。"""
    t = simple_type(type_text)
    # 数组/集合统一可读化，不向模型泄露 Java 泛型写法
    if re.search(r"(List|Set)<\s*(?:@?\w+\s*)?(Integer|Long)\s*>", type_text):
        return "整数数组"
    if re.search(r"(List|Set)<\s*(?:@?\w+\s*)?String\s*>", type_text):
        return "字符串数组"
    if t == "Year":
        return "年份"
    if t == "YearMonth":
        return "yyyy-MM"
    if t == "LocalDate":
        return "yyyy-MM-dd"
    if t == "LocalDateTime":
        return "yyyy-MM-dd HH:mm:ss"
    if t in ("Boolean", "boolean"):
        return "布尔"
    if t in ("Integer", "Long", "int", "long"):
        return "整数"
    if t == "MultipartFile":
        return "上传的文件"
    if t in ("String", "BigDecimal", "Float", "Double"):
        return "字符串"
    if t.startswith("List") or t.startswith("Set"):
        return "数组"
    return None


def date_format_from(anns):
    """从 @DateTimeFormat 提取时间格式说明。"""
    arg = ann_lookup(anns, "DateTimeFormat")
    if arg is None:
        return None
    m = re.search(r'pattern\s*=\s*"([^"]*)"', arg)
    if m:
        return m.group(1)
    if "ISO.DATE_TIME" in arg:
        return "yyyy-MM-dd HH:mm:ss"
    if "ISO.DATE" in arg:
        return "yyyy-MM-dd"
    return None


def describe_request_param(query_name, var_name, type_text, anns, javadoc_params):
    """@RequestParam 描述生成：注释 > 名称语义推断 > 类型事实说明。"""
    desc = javadoc_params.get(var_name) or javadoc_params.get(query_name)

    if not desc:
        for rule, semantic in NAME_SEMANTIC_RULES:
            if rule.search(query_name):
                desc = semantic
                break

    if not desc:
        t = simple_type(type_text)
        if t in ("Integer", "Long") and "id" in query_name.lower():
            desc = "数字ID"
    if not desc:
        desc = type_desc_for(type_text) or "参数"

    # 时间类型永远补格式（参数名推断说明里可能没写格式）
    if simple_type(type_text) in ("LocalDate", "LocalDateTime"):
        fmt = date_format_from(anns) or ("yyyy-MM-dd" if simple_type(type_text) == "LocalDate" else "yyyy-MM-dd HH:mm:ss")
        if fmt not in desc:
            desc = desc + "，" + fmt

    arg = ann_lookup(anns, "RequestParam")
    if arg is not None:
        m = re.search(r'\bdefaultValue\s*=\s*"([^"]*)"', arg)
        if m and m.group(1) != "" and query_name.lower() not in PAGING_PARAM_NAMES:
            desc += "，默认%s" % m.group(1)
        # 非必填不加"可选"标记（默认即可选），只对必填标注，压缩文案长度
    return "%s: %s" % (query_name, desc)


def describe_body_field(decl_match, src, comments, resolve, fqcn_index, depth, prefix):
    """解析一个字段声明，返回 (展示名, 说明) 项列表；嵌套对象字段递归一层。"""
    items = []
    ann_text = decl_match.group(1) or ""
    decl = decl_match.group(3).rstrip(";").strip()
    if "=" in decl:
        decl = decl.split("=", 1)[0].strip()  # 去掉字段初始化值
    tokens = decl.split()
    if len(tokens) < 2:
        return items
    if re.match(r"static|transient", decl):
        return items  # 跳过静态/瞬态字段（内部状态，不属于请求体）
    field_name = tokens[-1]
    # 类型串先剥掉注解（List<@NotNull @Valid X> → List<X>），再去空格
    type_part = re.sub(r"@[\w.]+(\([^()]*\))?", " ", " ".join(tokens[:-1]))
    field_type = re.sub(r"\s+", "", type_part)
    ftype = simple_type(field_type)

    required = bool(re.search(r"@(NotNull|NotBlank|NotEmpty)\b", ann_text))

    # 字段注释：附着在字段行（含其上方注解行）之前的最近注释
    comment = find_attached_comment(src, comments, decl_match.start())
    # 无注释时的类型展示用可读说明（Set<Integer>→整数数组），避免向模型泄露 Java 泛型写法
    readable_type = type_desc_for(field_type) or field_type
    if comment:
        if comment["kind"] == "javadoc":
            text = summarize_javadoc(comment["text"])
        else:
            text = clean_comment_text(comment["text"], "line")
        label = "%s%s: %s" % (prefix, field_name, text or readable_type)
    else:
        label = "%s%s: %s" % (prefix, field_name, readable_type)
    if required:
        label += "(必填)"
    items.append(label)

    # 嵌套自定义类型递归一层，如 links: List<ArtistProfileLinkParam> → links.xxx(...)
    base = re.sub(r"^List<", "", field_type)[:-1] if field_type.startswith("List<") else field_type
    nested = simple_type(base)
    nested_path = resolve(nested)
    if depth == 0 and nested_path:
        sub_items = parse_param_class_fields(nested_path, resolve, fqcn_index, depth + 1, prefix + field_name + ".")
        items.extend(sub_items)
    return items


# 字段声明：可捕获字段上方/本行的注解(g1)、修饰符(g2)、类型+字段名(g3)
FIELD_DECL_RE = re.compile(
    r"(?m)^[ \t]*((?:@[\w.]+\s*(?:\([^;{}]*\))?[ \t]*\r?\n?[ \t]*)*)(private|protected|public)\s+([^;{}]+);"
)


def parse_param_class_fields(java_path, resolve, fqcn_index, depth, prefix="", _seen=None):
    """解析 Param/DTO/VO 类源文件，输出字段说明列表（供 @RequestBody 描述使用）。
    支持 record 组件与 class extends 继承（父类字段在前，带 _seen 防环）。"""
    if _seen is None:
        _seen = set()
    if java_path in _seen:
        return []
    _seen.add(java_path)

    src = read_text(java_path)

    # 该参数类自身的 import + 所在包 → 嵌套类型解析器（同包类无需 import 也能定位）
    imports = {}
    for im in IMPORT_RE.finditer(src):
        fqcn = im.group(1)
        imports.setdefault(fqcn.split(".")[-1], fqcn)
    pkg_m = PACKAGE_RE.search(src[:2000])
    pkg = pkg_m.group(1) if pkg_m else None
    nested_resolve = make_resolver(imports, {}, fqcn_index, outer=resolve, pkg=pkg)

    # record 类型：组件写在 record 头部，字段说明取类 Javadoc 的 @param 标签
    rec_m = re.search(r"\brecord\s+\w+\s*\(", src)
    if rec_m:
        header, _ = scan_balanced(src, rec_m.end() - 1)
        cls_jd = JAVADOC_RE.search(src[:rec_m.start()])
        pmap = javadoc_param_map(cls_jd.group(1)) if cls_jd else {}
        items = []
        for comp in split_top_level(header):
            toks = comp.split()
            if len(toks) < 2:
                continue
            name = toks[-1]
            type_part = re.sub(r"@[\w.]+(\([^()]*\))?", " ", " ".join(toks[:-1]))
            ftype = re.sub(r"\s+", "", type_part)
            required = bool(re.search(r"@(NotNull|NotBlank|NotEmpty)\b", comp))
            desc = pmap.get(name) or type_desc_for(ftype) or "字符串"
            items.append("%s%s: %s%s" % (prefix, name, desc, "(必填)" if required else ""))
        return items

    # class extends 父类：先展开父类字段（如 EditByIdParam extends AddParam）
    items = []
    ext_m = re.search(r"\bclass\s+\w+\s+extends\s+([\w.]+)", src)
    if ext_m:
        parent_simple = ext_m.group(1).split(".")[-1]
        parent_path = nested_resolve(parent_simple)
        if parent_path:
            items.extend(parse_param_class_fields(parent_path, resolve, fqcn_index,
                                                  depth, prefix, _seen))

    comments = collect_comments(src)
    for m in FIELD_DECL_RE.finditer(src):
        decl_body = m.group(3)
        if re.match(r"\s*static\b", decl_body):
            continue  # 跳过静态常量
        items.extend(describe_body_field(m, src, comments, nested_resolve, fqcn_index, depth, prefix))
    return items


def describe_body(var_name, type_text, resolve, fqcn_index):
    """@RequestBody 描述生成：解析入参类源文件，逐字段说明；取不到注释只列字段名和类型。"""
    cls = simple_type(type_text)
    path = resolve(cls)
    if path is None:
        # 源码里找不到该类（外部依赖或生僻），诚实标注，不编造
        return "%s: %s（源码未找到类定义，字段未解析）" % (var_name, type_text)
    try:
        items = parse_param_class_fields(path, resolve, fqcn_index, 0)
    except Exception as e:  # 单个类解析失败不中断
        return "%s: %s（字段解析失败：%s）" % (var_name, type_text, e)
    if not items:
        return "%s: %s（无可解析字段）" % (var_name, type_text)
    return "%s: %s" % (var_name, "; ".join(items))


def truncate(text, limit):
    if len(text) <= limit:
        return text
    return text[:limit - 6] + "…(截断)"


def parse_controller_file(path, simple_index, fqcn_index, error_log):
    """解析单个 Controller 文件，返回端点列表。"""
    src = read_text(path)
    comments = collect_comments(src)
    endpoints = []

    # import 映射：简单类名 → 全限定名，用于同名参数类（AddParam 等）的准确定位
    imports = {}
    for im in IMPORT_RE.finditer(src):
        fqcn = im.group(1)
        imports.setdefault(fqcn.split(".")[-1], fqcn)
    pkg_m = PACKAGE_RE.search(src[:2000])
    resolve = make_resolver(imports, simple_index, fqcn_index, pkg=pkg_m.group(1) if pkg_m else None)

    # ---- 类级前缀：class 声明之前最近的 @RequestMapping；class 之后的视为方法级映射 ----
    class_decl = re.search(r"\b(?:class|interface)\s+\w+", src)
    class_pos = class_decl.start() if class_decl else 0
    class_prefix = ""
    for m in REQUEST_MAPPING_RE.finditer(src):
        if m.start() < class_pos:
            args = m.group(2) or ""
            class_prefix = find_string_arg(args) or ""
    # 类级 Javadoc（附在 class 声明之前），供 LLM 理解整个 Controller 的业务域
    class_comment = find_attached_comment(src, comments, class_decl.start()) if class_decl else None
    class_summary = ""
    if class_comment:
        text = summarize_javadoc(class_comment["text"]) if class_comment["kind"] == "javadoc" \
            else clean_comment_text(class_comment["text"], "line")
        class_summary = truncate(text, 300)

    # 兼容极少数把 @RequestMapping(method=RequestMethod.X) 用在方法上的写法
    method_level_request_mappings = [
        m for m in REQUEST_MAPPING_RE.finditer(src) if m.start() >= class_pos
    ]

    mappings = list(MAPPING_ANN_RE.finditer(src)) + list(method_level_request_mappings)

    for m in mappings:
        try:
            if m.re is MAPPING_ANN_RE:
                http_method = m.group(1).upper()
                args = m.group(3) or ""
                m_path = find_string_arg(args) or ""
                ann_end = m.end()
            else:
                # 方法级 @RequestMapping：从参数里挖 method 与 value
                args = m.group(2) or ""
                mm = re.search(r"RequestMethod\.(\w+)", args)
                if not mm:
                    continue
                http_method = mm.group(1).upper()
                m_path = find_string_arg(args) or ""
                ann_end = m.end()

            # 兜底：若注解括号因嵌套未被正则消费（紧接着就是 '('），手动补读注解参数里的路径
            if src[ann_end:ann_end + 1] == "(":
                inner, close = scan_balanced(src, ann_end)
                m_path = find_string_arg(inner) or m_path
                ann_end = close + 1

            # ---- 方法 Javadoc（附着在 mapping 注解之前）----
            method_comment = find_attached_comment(src, comments, m.start())
            summary = ""
            javadoc_params = {}
            if method_comment and method_comment["kind"] == "javadoc":
                summary = summarize_javadoc(method_comment["text"])
                javadoc_params = javadoc_param_map(method_comment["text"])

            # ---- 方法参数列表：从注解结束后第一个 '(' 起做括号配对 ----
            paren = src.find("(", ann_end)
            if paren == -1:
                continue
            params_text, _ = scan_balanced(src, paren)

            # 方法名：注解与参数列表 '(' 之间的最后一个标识符（前面是返回类型）
            ids = IDENT_RE.findall(src[ann_end:paren])
            method_name = ids[-1] if ids else ""

            # ---- 逐参数解析 ----
            entries = []
            for chunk in split_top_level(params_text):
                anns, rest = build_ann_index(chunk)
                tokens = rest.split()
                if len(tokens) < 2:
                    continue  # 无类型+形参名的片段（如裸泛型）跳过
                var_name = tokens[-1]
                type_text = " ".join(tokens[:-1])
                stype = simple_type(type_text)

                if ann_lookup(anns, "RequestParam") is not None:
                    qname = get_query_name(anns, var_name)
                    entries.append(describe_request_param(qname, var_name, type_text, anns, javadoc_params))
                elif ann_lookup(anns, "PathVariable") is not None:
                    pv_arg = ann_lookup(anns, "PathVariable") or ""
                    m2 = re.search(r'\bname\s*=\s*"([^"]*)"', pv_arg)
                    pv_name = m2.group(1) if m2 else (find_string_arg(pv_arg) or var_name)
                    entries.append("路径参数%s" % pv_name)
                elif ann_lookup(anns, "RequestBody") is not None:
                    entries.append(describe_body(var_name, type_text, resolve, fqcn_index))
                elif ann_lookup(anns, "RequestPart") is not None:
                    qname = get_query_name(anns, var_name)
                    entries.append("%s: 上传的文件" % qname)
                elif ann_lookup(anns, "RequestHeader") is not None:
                    qname = get_query_name(anns, var_name)
                    entries.append("%s: 请求头" % qname)
                elif stype in SKIP_PARAM_TYPES:
                    continue  # 框架注入对象，不属于接口参数
                # 未加注解的普通对象（无 @RequestBody 的自定义参数）此处忽略，避免误报

            full_path = join_path(class_prefix, m_path)
            endpoints.append({
                "full_path": full_path,
                "http_method": http_method,
                "param_desc": truncate("; ".join(entries), MAX_PARAM_DESC_LEN) if entries else "(无参数)",
                "suggested_description": truncate(summary, MAX_SUGGEST_LEN),
                "source_file": os.path.basename(path),
                "method_name": method_name,
                "class_summary": class_summary,
                "params_text": truncate(params_text, 500),
            })
        except Exception:
            error_log.write("端点解析失败 %s @%d: %s\n" % (path, m.start(), traceback.format_exc(limit=2)))
    return endpoints


# ---------------------------------------------------------------------------
# 扫描与输出
# ---------------------------------------------------------------------------

PACKAGE_RE = re.compile(r"(?m)^\s*package\s+([\w.]+)\s*;")
IMPORT_RE = re.compile(r"(?m)^\s*import\s+(?:static\s+)?([\w.]+)\s*;")


def build_class_index(roots, error_log):
    """全量 Java 文件建两类索引，供 @RequestBody 类型解析。

    - simple_index: 简单类名 → 文件路径（兜底）
    - fqcn_index:   全限定名 → 文件路径（优先，避免 AddParam 等通用名跨包串类）
    """
    simple_index, fqcn_index = {}, {}
    for root in roots:
        for dirpath, dirnames, filenames in os.walk(root):
            for fn in filenames:
                if fn.endswith(".java"):
                    fpath = os.path.join(dirpath, fn)
                    name = fn[:-5]
                    simple_index.setdefault(name, fpath)
                    try:
                        m = PACKAGE_RE.search(read_text(fpath)[:2000])
                    except Exception:
                        m = None
                    if m:
                        fqcn_index.setdefault(m.group(1) + "." + name, fpath)
    return simple_index, fqcn_index


def make_resolver(imports, simple_index, fqcn_index, outer=None, pkg=None):
    """构造"简单类名 → 参数类文件路径"解析器。

    定位顺序：import 的全限定名 → 同包推断（Controller 与参数类同包时无需 import）
    → 简单名索引兜底 → 外层解析器。避免 AddParam 等通用名跨包串类。
    """
    def resolve(cls):
        candidates = []
        fqcn = imports.get(cls)
        if fqcn:
            candidates.append(fqcn)
        if pkg:
            candidates.append(pkg + "." + cls)
        for cand in candidates:
            if cand in fqcn_index:
                return fqcn_index[cand]
        if cls in simple_index:
            return simple_index[cls]
        return outer(cls) if outer else None
    return resolve


def scan_sources(roots, error_log):
    """递归扫描 *Controller.java，返回端点列表（附来源根目录序号）。"""
    simple_index, fqcn_index = build_class_index(roots, error_log)
    endpoints = []
    for root in roots:
        for dirpath, dirnames, filenames in os.walk(root):
            for fn in filenames:
                if fn.endswith("Controller.java"):
                    fpath = os.path.join(dirpath, fn)
                    try:
                        endpoints.extend(parse_controller_file(fpath, simple_index, fqcn_index, error_log))
                    except Exception:
                        error_log.write("文件解析失败 %s: %s\n" % (fpath, traceback.format_exc(limit=3)))
    return endpoints


def write_csv(path, header, rows):
    with open(path, "w", encoding="utf-8-sig", newline="") as f:  # utf-8-sig 保证 Excel 打开不乱码
        w = csv.writer(f)
        w.writerow(header)
        w.writerows(rows)


def run_default_mode(args, out_dir, error_log):
    """功能A：扫源码 → endpoints_param_desc.csv"""
    roots = args.source or [default_centerdata_root()]
    endpoints = scan_sources(roots, error_log)
    endpoints.sort(key=lambda e: (e["full_path"], e["http_method"]))

    rows = [(e["full_path"], e["http_method"], e["param_desc"], e["suggested_description"]) for e in endpoints]
    out = os.path.join(out_dir, "endpoints_param_desc.csv")
    write_csv(out, ["full_path", "http_method", "param_desc", "suggested_description"], rows)

    print("扫描源码根目录: %s" % ", ".join(roots))
    print("Controller 端点总数: %d" % len(endpoints))
    print("无参数端点数: %d" % sum(1 for e in endpoints if e["param_desc"] == "(无参数)"))
    print("输出: %s" % out)


def default_centerdata_root():
    """默认源码根目录：<脚本>/../../../center-data/src/main/java"""
    here = os.path.dirname(os.path.abspath(__file__))
    return os.path.normpath(os.path.join(here, "..", "..", "..", "center-data", "src", "main", "java"))


def escape_sql(text):
    """SQL 字符串转义：反斜杠与单引号。"""
    return text.replace("\\", "\\\\").replace("'", "''")


# ---------------------------------------------------------------------------
# LLM 用途句生成（--llm 模式）
# ---------------------------------------------------------------------------

import hashlib
import json
import urllib.request
from concurrent.futures import ThreadPoolExecutor

# 默认使用项目 test 环境已配置的 DeepSeek（nacos/ai-tdc-test.yaml）
DEFAULT_LLM_BASE_URL = "https://api.deepseek.com"
DEFAULT_LLM_API_KEY = "REDACTED_DEEPSEEK_API_KEY"
DEFAULT_LLM_MODEL = "deepseek-chat"
MAX_PURPOSE_LEN = 90  # 用途句上限，剩余空间留给参数说明（总 255）

LLM_SYSTEM_PROMPT = (
    "你是接口文档工程师。根据给定的 Java Controller 接口信息，写一句中文用途描述，"
    "供 AI 助手判断'用户什么问题时该调用这个接口'。\n"
    "要求：\n"
    "1. 一句话，不超过 60 字，说明接口的业务作用和典型使用场景\n"
    "2. 优先依据注释和方法名推断，禁止编造注释里没有的业务细节\n"
    "3. 不要罗列参数名，不要复述 URL 路径，不要输出任何解释、引号或序号\n"
    "4. 开头用动词（如 查询/新增/编辑/删除/导出），业务域不明时保持保守表述"
)


def llm_chat(user_prompt, args):
    """调用 OpenAI 兼容 chat/completions 接口，返回模型输出文本。"""
    payload = json.dumps({
        "model": args.llm_model,
        "messages": [
            {"role": "system", "content": LLM_SYSTEM_PROMPT},
            {"role": "user", "content": user_prompt},
        ],
        "temperature": 0.2,
        "max_tokens": 120,
    }).encode("utf-8")
    req = urllib.request.Request(
        args.llm_base_url.rstrip("/") + "/chat/completions",
        data=payload,
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer " + args.llm_api_key,
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    return data["choices"][0]["message"]["content"].strip()


def clean_llm_output(text):
    """清洗模型输出：去包裹引号/序号/换行，限长。"""
    text = re.sub(r"\s+", " ", text).strip()
    text = re.sub(r"^\d+[.、\s]+", "", text)  # 去序号
    text = text.strip("\"'“”‘’`")
    return truncate(text, MAX_PURPOSE_LEN)


def build_llm_context(ep, pattern):
    """把端点的注释、方法名、路径、参数签名组装成给 LLM 的上下文。"""
    lines = ["HTTP方法: %s" % ep["http_method"]]
    if ep.get("class_summary"):
        lines.append("Controller类注释: %s" % ep["class_summary"])
    if ep.get("suggested_description"):
        lines.append("方法注释: %s" % ep["suggested_description"])
    if ep.get("method_name"):
        lines.append("方法名: %s" % ep["method_name"])
    lines.append("URL: %s" % pattern)
    if ep.get("params_text") and ep["params_text"] != "(无参数)":
        lines.append("参数签名: %s" % ep["params_text"])
    return "\n".join(lines)


def llm_cache_key(ep, pattern):
    raw = "%s|%s|%s|%s|%s" % (
        ep["http_method"], pattern, ep.get("class_summary") or "",
        ep.get("suggested_description") or "", ep.get("method_name") or "",
    )
    return hashlib.md5(raw.encode("utf-8")).hexdigest()


def enrich_with_llm(items, args, out_dir):
    """对匹配到的端点批量生成 LLM 用途句。

    items: [(ep, pattern)] 列表；就地更新 ep["suggested_description"] 与 ep["desc_source"]。
    带本地缓存（llm_desc_cache.json），重跑时命中缓存的不再请求。
    """
    cache_path = os.path.join(out_dir, "llm_desc_cache.json")
    cache = {}
    if os.path.exists(cache_path):
        with open(cache_path, "r", encoding="utf-8") as f:
            cache = json.load(f)

    todo = []
    for ep, pattern in items:
        # 已有方法 Javadoc 的直接用，不花 LLM 的钱
        if ep["suggested_description"]:
            ep["desc_source"] = "javadoc"
            continue
        key = llm_cache_key(ep, pattern)
        if key in cache:
            ep["suggested_description"] = cache[key]
            ep["desc_source"] = "llm(缓存)"
        else:
            todo.append((ep, pattern, key))

    print("需要 LLM 生成用途句: %d 条（另有 Javadoc 直用与缓存命中）" % len(todo))

    def worker(task):
        ep, pattern, key = task
        context = build_llm_context(ep, pattern)
        for attempt in range(3):
            try:
                out = clean_llm_output(llm_chat(context, args))
                if out:
                    cache[key] = out
                    ep["suggested_description"] = out
                    ep["desc_source"] = "llm"
                break
            except Exception as e:
                if attempt == 2:
                    ep["desc_source"] = "llm失败(路径兜底)"
                    print("LLM 失败 %s %s: %s" % (ep["http_method"], pattern, e))
                else:
                    import time
                    time.sleep(1.5 * (attempt + 1))

    with ThreadPoolExecutor(max_workers=4) as pool:
        list(pool.map(worker, todo))

    with open(cache_path, "w", encoding="utf-8") as f:
        json.dump(cache, f, ensure_ascii=False, indent=1)
    return cache_path


def truncate_boundary(text, limit):
    """截断到 limit 字符，优先落在分隔符（;/；/。）边界且不小于一半长度，否则硬截。"""
    if len(text) <= limit:
        return text
    cut = text[:limit]
    for sep in ("；", ";", "。"):
        pos = cut.rfind(sep)
        if pos >= limit // 2:
            return cut[:pos + 1]
    return cut


def merge_description(existing, param_desc, pattern):
    """合并库中现有描述（用途句）与源码解析的参数说明，返回 (merged, 是否截断, 丢弃的参数段列表)。

    用途句直接用库中现有 description（人工/已核对内容，不覆盖重写），
    参数部分追加"参数：参数名: 说明; ..."，总长截断到 varchar(255)。
    """
    purpose = (existing or "").strip().rstrip("。；;.,，")  # 去尾部句读，避免与分隔符叠成"。。"
    if not purpose:
        segs = [s for s in (pattern or "").split("/") if s]
        purpose = ("%s 接口" % "/".join(segs[-2:])) if segs else "后端接口"
    if param_desc and param_desc != "(无参数)":
        full = "%s。参数：%s" % (purpose, param_desc)
    else:
        full = purpose
    merged = truncate_boundary(full, MAX_DB_DESC_LEN)
    truncated = len(full) > MAX_DB_DESC_LEN

    # 统计被截断丢弃的参数段（供人工评估是否需要进一步压缩）
    dropped = []
    if truncated and param_desc:
        for seg in param_desc.split("; "):
            seg = seg.strip()
            if seg and seg not in merged:
                dropped.append(seg)
    return merged, truncated, dropped


def wildcard_lookup(entries, pattern, method):
    """库中具体路径与源码含 * 段的归一化路径逐段匹配（* 恰好匹配一段）。"""
    segs = [s for s in pattern.strip("/").split("/") if s]
    for wsegs, ep in entries:
        if (len(wsegs) == len(segs)
                and all(w == "*" or w == s for w, s in zip(wsegs, segs))
                and ep["http_method"] == method):
            return ep
    return None


def run_match_mode(args, out_dir, error_log):
    """功能B：与 backend_api 导出 CSV 对齐 → 审查草稿 CSV + UPDATE SQL 草稿"""
    roots = args.source or [default_centerdata_root()]
    endpoints = scan_sources(roots, error_log)

    # 两个索引：归一化路径（{var}→*）与原样路径（含 {var}）
    by_norm, by_raw = {}, {}
    # 通配索引：源码路径归一化后含 * 段的端点，用于与库中具体路径（如 /site/list）逐段匹配
    wild_entries = []
    for e in endpoints:
        key = (norm_path(e["full_path"]), e["http_method"])
        by_norm.setdefault(key, e)
        by_raw.setdefault((e["full_path"], e["http_method"]), e)
        if "*" in key[0]:
            wild_entries.append((key[0].strip("/").split("/"), e))

    # ---- 读取 backend_api 导出 CSV ----
    with open(args.match, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.reader(f)
        header = next(reader, None)
        rows = [r for r in reader if r and r[0].strip().isdigit()]

    draft_rows = []
    sql_lines = [
        "-- backend_api.description 更新草稿（由 generate_backend_api_param_desc.py 自动生成）",
        "-- !! 仅草稿，请逐条人工审查通过后再执行；更新前请先备份 backend_api 表 !!",
        "-- 更新范围：本次 CSV 导出的全部行（用途句沿用库中现有 description，追加源码解析的参数说明）",
        "-- 无参数的接口行跳过（description 无需变化）；参数说明来自 Controller 源码解析，非编造",
        "-- description 列为 varchar(255)（按字符计），合并文案已按字符截断到 255",
        "",
    ]
    matched = 0
    sql_count = 0
    truncated = 0
    no_param = 0
    trunc_rows = []  # (id, pattern, 完整长度, 截断后长度, 丢弃参数段)
    matched_pairs = []  # (ep, pattern)，供 LLM 富化
    ep_by_row = {}      # 行序号 → 匹配端点
    for idx, r in enumerate(rows):
        rid, pattern, method_id, old_desc = r[0], r[1], r[2], (r[3] if len(r) > 3 else "")
        method = METHOD_BY_ID.get(int(method_id), "UNKNOWN")

        ep = (by_raw.get((pattern, method))
              or by_norm.get((norm_path(pattern), method))
              or wildcard_lookup(wild_entries, pattern, method))
        if ep:
            matched += 1
            matched_pairs.append((ep, pattern))
            ep_by_row[idx] = ep

    # LLM 富化：对无 Javadoc 的端点生成用途句（--llm 关闭时跳过，退回注释/路径兜底）
    if args.llm:
        enrich_with_llm(matched_pairs, args, out_dir)

    for idx, r in enumerate(rows):
        rid, pattern, method_id, old_desc = r[0], r[1], r[2], (r[3] if len(r) > 3 else "")

        ep = ep_by_row.get(idx)
        if ep:
            param_desc = ep["param_desc"]
            merged, was_truncated, dropped = merge_description(old_desc, param_desc, pattern)
            source = ep.get("desc_source") or ("javadoc" if ep["suggested_description"] else "路径兜底")

            # 手工精简覆盖：参数过多机械压缩仍超限的接口，用人工撰写的完整描述
            override = OVERRIDE_DESC.get(int(rid))
            if override and param_desc != "(无参数)":
                merged = override
                was_truncated = len(override) > MAX_DB_DESC_LEN
                dropped = []
                source = "手工精简"

            if was_truncated:
                truncated += 1
                trunc_rows.append((rid, pattern, len("%s。参数：%s" % (old_desc.strip().rstrip("。；;.,，") or "", param_desc)), len(merged), " | ".join(dropped) if dropped else "（尾部整体截断）"))
            # 无参数的接口 description 无需变化，跳过；有参数的一律追加参数段
            if param_desc == "(无参数)":
                status = "跳过（无参数）"
                no_param += 1
            else:
                status = "更新（追加参数）"
        else:
            param_desc = ""
            merged = old_desc
            source = ""
            status = "未匹配"

        draft_rows.append((rid, pattern, method_id, old_desc, len(old_desc), merged, status, source, param_desc))

        # 匹配到端点且有参数的行生成 UPDATE（用途句沿用库中现有描述，追加参数段）
        if ep and status == "更新（追加参数）":
            sql_lines.append(
                "UPDATE backend_api SET description = '%s' WHERE id = %s;" % (escape_sql(merged), rid)
            )
            sql_count += 1

    draft_csv = os.path.join(out_dir, "backend_api_description_draft.csv")
    write_csv(draft_csv, ["id", "pattern", "http_method_id", "现有description", "现有描述长度", "建议description", "处置", "参数来源", "生成param_desc(参考)"], draft_rows)

    trunc_csv = os.path.join(out_dir, "truncation_report.csv")
    write_csv(trunc_csv, ["id", "pattern", "完整长度", "截断后长度", "丢弃参数段"], trunc_rows)

    sql_path = os.path.join(out_dir, "backend_api_description_update.sql")
    with open(sql_path, "w", encoding="utf-8") as f:
        f.write("\n".join(sql_lines) + "\n")

    unmatched = [r for r in draft_rows if r[6] == "未匹配"]
    skipped = [r for r in draft_rows if r[6] == "跳过（无参数）"]
    print("backend_api 导出行数: %d" % len(rows))
    print("匹配端点: %d，未匹配: %d" % (matched, len(unmatched)))
    print("更新（追加参数）: %d，跳过（无参数）: %d" % (sql_count, len(skipped)))
    print("合并描述发生截断: %d 条（已在 255 字符内落分隔符边界），明细见 %s" % (truncated, trunc_csv))
    print("扫描源码根目录: %s" % ", ".join(roots))
    print("输出: %s" % draft_csv)
    print("输出: %s" % trunc_csv)
    print("输出: %s" % sql_path)
    if unmatched:
        print("\n未匹配样例(前10条):")
        for r in unmatched[:10]:
            print("  id=%s %s [%s]" % (r[0], r[1], METHOD_BY_ID.get(int(r[2]), r[2])))


# ---------------------------------------------------------------------------
# 入口
# ---------------------------------------------------------------------------

def main():
    # Windows 控制台重定向场景下避免中文打印报错
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    parser = argparse.ArgumentParser(description="backend_api param_desc 草稿生成器（只生成本地文件，不改库）")
    parser.add_argument("--source", action="append", default=[],
                        help="递归扫描的源码根目录，可多次指定；默认为 center-data/src/main/java")
    parser.add_argument("--match", default=None,
                        help="backend_api 导出 CSV 路径(id,pattern,http_method_id,description)，提供则进入匹配模式")
    parser.add_argument("--llm", action="store_true",
                        help="对无 Javadoc 的端点调用 LLM 生成用途句（默认关闭，仅注释/路径兜底）")
    parser.add_argument("--llm-base-url", default=DEFAULT_LLM_BASE_URL, help="OpenAI 兼容接口地址")
    parser.add_argument("--llm-api-key", default=DEFAULT_LLM_API_KEY, help="LLM API Key")
    parser.add_argument("--llm-model", default=DEFAULT_LLM_MODEL, help="模型名")
    parser.add_argument("--output-dir", default=None, help="输出目录，默认 scripts/output")
    args = parser.parse_args()

    here = os.path.dirname(os.path.abspath(__file__))
    out_dir = args.output_dir or os.path.join(here, "output")
    os.makedirs(out_dir, exist_ok=True)

    error_log_path = os.path.join(out_dir, "parse_errors.log")
    with open(error_log_path, "w", encoding="utf-8") as error_log:
        if args.match:
            run_match_mode(args, out_dir, error_log)
        else:
            run_default_mode(args, out_dir, error_log)
    if os.path.getsize(error_log_path) == 0:
        os.remove(error_log_path)  # 无错误时不留空文件
    else:
        print("存在解析错误，详见: %s" % error_log_path)


if __name__ == "__main__":
    main()
