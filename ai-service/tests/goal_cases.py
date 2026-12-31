"""Synthetic bilingual pairs. Only text and language reach the model."""

from dataclasses import dataclass


@dataclass(frozen=True)
class Case:
    key: str
    language: str
    text: str
    expected: str
    # Review limits in minutes, never embedded as hidden hints in the model input.
    per_action: int | None = None
    total: int | None = None


def pair(
    key: str, intent: str, ch: str, en: str, limit: int | None = None, total: int | None = None
) -> tuple[Case, Case]:
    return (
        Case(key + "-CH", "Chinese", ch, intent, limit, total),
        Case(key + "-EN", "English", en, intent, limit, total),
    )


CASES = (
    *pair("01", "explore", "我想学 Java。", "I want to learn Java."),
    *pair(
        "02",
        "goal",
        "我写过三年 Java，想恢复后端能力，跳过基础语法，每天最多 45 分钟。",
        "I wrote Java for three years. Help me refresh backend skills. "
        "Skip basic syntax. At most 45 minutes a day.",
        45,
    ),
    *pair(
        "03",
        "goal",
        "想练英语面试，只练口语，今天只有 15 分钟。",
        "I want to practise English interviews. Speaking only. I have just 15 minutes today.",
        15,
        15,
    ),
    *pair(
        "04",
        "explore",
        "我想转行做技术，不确定适合什么方向。",
        "I want a career in tech but don't know which path fits me.",
    ),
    *pair(
        "05",
        "goal",
        "想找数据分析师工作，先从作品集开始，每次最多 30 分钟。",
        "I want a data analyst job. Start with my portfolio, at most 30 minutes per session.",
        30,
    ),
    *pair(
        "06",
        "goal",
        "我想练行为面试，先练一次团队冲突题，今天总共 20 分钟。",
        "Help me practise behavioural interviews, starting with team "
        "conflict. Just 20 minutes in total today.",
        20,
        20,
    ),
    *pair(
        "07",
        "explore",
        "想做个自己的小软件，没想好做什么。",
        "I'd like to build a small app of my own but have no idea what to make.",
    ),
    *pair(
        "08",
        "goal",
        "我想开发离线记账工具，只在本地存储，不接云服务。",
        "I want to build an offline expense tracker. Local storage only, no cloud.",
    ),
    *pair(
        "09",
        "goal",
        "想用 Python 做照片分类工具，不能改动原始照片，每次最多 25 分钟。",
        "I want a photo organiser in Python. Never modify original "
        "photos. At most 25 minutes per session.",
        25,
    ),
    *pair("10", "task", "周五前把接口文档写完。", "Finish the API documentation by Friday."),
    *pair(
        "11",
        "event",
        "明天下午三点到四点开项目会。",
        "Project meeting tomorrow from 3 to 4 pm.",
    ),
    *pair(
        "12", "event", "明晚七点学 Java 一小时。", "Study Java tomorrow at 7 pm for one hour."
    ),
    *pair(
        "13",
        "explore",
        "想学 Java，今晚总共只有 10 分钟，先试一下。",
        "I want to learn Java. Only 10 minutes in total tonight to try it out.",
        10,
        10,
    ),
    *pair(
        "14",
        "goal",
        "想提升 SQL 查询能力，本周只有两次各 20 分钟的空档。",
        "I want to improve my SQL query skills. I have only two 20-minute slots this week.",
        20,
        40,
    ),
    *pair(
        "15",
        "goal",
        "想恢复写作习惯，今天很累，只想先试五分钟，不设截止日期。",
        "I want to get back into writing. I'm tired. Just a "
        "five-minute trial today, no deadline.",
        5,
        5,
    ),
)
