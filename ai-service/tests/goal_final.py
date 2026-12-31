"""Second evaluation batch, kept apart from the diagnosis set and prompt examples."""

from tests.goal_cases import pair

FINAL = (
    *pair(
        "C01",
        "explore",
        "想学吉他，零基础，不知道从哪开始。",
        "I want to learn guitar. I'm a beginner and don't know where to start.",
    ),
    *pair(
        "C02",
        "goal",
        "我熟悉数据库，想提高索引优化能力。跳过基础，每次 18 分钟。",
        "I know databases and want to improve index "
        "tuning. Skip basics, 18 minutes per session.",
        18,
    ),
    *pair(
        "C03",
        "goal",
        "想练餐厅点餐的法语，只练口语，今天只有六分钟。",
        "I want to practise ordering food in French. Speaking only. Six minutes today.",
        6,
        6,
    ),
    *pair(
        "C04",
        "explore",
        "考虑换工作，想了解不同职业方向，没决定去哪一行。",
        "Thinking about a career change. I'm unsure which field to choose.",
    ),
    *pair(
        "C05",
        "goal",
        "准备软件测试岗位面试，想练如何描述一次发现缺陷的经历。",
        "I want to practise describing a bug I found for a software testing job interview.",
    ),
    *pair(
        "C06",
        "goal",
        "想改善求职简历的项目描述，只写真实经历，每次十分钟。",
        "I'd like to improve the project descriptions on "
        "my CV with real experience only. Ten minutes per "
        "session.",
        10,
    ),
    *pair(
        "C07",
        "explore",
        "想做个小工具练编程，还没想好用途。",
        "I want to build a small tool to practise coding but have no idea what it should do.",
    ),
    *pair(
        "C08",
        "goal",
        "想开发本地单词卡应用，不联网，今天只有十五分钟。",
        "I want to build an offline flashcard app. No internet, only 15 minutes today.",
        15,
        15,
    ),
    *pair(
        "C09",
        "goal",
        "我想做一个文档分类工具，原文件只读，不能改动。",
        "I want a document sorting tool. Originals are read-only and must stay untouched.",
    ),
    *pair(
        "C10",
        "goal",
        "想养成午休后写日记的习惯，今天先试两分钟。",
        "I want a journalling habit after lunch. Just a two-minute trial today.",
        2,
        2,
    ),
    *pair(
        "C11",
        "goal",
        "希望恢复每天练琴的习惯，不看视频，今天只有九分钟。",
        "I want to resume a daily piano habit. No videos. Only nine minutes today.",
        9,
        9,
    ),
    *pair(
        "C12",
        "goal",
        "想整理书桌，减少桌面杂物。每次只有五分钟。",
        "I'd like to clear clutter from my desk, only five minutes per session.",
        5,
    ),
    *pair("C13", "task", "明天下午五点前寄出合同。", "Send the contract by 5 pm tomorrow."),
    *pair(
        "C14",
        "event",
        "周三早上八点到九点练琴。",
        "Practise piano from 8 am to 9 am on Wednesday.",
    ),
    *pair(
        "C15",
        "event",
        "明天 16:30 和同事沟通需求。",
        "Discuss requirements with a colleague at 16:30 tomorrow.",
    ),
)
