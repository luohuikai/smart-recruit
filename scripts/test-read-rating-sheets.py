# -*- coding: utf-8 -*-
"""测试 scripts/read-rating-sheets.py：空表要报错；填好的表能按映射正确还原；填错的格子要被拦下。

不写 ratings.json：如果测试前已经有人工评分结果，先备份，测完原样放回。
中间文件都放在系统临时目录里，测完删除。

用法：python scripts/test-read-rating-sheets.py    没通过时退出码为 1
"""
import importlib.util
import json
import os
import shutil
import sys
import tempfile

from openpyxl import load_workbook

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EVAL_DIR = os.path.join(ROOT, "backend", "agent-service", "src", "test", "resources", "evaluation")
SRC = os.path.join(ROOT, "docs", "评分实验", "评分表-评分人A.xlsx")
RATINGS = os.path.join(EVAL_DIR, "ratings.json")

spec = importlib.util.spec_from_file_location("reader", os.path.join(ROOT, "scripts", "read-rating-sheets.py"))
reader = importlib.util.module_from_spec(spec)
spec.loader.exec_module(reader)
with open(os.path.join(EVAL_DIR, "sheet-map.json"), encoding="utf-8") as handle:
    mapping = json.load(handle)["raters"]["A"]

report, ok = [], True


def check(condition, message):
    global ok
    ok = ok and bool(condition)
    report.append(("通过  " if condition else "没通过 ") + message)


work = tempfile.mkdtemp(prefix="rating-reader-test-")
backup = None
if os.path.exists(RATINGS):
    with open(RATINGS, "rb") as handle:
        backup = handle.read()
    os.remove(RATINGS)
try:
    # 1. 空表：main 应当报错并且不写文件
    code = reader.main(["read-rating-sheets.py", "A", SRC])
    check(code == 1 and not os.path.exists(RATINGS), "空表：退出码 %d，没有写 ratings.json" % code)

    # 2. 填好的表：按映射还原
    filled = os.path.join(work, "filled-A.xlsx")
    shutil.copy(SRC, filled)
    book = load_workbook(filled)
    for number, item in mapping.items():
        sheet = book["记录 %s" % number]
        for offset, address in enumerate(item["cells"]["scores"]):
            sheet[address].value = 40 + int(number) + offset * 5
        sheet[item["cells"]["advance"]].value = "是" if int(number) % 2 == 0 else "否"
        sheet[item["cells"]["reason"]].value = "测试理由 %s" % number
    book.save(filled)
    scores, problems = reader.read_rater(filled, mapping)
    check(not problems and len(scores) == 15, "填好的表：15 份都读到，问题 %d 条" % len(problems))
    mismatch = [number for number, item in mapping.items()
                if scores[item["id"]]["overall"] != 60 + int(number)
                or scores[item["id"]]["dimensions"]["专业技能"] != 40 + int(number)
                or scores[item["id"]]["dimensions"]["岗位匹配"] != 55 + int(number)
                or scores[item["id"]]["advance"] != ("是" if int(number) % 2 == 0 else "否")
                or scores[item["id"]]["reason"] != "测试理由 %s" % number]
    check(not mismatch, "分数落到了映射指定的记录上（记录 01 是 %s）" % mapping["01"]["id"])

    # 3. 填错的格子：105 分、文字、空白的“是否”
    book = load_workbook(filled)
    book["记录 03"][mapping["03"]["cells"]["scores"][4]].value = 105
    book["记录 07"][mapping["07"]["cells"]["scores"][0]].value = " eighty "
    book["记录 11"][mapping["11"]["cells"]["advance"]].value = None
    book.save(filled)
    scores, problems = reader.read_rater(filled, mapping)
    check(len(problems) == 3 and len(scores) == 12, "填错的表：报出 %d 条问题，%d 份有效" % (len(problems), len(scores)))
    check(all(tid not in scores for tid in (mapping["03"]["id"], mapping["07"]["id"], mapping["11"]["id"])), "填错的三份没有进结果")
finally:
    if backup is not None:
        with open(RATINGS, "wb") as handle:
            handle.write(backup)
    shutil.rmtree(work, ignore_errors=True)

print("\n".join(report))
sys.exit(0 if ok else 1)
