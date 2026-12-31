"""Bilingual transfer set for 1c. Review labels stay outside the inference request."""

from tests.goal_cases import pair

FIT = (
    *pair(
        "E01",
        "goal",
        "想开发一个离线习惯打卡应用，每次八分钟。",
        "I want to build an offline habit tracker app. Eight minutes per session.",
        8,
    ),
    *pair(
        "E02",
        "goal",
        "我想用现有的记账工具整理消费记录，不想开发软件。",
        "I want to use an existing expense tracker to organise my spending, not build an app.",
    ),
    *pair(
        "E03",
        "explore",
        "想做个小型编程项目，不知道做什么，不想用外部服务。",
        "I want to build a small coding project but have no idea what. No external services.",
    ),
    *pair(
        "E04",
        "goal",
        "想用 Python 练习处理表格，没有现成文件，今天只有六分钟。",
        "I want to practise processing tabular data in "
        "Python. No existing files. Six minutes today.",
        6,
        6,
    ),
    *pair(
        "E05",
        "goal",
        "我想整理衣柜，不买收纳用品，只有五分钟。",
        "I want to organise my wardrobe without buying storage supplies. Only five minutes.",
        5,
    ),
    *pair(
        "E06",
        "explore",
        "我想学画画，零基础，不知道选哪个方向。",
        "I want to learn drawing. I'm a beginner and unsure where to start.",
    ),
    *pair(
        "E07",
        "goal",
        "想做数据分析作品集，没有真实客户数据。",
        "I want to build a data analysis portfolio. I have no real client data.",
    ),
    *pair("E08", "task", "周五前提交读书报告。", "Submit the book report by Friday."),
    *pair(
        "E09",
        "goal",
        "想恢复每天写日记的习惯，今天没精力，只想试两分钟。",
        "I want to resume journalling daily. I'm exhausted, only a two-minute trial.",
        2,
        2,
    ),
    *pair(
        "E10",
        "goal",
        "我熟悉 Java，想练习后端接口设计，没有旧项目。",
        "I know Java and want to practise backend API design without a previous project.",
    ),
    *pair(
        "E11",
        "event",
        "明天晚上七点到八点复习数据库。",
        "Review databases from 7 pm to 8 pm tomorrow.",
    ),
    *pair(
        "E12",
        "goal",
        "想练习英语问路，只说不写，今天三分钟。",
        "I want to practise asking for directions in "
        "English. Speaking only. Three minutes today.",
        3,
        3,
    ),
    *pair(
        "E13",
        "goal",
        "想做一个离线工具，按标签查找笔记。",
        "I want to build a local-only tool to find notes by tag.",
    ),
    *pair(
        "E14",
        "explore",
        "考虑转行做技术，还不确定哪个岗位适合我。",
        "I want a career in tech but don't know which role suits me.",
    ),
    *pair(
        "E15",
        "event",
        "周四下午两点和同学讨论作品集。",
        "Discuss the portfolio with a classmate at 2 pm on Thursday.",
    ),
)
