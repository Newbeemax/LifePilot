"""Transfer check after narrowing the role of the model. No prompt examples."""

from tests.goal_cases import pair

TRANSFER = (
    *pair(
        "D01",
        "goal",
        "准备技术面试，我想讲清楚一次线上排错的经过。",
        "I want to practise explaining how I diagnosed a "
        "production issue in a technical interview.",
    ),
    *pair(
        "D02",
        "event",
        "明晚八点半和伙伴核对预算。",
        "Check the budget with my partner tomorrow at 8:30 pm.",
    ),
    *pair("D03", "explore", "想学 Rust。", "I want to learn Rust."),
    *pair(
        "D04",
        "goal",
        "我想做个不联网的跑步记录应用。先试十分钟。",
        "I want to build an offline running log app. Ten minutes to start.",
        10,
        10,
    ),
    *pair(
        "D05",
        "goal",
        "想练英语电话预约，只练口语，只有五分钟。",
        "I want to practise making appointments by phone "
        "in English. Speaking only, just five minutes.",
        5,
        5,
    ),
    *pair(
        "D06",
        "goal",
        "想养成午饭后散步的习惯，今天很累，只走三分钟。",
        "I'd like a habit of walking after lunch. I'm tired, only three minutes today.",
        3,
        3,
    ),
    *pair("D07", "task", "周二之前提交实验记录。", "Submit the lab notes by Tuesday."),
    *pair(
        "D08",
        "goal",
        "想做个整理音乐文件的工具，原文件只读。",
        "I want to build a tool for organising music files. Originals are read-only.",
    ),
    *pair(
        "D09",
        "explore",
        "我想转行，还没决定做什么职业。",
        "I want to change careers. I'm unsure which job to choose.",
    ),
    *pair(
        "D10",
        "goal",
        "想提高表格数据分析水平，今天最多十分钟。",
        "I want to improve my spreadsheet analysis skills. At most ten minutes today.",
        10,
        10,
    ),
    *pair(
        "D11",
        "goal",
        "我想改进求职简历里的实习描述，不能虚构。",
        "I'd like to improve the internship section of my CV. Only real experience.",
    ),
    *pair(
        "D12",
        "explore",
        "想做一个个人软件项目，没想好用途。",
        "I want to build a personal software project but haven't decided what it should do.",
    ),
    *pair(
        "D13",
        "goal",
        "想开发一个借书登记工具，先花八分钟。",
        "I want to develop a book lending app. Start with eight minutes.",
        8,
    ),
    *pair(
        "D14",
        "event",
        "周六上午十点到十一点学摄影。",
        "Study photography on Saturday from 10 am to 11 am.",
    ),
    *pair(
        "D15",
        "goal",
        "我会 Java，想提高并发编程能力，跳过基础语法。",
        "I know Java and want to improve concurrent programming skills. Skip basic syntax.",
    ),
)
