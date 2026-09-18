# -*- coding: utf-8 -*-
r"""对 backend_api_description_update.sql 做定点修复（补遗漏参数/消除歧义简写）。
每个 id 给出一串有序替换（old, new），全部应用后校验长度 ≤255，任何一步不匹配即跳过该 id。
仅修改本地 SQL 文件，不动数据库。压缩手段："; "→";"、": "→":"、去冗余类型标签；
参数事实均经源码核对（见 full_param_verify_report.csv）。"""

import io
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SQL_PATH = os.path.join(HERE, "output", "backend_api_description_update.sql")

# id → [(old, new), ...]（顺序应用）
FIXES = {
    # 补 sort_field/sort_order（page_num/page_size 走模型常识豁免，不占字符）
    295: [
        ("起止，yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss"),
        ("public_time: 日期", "public_time"),
        ("; ", ";"), (": ", ":"), ("平台编号", "平台"),
        ("infringement_type", "infringement_type;sort_field,sort_order"),
    ],
    # 补 offset（真实分页偏移参数；pageNum/pageSize 走常识豁免）
    352: [
        ("param: ", ""), ("Top N", "TopN"),
        ("authValid,linkValid", "authValid,linkValid,offset"),
    ],
    # release_start/end_date 歧义简写 → 显式真实参数名
    368: [
        ("release_start/end_date", "release_start_date,release_end_date"),
        ("; ", ";"), (": ", ":"), ("部门ID", "部门"), ("SP编号", "SP"),
    ],
    # 补 topArtists（与 topSongs 同为 TopSectionParam）
    377: [
        ("param: ", ""), ("，", ","),
        ("playThreshold(播放量下限)", "playThreshold(播放量下限);topArtists:同topSongs"),
        ("; ", ";"), (": ", ":"),
    ],
    # 补 commentNum/modifiedLikeScore 两个区间过滤基名（Start/End 成对）
    416: [
        ("param: pageNum,pageSize: 分页", "pageNum,pageSize"),
        ("关键词搜索", "关键词"), ("多选筛选项", "多选"),
        ("（publishDate,effectivePlayIndex1d,playIndex7d,autoPlayIndex1d,searchPlayIndex1d 等）",
         "(publishDate,effectivePlayIndex1d,playIndex7d,autoPlayIndex1d,searchPlayIndex1d,commentNum,modifiedLikeScore 等)"),
        ("；", ";"), ("，默认", ",默认"),
    ],
}

LINE_RE = re.compile(r"UPDATE backend_api SET description = '(.*)' WHERE id = (\d+);\s*$", re.S)


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    with io.open(SQL_PATH, "r", encoding="utf-8") as f:
        lines = f.readlines()

    changed = 0
    for i, line in enumerate(lines):
        m = LINE_RE.match(line)
        if not m:
            continue
        rid = int(m.group(2))
        if rid not in FIXES:
            continue
        cur = m.group(1)
        print("id=%d 当前长度 %d" % (rid, len(cur)))
        ok = True
        for old, new in FIXES[rid]:
            if old not in cur:
                print("  id=%d 片段未命中: %r" % (rid, old[:40]))
                ok = False
                break
            cur = cur.replace(old, new)
        if not ok:
            continue
        if len(cur) > 255:
            print("  id=%d 修复后 %d 超 255，放弃" % (rid, len(cur)))
            continue
        lines[i] = "UPDATE backend_api SET description = '%s' WHERE id = %d;\n" % (cur, rid)
        changed += 1
        print("  id=%d 修复完成，新长度 %d" % (rid, len(cur)))

    with io.open(SQL_PATH, "w", encoding="utf-8") as f:
        f.writelines(lines)
    print("共修改 %d 行" % changed)


if __name__ == "__main__":
    main()
