# -*- coding: utf-8 -*-
import json

base = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output"

for task_file, result_file, expect in [("module_tasks/task_25.json", "param_desc_draft/task_25_result.json", 25),
                                        ("module_tasks/task_28.json", "param_desc_draft/task_28_result.json", 6)]:
    with open(base + "\\" + task_file, encoding="utf-8") as f:
        task = json.load(f)
    with open(base + "\\" + result_file, encoding="utf-8") as f:
        result = json.load(f)

    task_ids = [t["id"] for t in task["tools"]]
    result_ids = [t["id"] for t in result]
    assert len(result) == expect, "%s count %d != %d" % (result_file, len(result), expect)
    assert sorted(task_ids) == sorted(result_ids), "id mismatch: %s" % result_file
    for item in result:
        assert item["path"] and isinstance(item["param_desc"], dict) and isinstance(item["changed"], bool) and item["notes"], item["id"]
    changed = sum(1 for t in result if t["changed"])
    print("%s: %d tools, changed=%d, unchanged=%d, ids OK" % (result_file, len(result), changed, len(result) - changed))
print("ALL CHECKS PASSED")
