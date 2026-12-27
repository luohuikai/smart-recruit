#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把填好的人工评分表转成 ratings.json（评分流水线实验用）。

用法：
    python scripts/read-rating-sheets.py A "docs/评分实验/评分表-评分人A.xlsx" [B 路径 ...]

需要 Python 3 和 openpyxl（pip install openpyxl）。每份表的每一格都会检查，有问题就全部列出来、不写文件。
记录编号对应哪份面试记录在 sheet-map.json 里，评分人不需要知道，所以评分表可以盲评。
"""
import json
import os
import sys

from openpyxl import load_workbook

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
EVAL_DIR = os.path.join(ROOT, "backend", "agent-service", "src", "test", "resources", "evaluation")
DIMENSIONS = ["专业技能", "沟通表达", "逻辑思维", "岗位匹配"]


def score_of(value):
    """只有 0–100 的整数有效；Excel 里的整数读出来可能是浮点"""
    if value is None or isinstance(value, bool):
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return int(number) if number == int(number) and 0 <= number <= 100 else None


def read_sheet(sheet, cells):
    """读一份记录的评分区，返回 (评分, 问题列表)"""
    scores, problems = {}, []
    addresses = dict(zip(DIMENSIONS + ["综合分"], cells["scores"]))
    for field, address in addresses.items():
        value = sheet[address].value
        score = score_of(value)
        if score is None:
            problems.append("%s：%s 应填 0–100 的整数，现在是 %r" % (sheet.title, field, value))
        else:
            scores[field] = score
    advance = str(sheet[cells["advance"]].value or "").strip()
    if advance not in ("是", "否"):
        problems.append("%s：是否建议进入下一轮 应填 是 或 否，现在是 %r" % (sheet.title, advance))
    else:
        scores["advance"] = advance
    reason = str(sheet[cells["reason"]].value or "").strip()
    if reason:
        scores["reason"] = reason
    return scores, problems


def read_rater(path, mapping):
    """返回 ({transcript id: 评分}, 问题列表)。任何一格没填对的记录都不进结果"""
    book = load_workbook(path, data_only=True)
    ratings, problems = {}, []
    for number, item in sorted(mapping.items()):
        title = "记录 %s" % number
        if title not in book.sheetnames:
            problems.append("找不到工作表 " + title)
            continue
        scores, issues = read_sheet(book[title], item["cells"])
        problems += issues
        if not issues:
            ratings[item["id"]] = {
                "overall": scores["综合分"],
                "dimensions": {name: scores[name] for name in DIMENSIONS},
                "advance": scores["advance"],
                "reason": scores.get("reason", ""),
            }
    return ratings, problems


def main(argv):
    if len(argv) < 3 or len(argv) % 2 == 0:
        print(__doc__)
        return 2
    out_path = os.path.join(EVAL_DIR, "ratings.json")
    with open(os.path.join(EVAL_DIR, "sheet-map.json"), encoding="utf-8") as handle:
        sheet_map = json.load(handle)["raters"]
    ratings = {}
    if os.path.exists(out_path):
        with open(out_path, encoding="utf-8") as handle:
            ratings = json.load(handle).get("ratings", {})
    failed = False
    for i in range(1, len(argv), 2):
        rater, path = argv[i], argv[i + 1]
        if rater not in sheet_map:
            print("评分人只能是 %s，现在是 %r" % ("、".join(sorted(sheet_map)), rater))
            return 2
        if not os.path.exists(path):
            print("找不到文件 " + path)
            return 2
        scores, problems = read_rater(path, sheet_map[rater])
        ratings[rater] = scores
        print("评分人 %s：%d 份记录读到了评分" % (rater, len(scores)))
        for problem in problems:
            print("  " + problem)
        failed = failed or bool(problems)
    if failed:
        print("有没填或填错的地方，没有写 ratings.json。")
        return 1
    with open(out_path, "w", encoding="utf-8") as handle:
        json.dump({"ratings": ratings}, handle, ensure_ascii=False, indent=1)
    print("已写入 " + out_path)
    return 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    sys.exit(main(sys.argv))
