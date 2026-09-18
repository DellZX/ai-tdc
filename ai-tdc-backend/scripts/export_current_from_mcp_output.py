# -*- coding: utf-8 -*-
r"""
export_current_from_mcp_output.py

把 MCP MySQL 全表查询的临时输出文件（内容形如
"The MCP server responded with: [{"type":"text","text":"id,pattern,...\n..."}]"）
解析转换：
  1) backend_api_current.csv —— 匹配脚本输入（id,pattern,http_method_id,description）
  2) backend_api_backup_20260915.csv —— 全量真实备份（含 created_at）

用法：
  D:\python1111\python.exe export_current_from_mcp_output.py <mcp输出临时文件路径>
"""
import csv
import json
import re
import sys

OUT_DIR = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output"

# 提取 JSON 数组并解析出内嵌 CSV 文本
JSON_ARR_RE = re.compile(r"\[\s*\{.*\}\s*\]", re.S)

# MCP 输出的 CSV 行没有引号包裹，description 自身可能含英文逗号，
# 不能用 csv.reader 按逗号切分；改用结构解析：
#   id(数字) , pattern(路径,不含逗号) , method(数字) , description(贪婪,可含逗号) , created_at(行尾时间)
ROW_RE = re.compile(r"^(\d+),([^,]*),(\d+),(.*),(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})$")


def parse_rows(lines):
    """把 MCP CSV 文本行解析成规范行列；表头行单独返回。"""
    header, data = None, []
    for line in lines:
        if line.startswith("id,"):
            header = line.split(",")
            continue
        m = ROW_RE.match(line)
        if m:
            data.append(list(m.groups()))
        else:
            print("!! 无法解析的行(已跳过): %s" % line[:80])
    return header, data


def parse_chunk(path):
    """解析 MCP 输出文件，返回行列表（含表头行）。"""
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
    if len(sys.argv) < 2:
        print("用法: python export_current_from_mcp_output.py <mcp输出临时文件>")
        return 1

    lines = parse_chunk(sys.argv[1])
    header, data = parse_rows(lines)

    # 列语义：id / pattern / http_method_id / description / created_at
    idx = {"id": 0, "pattern": 1, "http_method_id": 2, "description": 3, "created_at": 4}

    # 1) 匹配脚本输入：4 列
    with open(OUT_DIR + r"\backend_api_current.csv", "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["id", "pattern", "http_method_id", "description"])
        for r in data:
            writer.writerow([r[idx["id"]], r[idx["pattern"]], r[idx["http_method_id"]], r[idx["description"]]])

    # 2) 全量备份：5 列（csv.writer 自动给含逗号的 description 加引号）
    with open(OUT_DIR + r"\backend_api_backup_20260915.csv", "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["id", "pattern", "http_method_id", "description", "created_at"])
        writer.writerows(data)

    print("数据行数: %d" % len(data))
    print("输出: %s\\backend_api_current.csv" % OUT_DIR)
    print("输出: %s\\backend_api_backup_20260915.csv" % OUT_DIR)
    return 0


if __name__ == "__main__":
    sys.exit(main())
