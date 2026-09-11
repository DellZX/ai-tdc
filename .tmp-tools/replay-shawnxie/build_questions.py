# -*- coding: utf-8 -*-
"""解析 MCP 持久化输出文件，生成 questions.json（去重 + 截断到 4000 字符）"""
import json
import io
import sys

SRC = r"C:\Users\Administrator\AppData\Local\Temp\trae\toolcall-output\89de587d-3445-4aba-b5fc-896963302433.txt"
DST = r"e:\workSpace\trae-solo\refact\ai-tdc\.tmp-tools\replay-shawnxie\questions.json"
MARK = "responded with: "

raw = io.open(SRC, "r", encoding="utf-8", errors="replace").read()
idx = raw.find(MARK)
if idx < 0:
    print("marker not found")
    sys.exit(1)
outer = json.loads(raw[idx + len(MARK):], strict=False)
tsv = outer[0]["text"]

items = []
for line in tsv.split("\n"):
    line = line.strip()
    if not line or line == "j":
        continue
    o = json.loads(line, strict=False)
    content = o["content"]
    if len(content) > 4000:
        content = content[:4000]
    items.append({"id": int(o["id"]), "created_at": o.get("created_at", ""), "content": content})

# 完全相同内容去重，保留最小 id
seen = {}
for it in items:
    if it["content"] not in seen or it["id"] < seen[it["content"]]["id"]:
        seen[it["content"]] = it
final = sorted(seen.values(), key=lambda x: x["id"])

with io.open(DST, "w", encoding="utf-8") as f:
    json.dump(final, f, ensure_ascii=False, indent=1)

print("total=%d dedup=%d" % (len(items), len(final)))
