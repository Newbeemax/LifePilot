"""Trusted starter paths for explicit goals. Never copy free input into a trial."""

import re
from dataclasses import dataclass

from app.recommendation.policy import Context
from app.recommendation.templates import Pair


@dataclass(frozen=True)
class Starter:
    title: Pair
    benefit: Pair
    focus: Pair


class Library:
    """Match a specific constraint and activity before attempting open generation."""

    @staticmethod
    def select(ctx: Context) -> Starter | None:
        if ctx.intent != "goal":
            return None
        text = ctx.text.lower()

        def has(pattern: str) -> bool:
            return re.search(pattern, text) is not None

        if "oral" in ctx.flags:
            if has(r"自我介绍|introduc") and has(r"面试|interview|job|应聘"):
                return Starter(
                    ("面试开场", "Interview opening"),
                    ("用实际经历说明你能做什么。", "Connect a real contribution to the role."),
                    ("我的职责和一次具体贡献", "my role and one specific contribution"),
                )
            if has(r"点餐|餐厅|预约|电话|旅行|order|restaurant|appoint|phone|travel"):
                return Starter(
                    ("情景对话", "Practise a request"),
                    (
                        "把请求说具体，方便对方确认。",
                        "Give the listener a detail they can confirm.",
                    ),
                    (
                        "在目标场景中提出请求并补充具体细节",
                        "a request in your chosen scenario and one detail",
                    ),
                )
            return None
        if ctx.domain == "project":
            if "read-only" in ctx.flags and has(
                r"分类|整理|归档|sort|organi[sz]|classif|group"
            ):
                return Starter(
                    ("只读分类规则", "Read-only classification"),
                    (
                        "先验证分类依据，不接触真实文件。",
                        "Test the rule without touching real files.",
                    ),
                    ("按一个属性为虚构文件分组", "grouping fictional files by one attribute"),
                )
            if "read-only" in ctx.flags:
                return None
            if has(r"应用|软件|工具|\bapp\b|\btool\b|tracker|application"):
                if has(r"搜索|查询|search|look ?up"):
                    return Starter(
                        ("搜索流程", "Prototype a search"),
                        (
                            "先核对查询与返回内容是否匹配。",
                            "Check that a query retrieves the right item.",
                        ),
                        (
                            "在示例数据中输入关键词并查看匹配项",
                            "a keyword and a matching item in local sample data",
                        ),
                    )
                if has(r"卡片|单词卡|flashcards?"):
                    return Starter(
                        ("卡片翻面", "Reveal an answer"),
                        (
                            "先验证如何从提示切换到答案。",
                            "Test the transition from prompt to answer.",
                        ),
                        (
                            "点击示例卡片显示背面的答案",
                            "tapping one sample card to show the answer",
                        ),
                    )
                if has(r"记录|登记|记账|tracker|\blog\b"):
                    return Starter(
                        ("新增一条记录", "Add one entry"),
                        (
                            "先核对保存后能否找回输入。",
                            "Check that the entry can be found after saving.",
                        ),
                        (
                            "输入一条虚构记录再从本地列表找到它",
                            "saving a fictional entry and finding it in the local list",
                        ),
                    )
                return Starter(
                    ("核心交互原型", "Prototype the main interaction"),
                    (
                        "在编码前检查操作是否产生预期结果。",
                        "Check what the user gets before building the feature.",
                    ),
                    (
                        "用户输入一条测试数据后看到的本地结果",
                        "one sample input and the local result the user sees",
                    )
                    if "offline" in ctx.flags
                    else (
                        "核心功能的一次输入与反馈",
                        "one input and the response of the main feature",
                    ),
                )
        if ctx.domain == "career":
            if has(r"面试|interview"):
                return Starter(
                    ("真实事件复盘", "Rehearse a real incident"),
                    (
                        "让面试官分清个人贡献和团队结果。",
                        "Separate your contribution from the team's outcome.",
                    ),
                    (
                        "面试题涉及的一次真实情境及自己的判断",
                        "a real situation from the interview topic and your decision",
                    ),
                )
            if has(r"简历|résumé|\bcv\b|my resume"):
                return Starter(
                    ("用事实改写一条经历", "Revise one CV entry"),
                    (
                        "用实例替代空泛的职责描述。",
                        "Replace a general duty with a concrete example.",
                    ),
                    (
                        "目标段落中一项可核实的个人贡献",
                        "one verifiable contribution in the chosen section",
                    ),
                )
        if ctx.domain == "habit" and not has(r"不想|不再|停止|戒掉|avoid|stop |quit |don't"):
            # If several activities match, leave their relationship to the model.
            if sum(has(pattern) for pattern, _ in HABITS) != 1:
                return None
            for pattern, focus in HABITS:
                if has(pattern):
                    return Starter(
                        ("最小练习", "One short repetition"),
                        (
                            "完成一次就能停，降低开始的压力。",
                            "Make starting easier by setting a small stopping point.",
                        ),
                        focus,
                    )
        return None


HABITS: tuple[tuple[str, Pair], ...] = (
    (r"日记|journal", ("用一句话记下此刻的感受", "write one sentence about how you feel")),
    (
        r"阅读|读书|reading",
        ("读一小段，回想一个细节", "read a paragraph and recall one detail"),
    ),
    (r"画画|绘画|sketch|drawing", ("画出身边一件物品的轮廓", "outline one nearby object")),
    (r"练琴|钢琴|piano", ("慢速弹一小节熟悉的旋律", "play one familiar bar slowly")),
    (r"走路|散步|\bwalk(?:ing)?\b", ("在方便的地方走一小段", "walk a short stretch nearby")),
    (r"写作|writing", ("用一句话描写一个场景", "describe one scene in a sentence")),
)
