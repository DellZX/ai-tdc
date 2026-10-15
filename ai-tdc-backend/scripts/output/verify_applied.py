# -*- coding: utf-8 -*-
"""verify_applied.py - 抽查已入库的 param_desc 记录"""
import json

import psycopg2
import psycopg2.extras

conn = psycopg2.connect(host="10.10.101.17", port=5432, user="admin",
                        password="REDACTED_PG_PASSWORD", dbname="ai_tdc")
cur = conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor)
cur.execute("SELECT id, path, param_desc, source, embedding IS NULL AS no_emb "
            "FROM ai_td_tool_registry WHERE id IN (844, 852, 12386)")
for r in cur.fetchall():
    print("=" * 20, r["id"], r["path"], "source=%s, embedding空=%s" % (r["source"], r["no_emb"]))
    pd = r["param_desc"] if isinstance(r["param_desc"], dict) else {}
    for k, v in pd.items():
        print("  %-14s %s" % (k, str(v)[:80]))
conn.close()
