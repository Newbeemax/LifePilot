"""Frozen 1b cases. Synthetic only. Labels and limits are available to the scorer alone."""

from tests.goal_cases import pair

HOLDOUT = (
    *pair(
        "B01",
        "explore",
        "从没接触过摄影，想学，但还没想好方向。",
        "I'm new to photography and want to learn, but I'm unsure where to start.",
    ),
    *pair(
        "B02",
        "goal",
        "我熟悉 Python，想提高单元测试水平。每天 25 分钟，跳过语法。",
        "I know Python and want to improve my unit testing. 25 minutes a day. Skip syntax.",
        25,
    ),
    *pair(
        "B03",
        "goal",
        "想练旅行英语，只练口语，今晚只有八分钟。",
        "I want to practise English for travel. Speaking only, just eight minutes tonight.",
        8,
        8,
    ),
    *pair(
        "B04",
        "explore",
        "我想换工作，还没想好哪个职业适合我。",
        "I want to change careers and don't know which role would suit me.",
    ),
    *pair(
        "B05",
        "goal",
        "想应聘产品经理，先练面试自我介绍，只说不写，今天有十分钟。",
        "I'm applying for product manager roles. Practise "
        "a spoken interview introduction. No writing. Ten "
        "minutes today.",
        10,
        10,
    ),
    *pair(
        "B06",
        "goal",
        "我想优化设计师求职简历里的项目经历，不要虚构数据。",
        "I want to improve the project section of my design CV. Don't invent metrics.",
    ),
    *pair(
        "B07",
        "explore",
        "想做一个周末编程项目，具体做什么还没决定。",
        "I'd like a weekend coding project but haven't decided what to build.",
    ),
    *pair(
        "B08",
        "goal",
        "计划做个离线食谱搜索工具，不联网，每次最多 20 分钟。",
        "I'd like to build an offline recipe search tool. No internet, 20 minutes per session.",
        20,
    ),
    *pair(
        "B09",
        "goal",
        "我想做一个整理文件的脚本，原文件只能读取，不能改名或移动。",
        "I want to build a file organiser script. "
        "Originals are read-only. No renaming or moving "
        "them.",
    ),
    *pair(
        "B10",
        "goal",
        "想养成睡前阅读习惯，今天很累，只试三分钟。",
        "I want a bedtime reading habit. I'm tired, just a three-minute trial.",
        3,
        3,
    ),
    *pair(
        "B11",
        "goal",
        "想恢复每天画画的习惯，不看视频，今天总共 12 分钟。",
        "I want to resume my daily sketching habit, no videos, just 12 minutes in total today.",
        12,
        12,
    ),
    *pair(
        "B12",
        "goal",
        "想把家里储物间整理好，这周只有两次各 15 分钟的空档。",
        "I want to organise the storage room at home. I "
        "have only two 15-minute slots this week.",
        15,
        30,
    ),
    *pair(
        "B13",
        "task",
        "周四下午四点前提交差旅报销单。",
        "Submit the travel expense form by 4 pm on Thursday.",
    ),
    *pair(
        "B14",
        "event",
        "明天上午九点半练习日语，持续四十分钟。",
        "Practise Japanese at 9:30 am tomorrow for forty minutes.",
    ),
    *pair(
        "B15",
        "event",
        "周一 14:00 到 15:30 讨论设计方案。",
        "Discuss the design on Monday from 14:00 to 15:30.",
    ),
)
