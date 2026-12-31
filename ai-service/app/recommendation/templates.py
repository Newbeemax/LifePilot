"""One paired micro-action and observable check per direction. No generated commands."""

import re
from dataclasses import dataclass

from app.recommendation.policy import Context, Domain

Pair = tuple[str, str]


@dataclass(frozen=True)
class Trial:
    task: str
    evidence: str
    minutes: int
    stages: tuple[str, str]


@dataclass(frozen=True)
class Template:
    guide: str
    action: Pair
    evidence: Pair
    next_stage: Pair

    def trial(self, ctx: Context, name: str, focus: str, minutes: int) -> Trial:
        index = 0 if ctx.chinese else 1
        action = self.action
        evidence = self.evidence
        next_stage = self.next_stage
        if ctx.domain == "career" and ctx.intent == "explore":
            for pattern, exercise in ROLE_TRIALS:
                if re.search(pattern, name, re.I) and not ctx.flags.intersection(
                    {"oral", "read-only"}
                ):
                    # Preserve the suggested role while offering a task with a checkable result.
                    return Trial(
                        exercise.action[index],
                        exercise.evidence[index],
                        minutes,
                        (name, exercise.next_stage[index]),
                    )
            action = (
                "想象做一次“{focus}”，写出一个感兴趣的环节和一个疑问。",
                "Imagine trying “{focus}”. Note one appealing part and one question.",
            )
            evidence = (
                "可指出一点吸引力和一个待核实的问题。",
                "Check for one attraction and one question to investigate.",
            )
            next_stage = (
                "用一则岗位说明核对疑问",
                "Check the question against a job description",
            )
        if ctx.outcome == "use":
            action = (
                "在现有工具里试一次“{focus}”，比较操作前后的结果。用示例数据即可。",
                "Try “{focus}” once in the existing tool with "
                "sample data. Compare before and after.",
            )
            evidence = (
                "指出执行的操作和一处可观察的结果。",
                "Identify the operation and one observable result.",
            )
            next_stage = ("换一个示例复核", "Repeat with another example")
        if ctx.domain == "learning" and ctx.level == "beginner":
            # Let beginners try the skill before reflecting on it.
            action = (
                "从“{focus}”中选一个最简单的动作，试一次，再说出一个发现。",
                "Try the simplest part of “{focus}” once. Describe one thing you noticed.",
            )
            evidence = (
                "能展示或复述这次尝试，并指出一处具体细节。",
                "Show or describe the attempt and identify one specific detail.",
            )
            next_stage = ("只改变一个细节再试一次", "Change one detail and try again")
        if ctx.domain == "learning" and ctx.level == "experienced":
            action = (
                "用一个最小示例尝试“{focus}”，对照预期检查实际结果。",
                "Try “{focus}” on a small example. Compare the result with your prediction.",
            )
            evidence = (
                "能说明预期、实际结果和两者是否一致。",
                "Identify the prediction, the result and whether they match.",
            )
        if "oral" in ctx.flags:
            action = (
                "围绕“{focus}”用目标语言口述两句，第二句给一个具体例子。",
                "Speak two sentences about “{focus}” in the "
                "target language. Give an example in the second.",
            )
            evidence = (
                "不看稿再说一次，能听到一个要点和一个例子。",
                "Repeat aloud without notes. Listen for one point and one supporting example.",
            )
            next_stage = ("换个场景再口述一次", "Repeat aloud in another situation")
        if "read-only" in ctx.flags and "oral" not in ctx.flags:
            action = (
                "围绕“{focus}”手绘一组模拟输入及预期分类，只用假数据。",
                "Sketch one mock input and its expected grouping "
                "for “{focus}”. Use made-up data only.",
            )
            evidence = (
                "草图上有一条示例和对应分组，原件未被改动。",
                "The sketch pairs one sample with its group. Originals are untouched.",
            )
            next_stage = ("在模拟数据上核对分组规则", "Check grouping on mock data")
        focus = focus.rstrip("。.") or focus
        return Trial(
            action[index].format(focus=focus),
            evidence[index],
            minutes,
            (name, next_stage[index]),
        )


