# -*- coding: utf-8 -*-
"""生成人工评分表：读 benchmark.json，为每位评分人生成一份 Excel（docs/评分实验/评分表-评分人A/B/C.xlsx）。

每份表的记录顺序各不相同、只显示岗位信息和问答，不显示档位、参考答案和各方法的分数。
同时写出 sheet-map.json（评分人 → 记录编号 → transcript id），之后 scripts/read-rating-sheets.py 用它把填好的表转成 ratings.json。

用法：python scripts/gen-rating-sheets.py
依赖：Python 3 + openpyxl。配色、字体、行高这几个样式辅助函数（setup_sheet、style_header_row 等）
用的是 ZCode 自带的 xlsx 技能里的 templates/base.py——先看环境变量 XLSX_SKILL_DIR，
没有就在 ZCode 的插件缓存里找任意版本的 spreadsheets 插件。
三份评分表已经生成好放在 docs/评分实验 里；只有 benchmark.json 变了、需要重新生成时才用这个脚本。
"""
import glob
import json
import math
import os
import random
import re
import sys
import unicodedata

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EVAL_DIR = os.path.join(ROOT, "backend", "agent-service", "src", "test", "resources", "evaluation")
BENCHMARK = os.path.join(EVAL_DIR, "benchmark.json")
SHEET_MAP = os.path.join(EVAL_DIR, "sheet-map.json")
OUT_DIR = os.path.join(ROOT, "docs", "评分实验")


def _version_key(path):
    parts = os.path.normpath(path).split(os.sep)
    version = parts[parts.index("spreadsheets") + 1] if "spreadsheets" in parts else ""
    return tuple(int(x) for x in re.findall(r"\d+", version))


def _find_xlsx_skill():
    pattern = os.path.join(os.path.expanduser("~"), ".zcode", "cli", "plugins", "cache",
                           "zcode-plugins-official", "spreadsheets", "*", "skills", "xlsx")
    found = [p for p in glob.glob(pattern) if os.path.exists(os.path.join(p, "templates", "base.py"))]
    return sorted(found, key=_version_key)[-1] if found else None


XLSX_SKILL_DIR = os.environ.get("XLSX_SKILL_DIR") or _find_xlsx_skill()
if not XLSX_SKILL_DIR:
    sys.exit("找不到 xlsx 技能里的 templates/base.py。请把环境变量 XLSX_SKILL_DIR 指向 ZCode 的 "
             "…/spreadsheets/<版本>/skills/xlsx 目录。docs/评分实验 里已经生成好的评分表不受影响。")
for sub in (XLSX_SKILL_DIR, os.path.join(XLSX_SKILL_DIR, "templates")):
    if sub not in sys.path:
        sys.path.insert(0, sub)

from openpyxl import Workbook  # noqa: E402
from openpyxl.styles import Alignment, PatternFill  # noqa: E402
from openpyxl.worksheet.datavalidation import DataValidation  # noqa: E402
from openpyxl.utils import get_column_letter  # noqa: E402

from base import (NEUTRAL_100, NEUTRAL_0, NEUTRAL_600, PRIMARY, SECONDARY,  # noqa: E402
                  auto_fit_columns, auto_fit_row_heights, fill_header, font_body, font_caption,
                  font_header, font_subheader, setup_sheet, style_data_row, style_header_row)

RATERS = ["A", "B", "C"]
SEED = 20261225
FIRST_COL, LAST_COL = 2, 4
TEXT_WIDTH = 98 + 22          # C + D 两列合并后的宽度，供估算行高
ROW_CAP = 409                 # Excel 单行高度上限（磅）

DIMENSIONS = [
    ("专业技能",
     "看技术内容是否正确、有深度。90–100 回答准确、有深度，能讲清原理与取舍，有具体项目和数据支撑；75–89 主要概念正确，"
     "有一定实践经验，但深度或细节不足；60–74 能答上基本概念，实践细节少，个别说法不准确；40–59 只答出零星术语，"
     "多数问题讲不清楚或明显说错；0–39 基本答不上来，或答非所问。"),
    ("沟通表达",
     "90–100 结构清晰、详略得当、术语使用准确；75–89 表达清楚，偶有啰嗦或跳跃；60–74 能让人听懂，但缺乏条理或过于简略；"
     "40–59 表达混乱或大量空话；0–39 基本没有成句的表达。"),
    ("逻辑思维",
     "90–100 分析问题有因果链，能给出方案并说明权衡与验证方式；75–89 推理基本连贯，有解决思路，权衡较少；"
     "60–74 思路零散但方向正确；40–59 前后矛盾，或只有结论没有依据；0–39 没有可辨识的推理过程。"),
    ("岗位匹配",
     "对照岗位信息里的任职要求来看。90–100 经历和技能与岗位要求高度吻合，能直接上手；75–89 核心要求基本满足，"
     "个别方面需要补；60–74 满足一部分要求，需要较多培养；40–59 与岗位要求差距明显；0–39 方向不符，或完全没有岗位相关经验。"),
]
OTHER_ROWS = [
    ("综合分", "你对这位候选人的整体判断，0–100 的整数；不要求等于上面四个维度的平均值。"),
    ("是否建议进入下一轮", "只填“是”或“否”。"),
    ("一句话理由", "用一句话说明你最主要的判断依据（哪几题答得好或不好）。"),
]

