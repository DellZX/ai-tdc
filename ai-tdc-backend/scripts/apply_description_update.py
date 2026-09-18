# -*- coding: utf-8 -*-
r"""
apply_description_update.py

执行 backend_api_description_update.sql（459 条 UPDATE，仅更新 description 列）。
执行前已确认备份存在：scripts\output\backend_api_backup_20260918.csv。

用法：
  D:\python1111\python.exe apply_description_update.py
"""
import io
import os
import re

import pymysql

DB_CONFIG = {
    "host": "10.16.10.82",
    "port": 3306,
    "user": "centerdata_wr",
    "password": "REDACTED_DB_PASSWORD",
    "database": "center_data",
    "charset": "utf8mb4",
}

SQL_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "output", "backend_api_description_update.sql")

STD_RE = re.compile(r"^UPDATE backend_api SET description = '(.*)' WHERE id = (\d+);$")


def main():
    # 读取并二次校验语句形态，非标准语句直接拒绝执行
    stmts = []
    with io.open(SQL_PATH, encoding="utf-8-sig") as f:
        for line in f:
            line = line.rstrip("\r\n")
            if not line.strip() or line.startswith("--"):
                continue
            m = STD_RE.match(line)
            if not m:
                raise RuntimeError("发现非标准语句，中止执行: %s" % line[:120])
            # 文件内单引号已转义为 ''，SQL 直执行即可
            stmts.append(line)

    print("待执行语句数: %d" % len(stmts))

    conn = pymysql.connect(**DB_CONFIG)
    updated, skipped = 0, 0
    try:
        with conn.cursor() as cur:
            for sql in stmts:
                # 逐条执行；affected=0 说明内容与库中一致，属正常
                affected = cur.execute(sql)
                if affected:
                    updated += 1
                else:
                    skipped += 1
        conn.commit()
        print("执行完成：实际更新 %d 条，内容本就一致 %d 条" % (updated, skipped))
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


if __name__ == "__main__":
    main()