TEMPLATES: dict[Domain, Template] = {
    "learning": Template(
        "Offer hands-on skill paths. Focus on one tiny concept or scenario.",
        (
            "用自己的话解释“{focus}”，并举一个例子。",
            "Explain “{focus}” in your own words and give one example.",
        ),
        (
            "能给出一句解释和一个与之对应的例子。",
            "Check for one clear explanation and one matching example.",
        ),
        ("独立解决一道同类练习", "Solve a related exercise independently"),
    ),
    "career": Template(
        "Suggest specific roles when exploring. For job "
        "preparation focus on a concrete workplace skill.",
        (
            "围绕“{focus}”，用两句说明自己实际做过的事和结果。不编造数据。",
            "For “{focus}”, use two sentences to describe a real "
            "action you took and its result. Use only facts.",
        ),
        (
            "两句分别说明个人行动与可核实的结果。",
            "Identify your own contribution in one sentence "
            "and a verifiable outcome in the other.",
        ),
        ("对照目标岗位改进一个真实案例", "Refine one real example against a target role"),
    ),
    "project": Template(
        "Suggest small products. Focus on a single user operation, never installation.",
        (
            "为“{focus}”画一张纸面草图，标出一次用户操作和预期结果。",
            "Sketch “{focus}” on paper. Label one user action and its expected result.",
        ),
        (
            "草图能指出操作入口与操作后的变化。",
            "The sketch shows the control and what changes after using it.",
        ),
        ("验证一个可运行的最小功能", "Verify one working feature"),
    ),
    "habit": Template(
        "Choose an activity the person can do "
        "immediately, without setup. Focus is a short "
        "verb phrase.",
        (
            "到你选的时间，尝试“{focus}”，做一次就可以停下。",
            "At your chosen time, {focus}. Stop after one short attempt.",
        ),
        (
            "结束时能说出刚做的具体动作和停下的位置。",
            "Name what you did and the point where you stopped.",
        ),
        ("选择下一次容易坚持的时机", "Choose a cue for the next attempt"),
    ),
    "general": Template(
        "Make the focus one small concrete example of the user's intended change.",
        (
            "以“{focus}”为例，列出当前状况和希望看到的一个变化。",
            "For “{focus}”, list the current situation and one desired change.",
        ),
        (
            "能指出一组可观察的前后差异。",
            "Check that the two descriptions show one observable difference.",
        ),
        ("试行一次并对比结果", "Try one change and compare the result"),
    ),
}


@dataclass(frozen=True)
class RoleTrial:
    action: Pair
    evidence: Pair
    next_stage: Pair


ROLE_TRIALS = (
    (
        r"前端|front[ -]?end",
        RoleTrial(
            (
                "画一个搜索框的两种状态，分别表示正在搜索和没有结果。",
                "Sketch two states of a search box, loading and no results.",
            ),
            (
                "能区分等待和空结果，并标出如何重新搜索。",
                "Distinguish waiting from no matches and show how to search again.",
            ),
            ("试做一个可切换状态的组件", "Prototype a component that switches states"),
        ),
    ),
    (
        r"后端|back[ -]?end",
        RoleTrial(
            (
                "设计一次重复请求的处理规则。模拟同一条订单请求被发送两次。",
                "Design a rule for a duplicate request. Simulate sending the same order twice.",
            ),
            (
                "说明第二次请求返回什么，以及为何只生成一条订单。",
                "Explain the second response and why only one order is created.",
            ),
            ("用测试核对重复提交", "Test duplicate submissions"),
        ),
    ),
    (
        r"数据分析|data analyst",
        RoleTrial(
            (
                "两组模拟访问记录分别为 10 次访问 2 次购买、20 次访问 3 次购买。比较购买率。",
                "Compare purchase rates for two mock groups, 2 "
                "sales from 10 visits and 3 from 20.",
            ),
            (
                "得到 20% 和 15%，能解释为什么订单更多的组购买率较低。",
                "Check 20% and 15%. Explain why more sales can coincide with a lower rate.",
            ),
            ("用图表说明样本量的影响", "Show the impact of sample size in a chart"),
        ),
    ),
)