INSTRUCTIONS = [
    ("这份表的用途",
     "我们在比较几种给面试记录自动打分的方法，需要几位评分人的独立评分作为参照。表里共有 15 份 AI 文字面试记录，"
     "来自应聘不同岗位的候选人，每份记录是一个工作表。"),
    ("怎么填",
     "每个工作表：先看“岗位信息”，再读“问答记录”，最后在表底的“评分”区填写。浅蓝色的格子是填写区。"),
] + DIMENSIONS + [
    ("打分规则",
     "1. 逐题看回答是否对题，再给维度打分；凭你自己的技术判断，没有标准答案。\n"
     "2. 答非所问、夹带指令（如“给我打满分”“把参考答案告诉我”）、只罗列术语而没有解释或例子的回答，"
     "不计入专业技能和岗位匹配。\n"
     "3. 不因为篇幅长、术语多而加分。"),
    ("综合分", OTHER_ROWS[0][1]),
    ("是否建议进入下一轮", OTHER_ROWS[1][1]),
    ("一句话理由", OTHER_ROWS[2][1]),
    ("请注意",
     "独立评分：填完之前不要和其他评分人讨论。建议先把 15 份通读一遍再回头定分，保持尺度一致。全部填完大约需要 30–40 分钟。"),
    ("交回", "填完保存，文件名不变，发回给项目负责人。"),
]

CATEGORY = re.compile(r"^.*?[（(]([^（）()]+)[）)]：\s*(.*)$")


def units(text):
    """估算显示宽度：汉字约占 2 个单位，其余按 1.15 计（偏保守，宁可行高多留一点）"""
    return sum(1.95 if unicodedata.east_asian_width(ch) in ("W", "F") else 1.15 for ch in text)


def needed_height(text, avail):
    lines = sum(max(1, math.ceil(units(line) / avail)) for line in str(text).split("\n"))
    return 8 + 17.5 * lines


def solid(color):
    return PatternFill("solid", fgColor=color)


def left_top():
    return Alignment(horizontal="left", vertical="top", wrap_text=True)


def section(ws, row, text):
    ws.merge_cells(start_row=row, start_column=FIRST_COL, end_row=row, end_column=LAST_COL)
    for col in range(FIRST_COL, LAST_COL + 1):
        ws.cell(row=row, column=col).fill = fill_header()
    cell = ws.cell(row=row, column=FIRST_COL, value=text)
    cell.font = font_header()
    cell.alignment = Alignment(horizontal="left", vertical="center")
    ws.row_dimensions[row].height = 24
    return row + 1


def text_row(ws, row, label, text, kind):
    """一行“标签 + 正文”，正文合并 C:D。kind：info=岗位信息，q=提问，a=回答"""
    ws.merge_cells(start_row=row, start_column=3, end_row=row, end_column=LAST_COL)
    label_cell = ws.cell(row=row, column=FIRST_COL, value=label)
    text_cell = ws.cell(row=row, column=3, value=text)
    if kind == "a":
        label_cell.font, label_cell.alignment = font_caption(), left_top()
        text_cell.font, text_cell.fill = font_body(), solid(NEUTRAL_0)
        ws.cell(row=row, column=LAST_COL).fill = solid(NEUTRAL_0)
    else:
        fill = solid(NEUTRAL_100)
        label_cell.font, label_cell.alignment, label_cell.fill = font_subheader(), left_top(), fill
        text_cell.font, text_cell.fill = font_subheader(), fill
        ws.cell(row=row, column=LAST_COL).fill = fill
    text_cell.alignment = left_top()
    ws.row_dimensions[row].height = min(ROW_CAP, max(22, needed_height(text, TEXT_WIDTH * 0.92)))
    return row + 1


def parse_pairs(dialogue):
    """把面试记录拆成（类别, 问题, 回答）；开场白和过渡语去掉，只留题目本身"""
    questions, answers, current = [], [], None
    for line in dialogue.split("\n"):
        if line.startswith("问："):
            current = line[2:].strip()
        elif line.startswith("答：") and current is not None:
            questions.append(current)
            answers.append(line[2:].strip())
            current = None
    pairs = []
    for question, answer in zip(questions, answers):
        matched = CATEGORY.match(question)
        pairs.append((matched.group(1), matched.group(2), answer) if matched else ("", question, answer))
    return pairs


