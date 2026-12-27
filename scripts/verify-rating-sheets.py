# -*- coding: utf-8 -*-
"""检查 scripts/gen-rating-sheets.py 生成的评分表：内容与基准逐字一致、没有泄露档位、三份表顺序不同、
填写区和数据校验都在、行高不超限。只读，不改任何文件。

用法：python scripts/verify-rating-sheets.py    有问题时退出码为 1
"""
import json
import os
import re
import sys

from openpyxl import load_workbook

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EVAL_DIR = os.path.join(ROOT, "backend", "agent-service", "src", "test", "resources", "evaluation")
OUT_DIR = os.path.join(ROOT, "docs", "评分实验")

with open(os.path.join(EVAL_DIR, "benchmark.json"), encoding="utf-8") as handle:
    benchmark = json.load(handle)
with open(os.path.join(EVAL_DIR, "sheet-map.json"), encoding="utf-8") as handle:
    sheet_map = json.load(handle)
transcripts = {item["id"]: item for item in benchmark["transcripts"]}
labels = ["专业技能", "沟通表达", "逻辑思维", "岗位匹配", "综合分", "是否建议进入下一轮", "一句话理由"]
leak = re.compile(r"J\d+-L\d|(?<![A-Za-z])L[1-5]\b|levelName|referenceAnswer|取巧|答非所问的人设")

out, problems = [], []
orders = {}
for rater, mapping in sheet_map["raters"].items():
    path = os.path.join(OUT_DIR, "评分表-评分人%s.xlsx" % rater)
    book = load_workbook(path)
    names = book.sheetnames
    if names[0] != "填写说明" or names[1:] != ["记录 %02d" % i for i in range(1, 16)]:
        problems.append("%s 工作表名不对: %s" % (rater, names))
    if sorted(item["id"] for item in mapping.values()) != sorted(transcripts):
        problems.append("%s 的映射没有覆盖 15 份记录" % rater)
    orders[rater] = [mapping["%02d" % i]["id"] for i in range(1, 16)]
    tallest, validations = 0, 0
    for number, item in mapping.items():
        sheet = book["记录 %s" % number]
        transcript = transcripts[item["id"]]
        values = [cell.value for row in sheet.iter_rows() for cell in row if cell.value is not None]
        for value in values:
            if leak.search(str(value)):
                problems.append("%s 记录 %s 泄露了档位信息: %s" % (rater, number, value))
        # 问答正文必须与基准逐字相同，且没有参考答案
        answers = [sheet.cell(row=r, column=3).value for r in range(1, sheet.max_row + 1) if sheet.cell(row=r, column=2).value == "回答"]
        questions = [sheet.cell(row=r, column=3).value for r in range(1, sheet.max_row + 1)
                     if str(sheet.cell(row=r, column=2).value or "").startswith("第 ")]
        if answers != transcript["answers"]:
            problems.append("%s 记录 %s 的回答与基准不一致" % (rater, number))
        if len(questions) != len(transcript["answers"]):
            problems.append("%s 记录 %s 题数不对: %d" % (rater, number, len(questions)))
        for question, plan in zip(questions, benchmark["jobs"][str(transcript["jobId"])]["questions"]):
            if not question.endswith(plan["question"]) or plan["referenceAnswer"] in " ".join(str(v) for v in values):
                problems.append("%s 记录 %s 的题目或参考答案处理有误" % (rater, number))
        row_labels = {sheet.cell(row=r, column=2).value: r for r in range(1, sheet.max_row + 1)}
        if [label for label in labels if label not in row_labels] != []:
            problems.append("%s 记录 %s 缺少评分行" % (rater, number))
        cells = item["cells"]
        for address in cells["scores"] + [cells["advance"]]:
            cell = sheet[address]
            if cell.value is not None or cell.fill.fgColor.rgb[-6:] != "D6E4F0":
                problems.append("%s 记录 %s 的填写区 %s 不是空的浅蓝色" % (rater, number, address))
        if cells["reason"] != "C%d" % row_labels["一句话理由"] or cells["advance"] != "D%d" % row_labels["是否建议进入下一轮"]:
            problems.append("%s 记录 %s 的填写区位置记录有误" % (rater, number))
        validations += len(sheet.data_validations.dataValidation)
        if len(sheet.data_validations.dataValidation) != 2:
            problems.append("%s 记录 %s 的数据校验数量不对" % (rater, number))
        tallest = max(tallest, max((dim.height or 0) for dim in sheet.row_dimensions.values()))
    if tallest >= 409:
        problems.append("%s 有行高超过 Excel 上限: %.0f" % (rater, tallest))
    checklist = [book.worksheets[0].cell(row=r, column=2).value for r in range(1, book.worksheets[0].max_row + 1)]
    if [v for v in checklist if str(v).startswith("记录 ")] != ["记录 %02d" % i for i in range(1, 16)]:
        problems.append("%s 填写清单的记录数不对" % rater)
    out.append("%s：%d 个工作表，数据校验 %d 条，最高行 %.0f 磅，标题“%s”" % (
        rater, len(book.sheetnames), validations, tallest, book.worksheets[0]["B2"].value))
    out.append("   顺序 " + " ".join(orders[rater]))

for a in orders:
    for b in orders:
        if a < b and orders[a] == orders[b]:
            problems.append("%s 与 %s 的顺序相同" % (a, b))
out.append("问题: " + ("无" if not problems else "\n".join(problems)))
print("\n".join(out))
sys.exit(1 if problems else 0)
