"""Small reversible exercises. All inputs are fictional or selected by the user."""

import re

from app.recommendation.policy import Context
from app.recommendation.starter import Starter


class Exercises:
    """Match an outcome before using more general domain templates."""

    @staticmethod
    def match(ctx: Context) -> tuple[Starter, ...]:
        if ctx.flags & {"oral", "read-only"}:
            return ()
        text = ctx.text.casefold()

        def has(pattern: str) -> bool:
            return bool(re.search(pattern, text))

        if ctx.intent == "explore":
            if (
                ctx.domain == "project"
                and has(
                    r"编程|小软件|软件项目|coding|programming|software project|"
                    r"small app"
                )
                and not has(r"游戏|网站|移动端|game|website|mobile|hardware|硬件")
            ):
                return PROJECTS
            if ctx.domain == "learning":
                if has(r"摄影|拍照|photography"):
                    return COMPOSITION
                if has(r"吉他|guitar"):
                    return RHYTHM
            return ()
        if ctx.intent != "goal":
            return ()
        if ctx.outcome == "space":
            return (CLEAR_SPACE,)
        if ctx.outcome == "use" and has(r"消费|记账|支出|expense|spending|budget"):
            return (EXPENSES,)
        if ctx.outcome == "portfolio" and has(r"分析|analys|analytics"):
            return (PORTFOLIO,)
        if ctx.domain == "project":
            # Filtering on metadata and searching the body have different acceptance criteria.
            if has(r"标签|\btags?\b") and has(r"搜索|查找|筛选|检索|search|find|filter"):
                return (TAG_FILTER,)
            if has(r"借书|借阅|lending|borrow"):
                return (LENDING,)
            if has(r"习惯|打卡|habit|check.in") and not has(r"阅读器|reminder|提醒"):
                return (TRACKER,)
        if ctx.domain == "learning":
            if has(r"索引|index(?:es)? (?:optim|tun)|tune .*index"):
                return (INDEX,)
            if has(r"接口设计|恢复后端|api design|refresh backend") and not has(
                r"并发|concurren|security|安全"
            ):
                return (API,)
            if has(r"\bsql\b|表格|tabular|spreadsheet") and not has(
                r"join|联结|连接|事务|transaction|window function|窗口函数|pivot|透视"
            ):
                return (TABLE,)
        return ()


CLEAR_SPACE = Starter(
    ("清理一小块空间", "Clear one small area"),
    ("只处理眼前的物品，减少整理范围。", "Limit the decision to what is actually there."),
    ("物品归位", "Return one item"),
    (
        (
            "选一小块区域，找到一件不属于这里的物品，放回原处。没有就换一区。",
            "Choose a small area. Return one misplaced item "
            "to its usual spot. If clear, try another area.",
        ),
        ("能指出腾出的位置和物品的去向。", "Identify the freed space and where the item went."),
        ("复查同一区域是否容易保持整洁", "Check whether the area stays clear"),
    ),
)

EXPENSES = Starter(
    ("核对消费分类", "Check spending categories"),
    ("用现有工具找出分类差异。", "Check how the current tool groups purchases."),
    ("消费分类", "Expense category"),
    (
        (
            "在现有工具里查看一条消费的分类，判断是否合适。没有记录就口头给一笔虚构车费分类。",
            "Review one category in your tracker. If empty, "
            "classify a fictional bus fare aloud.",
        ),
        ("能说出消费、对应类别和归类理由。", "Name the expense, category and reason."),
        ("核对另一笔同类消费", "Compare another similar expense"),
    ),
)

PORTFOLIO = Starter(
    ("分析作品集样稿", "Draft an analysis portfolio entry"),
    (
        "用明确标注的模拟数据展示推理过程。",
        "Show your reasoning with clearly labelled synthetic data.",
    ),
    ("对比两个渠道的订单", "Compare orders across two channels"),
    (
        (
            "写一段标明模拟数据的作品集摘要。虚构订单来自 "
            "A、B、A 三次，比较渠道并注明样本局限。",
            "Draft a portfolio caption labelled synthetic. "
            "Compare three orders from A, B, A and give one "
            "limitation.",
        ),
        (
            "写明 A 有两单、B 有一单，三单不足以推断长期趋势。",
            "Report A twice and B once. Three orders cannot establish a trend.",
        ),
        ("补一张带来源说明的图表", "Add a chart with the data source"),
    ),
)

INDEX = Starter(
    ("比较索引列顺序", "Compare index column order"),
    ("用同一条查询区分索引前缀。", "Compare leading columns against the same query."),
    ("按用户筛选订单", "Filter orders by user"),
    (
        (
            "假设仅按用户查订单。比较两个复合索引，列序分别是用户、日期和日期、用户。",
            "Filter mock orders by user only. Compare two "
            "index orders, user then date and date then user.",
        ),
        (
            "指出哪一个以用户开头，并说明仍需执行计划验证性能。",
            "Identify the user-first prefix and explain why performance needs a plan check.",
        ),
        ("在模拟表上比较执行计划", "Compare plans on a sample table"),
    ),
)

API = Starter(
    ("后端接口边界", "Backend API edge cases"),
    (
        "从返回结果判断接口能否区分两种情况。",
        "Check whether clients can distinguish two outcomes.",
    ),
    ("按编号查订单", "Look up an order by ID"),
    (
        (
            "假设只有订单 7。为查询 7 和 8 分别设计一个 HTTP 响应。",
            "Assume only order 7 exists. Design HTTP responses for looking up 7 and 8.",
        ),
        (
            "能区分成功返回订单和未找到，例如 200 与 404。",
            "Distinguish a returned order from a missing one, for example 200 and 404.",
        ),
        ("用目标语言添加两条接口测试", "Add two API tests in your chosen language"),
    ),
)