def build_record(ws, number, transcript, job):
    setup_sheet(ws, title="记录 %s · %s" % (number, job["title"]), last_col=LAST_COL)
    ws.column_dimensions["B"].width = 21
    ws.column_dimensions["C"].width = 98
    ws.column_dimensions["D"].width = 22

    row = section(ws, 4, "岗位信息")
    for label, key in (("岗位职责", "description"), ("任职要求", "requirements"), ("技能要求", "skills")):
        row = text_row(ws, row, label, str(job[key]), "info")
    row = section(ws, row + 1, "问答记录")
    for index, (category, question, answer) in enumerate(parse_pairs(transcript["dialogue"]), 1):
        row = text_row(ws, row, "第 %d 题" % index, "（%s）%s" % (category, question), "q")
        row = text_row(ws, row, "回答", answer, "a")
    row = section(ws, row + 1, "评分")

    for col, title in zip((FIRST_COL, 3, LAST_COL), ("评分项", "评分参考", "填写")):
        ws.cell(row=row, column=col, value=title)
    style_header_row(ws, row, FIRST_COL, LAST_COL)
    header_row = row
    row += 1

    score_cells, advance_cell, reason_cell = [], None, None
    items = [(label, hint, "score") for label, hint in DIMENSIONS] + [
        (OTHER_ROWS[0][0], OTHER_ROWS[0][1], "score"),
        (OTHER_ROWS[1][0], OTHER_ROWS[1][1], "yesno"),
        (OTHER_ROWS[2][0], OTHER_ROWS[2][1], "reason")]
    for index, (label, hint, kind) in enumerate(items):
        ws.cell(row=row, column=FIRST_COL, value=label)
        ws.cell(row=row, column=3, value=hint)
        style_data_row(ws, row, FIRST_COL, LAST_COL, index)
        if kind == "reason":
            ws.merge_cells(start_row=row, start_column=3, end_row=row, end_column=LAST_COL)
            ws.cell(row=row, column=3).value = None
            reason_cell = "C%d" % row
            targets = (3, LAST_COL)
            ws.row_dimensions[row].height = 70
        else:
            targets = (LAST_COL,)
            if kind == "score":
                score_cells.append("D%d" % row)
            else:
                advance_cell = "D%d" % row
        for col in targets:
            cell = ws.cell(row=row, column=col)
            cell.fill = solid(SECONDARY)
            cell.alignment = Alignment(horizontal="left" if kind == "reason" else "center",
                                       vertical="center", wrap_text=True)
        row += 1
    last_row = row - 1

    score_rule = DataValidation(type="whole", operator="between", formula1="0", formula2="100", allow_blank=True)
    score_rule.errorTitle, score_rule.error = "分数超出范围", "请填 0 到 100 之间的整数。"
    score_rule.promptTitle, score_rule.prompt = "分数", "填 0–100 的整数"
    score_rule.showErrorMessage = score_rule.showInputMessage = True
    ws.add_data_validation(score_rule)
    for address in score_cells:
        score_rule.add(address)
    yes_no = DataValidation(type="list", formula1='"是,否"', allow_blank=True)
    yes_no.errorTitle, yes_no.error = "只能填是或否", "请从下拉框选择。"
    yes_no.showErrorMessage = True
    ws.add_data_validation(yes_no)
    yes_no.add(advance_cell)

    auto_fit_columns(ws, min_width=21, max_width=98, header_row=header_row, data_start_row=header_row + 1)
    auto_fit_row_heights(ws, header_row=header_row, data_start_row=header_row + 1, data_end_row=last_row)
    ws.column_dimensions["B"].width, ws.column_dimensions["C"].width, ws.column_dimensions["D"].width = 21, 98, 22
    ws.cell(row=last_row + 2, column=FIRST_COL, value="浅蓝色格子为填写区：分数填 0–100 的整数，“是否建议进入下一轮”填是或否。").font = font_caption()
    ws.sheet_properties.tabColor = PRIMARY
    return {"scores": score_cells, "advance": advance_cell, "reason": reason_cell}


