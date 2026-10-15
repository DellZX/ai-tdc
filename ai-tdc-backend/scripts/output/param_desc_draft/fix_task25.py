# -*- coding: utf-8 -*-
path = r"e:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend\scripts\output\param_desc_draft\gen_task25.py"
with open(path, encoding="utf-8-sig") as f:
    src = f.read()

old_line = '    "param_desc": dict(list({"page_num": "\u9875\u7801\uff0c\u6574\u6570\uff0c\u4ece 1 \u5f00\u59cb\uff0c\u9ed8\u8ba4 1", "page_size": "\u6bcf\u9875\u6761\u6570\uff0c\u6574\u6570\uff0c1~500\uff0c\u9ed8\u8ba4 10"}.items()) + list(DASHI_COMMON.items()) + {'
new_lines = [
    '    "param_desc": {',
    '        "page_num": "\u9875\u7801\uff0c\u6574\u6570\uff0c\u4ece 1 \u5f00\u59cb\uff0c\u9ed8\u8ba4 1",',
    '        "page_size": "\u6bcf\u9875\u6761\u6570\uff0c\u6574\u6570\uff0c1~500\uff0c\u9ed8\u8ba4 10",',
    '        **DASHI_COMMON,',
]
assert old_line in src, "old_line not found"
src = src.replace(old_line, "\n".join(new_lines))
old_tail = '        "sort_order": "\u6392\u5e8f\u65b9\u5411\uff0c\u53ef\u9009\u503c\uff1aasc(\u5347\u5e8f)\u3001desc(\u964d\u5e8f)\uff1b\u987b\u4e0e sort_field \u6210\u5bf9\u4f20\u5165\uff0c\u7f3a\u7701\u8d70\u9ed8\u8ba4\u6392\u5e8f",\n    }.items()),'
new_tail = '        "sort_order": "\u6392\u5e8f\u65b9\u5411\uff0c\u53ef\u9009\u503c\uff1aasc(\u5347\u5e8f)\u3001desc(\u964d\u5e8f)\uff1b\u987b\u4e0e sort_field \u6210\u5bf9\u4f20\u5165\uff0c\u7f3a\u7701\u8d70\u9ed8\u8ba4\u6392\u5e8f",\n    },'
assert old_tail in src, "old_tail not found"
src = src.replace(old_tail, new_tail)

with open(path, "w", encoding="utf-8") as f:
    f.write(src)
print("patched")