TABLE = Starter(
    ("按组汇总", "Aggregate by group"),
    ("手算对照值可以发现漏行。", "A hand-calculated total helps catch dropped rows."),
    ("三行模拟数据", "Three synthetic rows"),
    (
        (
            "用目标工具或伪代码按类别汇总三行模拟数据，A 2、B 4、A 3。",
            "Group and sum three mock rows in your chosen "
            "tool or pseudocode. Use A 2, B 4, A 3.",
        ),
        ("结果为 A 5、B 4，合计 9。", "Check A totals 5 and B totals 4, for 9 overall."),
        ("增加一行空值并决定处理规则", "Add a missing value and choose a handling rule"),
    ),
)

LENDING = Starter(
    ("借阅状态原型", "Prototype book loans"),
    ("验证同一本书能否重复借出。", "Check the duplicate loan rule."),
    ("同一本书的两次借阅", "Two loans of the same book"),
    (
        (
            "画出一本在架图书被借走后，第二次点击借阅时的界面。",
            "Sketch a book checkout and a second attempt while the book is on loan.",
        ),
        (
            "第一次显示已借出，第二次没有生成重复记录。",
            "The first loan changes availability. The second creates no duplicate.",
        ),
        ("加入归还操作", "Add a return action"),
    ),
)

TRACKER = Starter(
    ("打卡状态原型", "Prototype a check-in"),
    ("先明确重复操作怎样影响当天记录。", "Specify what a second tap does to the day's entry."),
    ("一天内的两次打卡", "Two taps on one day"),
    (
        (
            "用一个虚构习惯画出当天第一次和第二次点击打卡后的本地状态。",
            "Sketch the local state after two check-in taps on one day for a fictional habit.",
        ),
        (
            "能看出第二次点击是撤销还是忽略，不会重复计数。",
            "Show whether the second tap undoes or ignores the action without double counting.",
        ),
        ("实现单日记录并验证重复点击", "Test repeat taps on a single daily entry"),
    ),
)

PROJECTS = (
    TRACKER,
    Starter(
        ("离线文本搜索器", "Offline text finder"),
        ("练习筛选和无结果处理。", "Practise filtering and empty results."),
        ("本地关键词搜索", "Local keyword search"),
        (
            (
                "用 cat、car 两个词画出分别搜索 ca 和 z 的结果。",
                "Sketch a search for ca and z over two entries, cat and car.",
            ),
            ("ca 命中两项，z 显示空结果。", "Check ca finds both and z finds neither."),
            ("实现一次本地筛选", "Implement a local filter"),
        ),
    ),
)

COMPOSITION = (
    Starter(
        ("取景与构图", "Framing a subject"),
        ("从不同角度观察背景变化。", "See how viewpoint affects the background."),
        ("主体和背景", "Subject and background"),
        (
            (
                "用手指取景，选一个可见物体，左右移动观察背景。",
                "Frame a visible subject with your fingers and shift sideways.",
            ),
            (
                "描述一个进入或离开画面的细节。",
                "Name a detail that enters or leaves the frame.",
            ),
            ("选一个干扰更少的构图", "Choose the less cluttered composition"),
        ),
    ),
    Starter(
        ("光影观察", "Light and shadow"),
        ("用明暗区分物体表面。", "Observe how light separates surfaces."),
        ("明暗对比", "Contrast"),
        (
            (
                "观察手掌，慢慢转动它，比较两个角度的明暗。",
                "Turn your palm slowly. Compare the light from two angles.",
            ),
            ("指出一处变亮或变暗的区域。", "Point out a lighter or darker area."),
            ("比较不同光线下的轮廓", "Compare outlines under different light"),
        ),
    ),
)

RHYTHM = (
    Starter(
        ("吉他节奏伴奏", "Guitar accompaniment"),
        ("先练稳定节拍，无需乐器。", "Practise keeping time without an instrument."),
        ("四拍重音", "Four-beat accent"),
        (
            (
                "用手打两组四拍，每组第一拍稍重。",
                "Tap two groups of four with a stronger first beat.",
            ),
            ("八拍中第 1 和第 5 拍更响。", "Hear accents on beats one and five."),
            ("用相同节拍模拟扫弦", "Mime strumming to the beat"),
        ),
    ),
    Starter(
        ("吉他旋律听辨", "Guitar melody by ear"),
        ("先分辨音高走向。", "Recognise changes in pitch."),
        ("旋律走向", "Pitch contour"),
        (
            (
                "哼三个音，先升高再回到起点，重复一次。",
                "Hum three notes going up and back to the starting pitch. Repeat once.",
            ),
            (
                "两次都能听出中间最高，首尾等高。",
                "Listen for matching outer notes and a higher middle note both times.",
            ),
            ("尝试在一根弦上找出对应的音", "Try matching the notes on a single string"),
        ),
    ),
)


TAG_FILTER = Starter(
    ("按标签筛选", "Filter by tag"),
    ("用一个反例区分标签匹配和正文搜索。", "Distinguish a tag match from a text match."),
    ("同一个词分别作为标签和正文", "One term as metadata and text"),
    (
        (
            "画出筛选结果。示例 A 带“旅行”标签，B 只在正文提到“旅行”。按“旅行”标签筛选。",
            "Sketch a tag filter. Item A has the travel tag. "
            "B mentions travel only in its text. Filter by "
            "the travel tag.",
        ),
        ("结果只显示 A，并能说明排除 B 的原因。", "Only A appears. Explain why B is excluded."),
        ("验证多标签情况", "Test an item with multiple tags"),
    ),
)