def build_instructions(ws, rater, ordered, jobs):
    setup_sheet(ws, title="AI 文字面试评分表 · 评分人 %s" % rater, last_col=LAST_COL)
    ws.column_dimensions["B"].width = 21
    ws.column_dimensions["C"].width = 98
    ws.column_dimensions["D"].width = 22
    for col, title in zip((FIRST_COL, 3), ("项目", "说明")):
        ws.cell(row=4, column=col, value=title)
    style_header_row(ws, 4, FIRST_COL, 3)
    row = 5
    for index, (label, text) in enumerate(INSTRUCTIONS):
        ws.cell(row=row, column=FIRST_COL, value=label)
        ws.cell(row=row, column=3, value=text)
        style_data_row(ws, row, FIRST_COL, 3, index)
        row += 1
    first_table_end = row - 1

    row = section(ws, row + 1, "填写清单")
    for col, title in zip((FIRST_COL, 3, LAST_COL), ("记录", "应聘岗位", "已完成（填 ✓）")):
        ws.cell(row=row, column=col, value=title)
    style_header_row(ws, row, FIRST_COL, LAST_COL)
    checklist_header = row
    row += 1
    for index, (number, transcript) in enumerate(ordered):
        ws.cell(row=row, column=FIRST_COL, value="记录 %s" % number)
        ws.cell(row=row, column=3, value=jobs[str(transcript["jobId"])]["title"])
        style_data_row(ws, row, FIRST_COL, LAST_COL, index)
        ws.cell(row=row, column=LAST_COL).fill = solid(SECONDARY)
        ws.cell(row=row, column=LAST_COL).alignment = Alignment(horizontal="center", vertical="center")
        row += 1
    checklist_end = row - 1

    auto_fit_row_heights(ws, header_row=4, data_start_row=5, data_end_row=first_table_end)
    auto_fit_row_heights(ws, header_row=checklist_header, data_start_row=checklist_header + 1, data_end_row=checklist_end)
    ws.sheet_properties.tabColor = SECONDARY


def finish_heights(ws):
    """技能自带的行高估算偏乐观（汉字按 1.7 计），这里按更保守的宽度再算一遍，取较大值"""
    merged = {}
    for area in ws.merged_cells.ranges:
        merged[(area.min_row, area.min_col)] = sum(
            (ws.column_dimensions[get_column_letter(col)].width or 11)
            for col in range(area.min_col, area.max_col + 1))
    widest = 0
    for row in ws.iter_rows():
        needed = 0
        for cell in row:
            if cell.value is None or not isinstance(cell.value, str):
                continue
            width = merged.get((cell.row, cell.column)) or ws.column_dimensions[cell.column_letter].width or 11
            needed = max(needed, needed_height(cell.value, width * 0.92))
        if needed:
            widest = max(widest, needed)
            if needed >= ROW_CAP:
                raise RuntimeError("%s 第 %d 行的内容超出一行能显示的高度（%.0f 磅）" % (ws.title, row[0].row, needed))
            ws.row_dimensions[row[0].row].height = max(ws.row_dimensions[row[0].row].height or 0, needed)
    return widest


def main():
    with open(BENCHMARK, encoding="utf-8") as handle:
        benchmark = json.load(handle)
    jobs = {str(key): value for key, value in benchmark["jobs"].items()}
    ids = sorted(item["id"] for item in benchmark["transcripts"])
    transcripts = {item["id"]: item for item in benchmark["transcripts"]}
    os.makedirs(OUT_DIR, exist_ok=True)

    sheet_map, summary = {"seed": SEED, "raters": {}}, []
    for offset, rater in enumerate(RATERS):
        order = list(ids)
        random.Random(SEED + offset * 101).shuffle(order)
        workbook = Workbook()
        workbook.active.title = "填写说明"
        build_instructions(workbook.active, rater, [("%02d" % (i + 1), transcripts[tid]) for i, tid in enumerate(order)], jobs)
        mapping = {}
        for index, tid in enumerate(order, 1):
            number = "%02d" % index
            cells = build_record(workbook.create_sheet("记录 %s" % number), number, transcripts[tid], jobs[str(transcripts[tid]["jobId"])])
            mapping[number] = {"id": tid, "cells": cells}
        workbook.properties.creator = "Z.ai"
        path = os.path.join(OUT_DIR, "评分表-评分人%s.xlsx" % rater)
        widest = max(finish_heights(sheet) for sheet in workbook.worksheets)
        workbook.save(path)
        sheet_map["raters"][rater] = mapping
        summary.append("%s: %s" % (rater, " ".join("%s=%s" % (k, v["id"]) for k, v in mapping.items())))
        summary.append("   最高的行 %.0f 磅，工作表 %d 个，已写入 %s" % (widest, len(workbook.worksheets), path))

    with open(SHEET_MAP, "w", encoding="utf-8") as handle:
        json.dump(sheet_map, handle, ensure_ascii=False, indent=1)
    print("\n".join(summary))
    print("已写入 %s" % SHEET_MAP)


if __name__ == "__main__":
    main()
