# -*- coding: utf-8 -*-
r"""
rebuild_backup_from_mcp_output.py

把 MCP MySQL 三段查询的临时输出文件（内容形如
"The MCP server responded with: [{"type":"text","text":"id,pattern,...\n..."}]"）
解析合并，重建 backend_api 全量真实备份 CSV。

用法：
  D:\python1111\python.exe rebuild_backup_from_mcp_output.py
"""
import csv
import json
import re
import sys

# 三段查询的 MCP 输出临时文件（按 id 顺序）
CHUNK_FILES = [
    r"C:\Users\Administrator\AppData\Local\Temp\trae\toolcall-output\e5693faf-8e55-4828-bf0a-5f072eaaa241.txt",
    r"C:\Users\Administrator\AppData\Local\Temp\trae\toolcall-output\4d3b3294-d201-46d7-8da7-f371e26c5fac.txt",
    r"C:\Users\Administrator\AppData\Local\Temp\trae\toolcall-output\5c7f108e-9a25-4ea7-bce8-31187ca9a7bc.txt",
]

OUT_PATH = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\backend_api_backup_20260915.csv"

# 提取 JSON 数组并解析出内嵌 CSV 文本
JSON_ARR_RE = re.compile(r"\[\s*\{.*\}\s*\]", re.S)


def parse_chunk(path):
    """解析单个 MCP 输出文件，返回行列表（含表头行）。"""
    with open(path, "r", encoding="utf-8") as f:
        raw = f.read()
    m = JSON_ARR_RE.search(raw)
    if not m:
        raise RuntimeError("未找到 JSON 数组: %s" % path)
    payload = json.loads(m.group(0))
    text = payload[0]["text"]
    # 去掉 BOM 与 CRLF，按行切分
    text = text.replace("\r\n", "\n").lstrip("\ufeff")
    return [line for line in text.split("\n") if line.strip()]


def main():
    all_lines = []
    for path in CHUNK_FILES:
        lines = parse_chunk(path)
        # 第一块带表头，其余块跳过表头
        if not all_lines:
            all_lines.extend(lines)
        else:
            all_lines.extend(lines[1:])

    # 用 csv 模块重写，保证引号/逗号转义正确（description 里可能含逗号）
    reader = csv.reader(all_lines)
    rows = list(reader)

    with open(OUT_PATH, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerows(rows)

    print("总行数(含表头): %d" % len(rows))
    print("输出: %s" % OUT_PATH)


if __name__ == "__main__":
    sys.exit(main())
