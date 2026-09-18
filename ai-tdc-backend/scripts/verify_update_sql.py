# -*- coding: utf-8 -*-
r"""
verify_update_sql.py

执行前校验 backend_api_description_update.sql：
  1) 每一行都是标准语句: UPDATE backend_api SET description = '...' WHERE id = N;
  2) id 无重复
只读校验，不执行任何 SQL。
"""
import io
import re

SQL_PATH = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\backend_api_description_update.sql"

# 标准语句形态：仅更新 description 字段，按 id 定位
STD_RE = re.compile(r"^UPDATE backend_api SET description = '.*' WHERE id = (\d+);$")


def main():
    with io.open(SQL_PATH, encoding="utf-8-sig") as f:
        lines = [l.rstrip("\r\n") for l in f if l.strip()]

    bad, ids = [], []
    for line in lines:
        m = STD_RE.match(line)
        if m:
            ids.append(int(m.group(1)))
        else:
            bad.append(line)

    print("总语句数:", len(lines))
    print("非标准语句数:", len(bad))
    for b in bad[:5]:
        print("异常样例:", b[:150])
    if ids:
        print("id 范围: %d ~ %d，去重后条数: %d" % (min(ids), max(ids), len(set(ids))))
        dup = sorted({i for i in ids if ids.count(i) > 1})
        print("重复 id:", dup if dup else "无")
    # 长度复核：description 字段为 varchar(255)
    over = []
    for line in lines:
        m = STD_RE.match(line)
        if m:
            desc = re.match(r"^UPDATE backend_api SET description = '(.*)' WHERE id = \d+;$", line).group(1)
            if len(desc) > 255:
                over.append((m.group(1), len(desc)))
    print("超255长度条数:", len(over), over[:5])


if __name__ == "__main__":
    main()
