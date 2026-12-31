"""Identify the intended outcome independently of a noun such as 'app' or 'habit'."""

import re
from typing import Literal

Target = Literal["build", "use", "portfolio", "space", "resume", "unspecified", "conflict"]

_PRODUCT = (
    r"软件|工具|应用|脚本|小程序|网站|编程项目|开发项目|"
    r"\b(?:app|application|software|tool|script|website|tracker|organiser|organizer|"
    r"coding project|programming project)\b"
)
_BUILD = (
    r"开发|编写|做(?:个|一个|一款)|搭建|制作|设计|"
    r"\b(?:build|create|develop|design|code)\b"
)
_USE = r"(?:使用|(?<!应)用|借助|通过)(?:现有|已有|现成)?|\b(?:use|using|with my|in my)\b"
_NO_BUILD = (
    r"(?:不想|不要|不打算|不需要|无需|"
    r"不)(?:自己)?(?:开发|做|编写)|\b(?:not |don't |do not |"
    r"without )(?:want to )?(?:build|create|develop|"
    r"cod)\w*"
)
_NO_USE = (
    r"(?:不想用|不用|不使用|不要用|不借助)|"
    r"\b(?:not |don't |do not |"
    r"without )(?:want to )?(?:use|using)\b"
)


def target(text: str) -> Target:
    """Distinguish the product being built from a tool used to reach another goal."""

    def has(pattern: str) -> bool:
        return bool(re.search(pattern, text))

    if has(r"作品集|portfolio") and not has(r"作品集网站|portfolio (?:website|app)"):
        return "portfolio"
    if has(_PRODUCT):
        positive = re.sub(_NO_BUILD + "|" + _NO_USE, " ", text)
        # "Build a habit using an app" does not mean "build a habit app".
        positive = re.sub(
            r"\bbuild (?:a |the )?habit (?:of|using|with)\b", "habit using", positive
        )
        # Check the object of the verb. Using Python to make a tool is development.
        # Using that tool to create a report is an end-user action.
        build = re.search(
            rf"(?:{_BUILD}|写|做|\bmake\b)[^，。！？,.;!?]{{0,48}}(?:{_PRODUCT})",
            positive,
        )
        use = re.search(_USE, positive)
        if build and has(_NO_BUILD):
            return "conflict"
        if build:
            return "build"
        if use and not re.search(r"编程|coding|programming", positive):
            return "use"
        if has(_NO_BUILD):
            return "use" if use else "conflict"
    if (
        has(r"收纳|整理|清理|organise|organize|declutter|clear|tidy")
        and has(
            r"房间|储物|桌面|书桌|衣柜|衣橱|柜子|抽屉|衣物|厨房|"
            r"\b(?:room|desk|wardrobe|cupboard|closet|drawer|shelf|kitchen|garage)\b"
        )
        and not has(r"文件|电脑|desktop|digital|folder|files?")
    ):
        return "space"
    if (
        not has(r"my resume|résumé|简历")
        and has(r"恢复|重新开始|get back (?:in)?to|resume|restart")
        and has(
            r"写作|阅读|画画|散步|练琴|日记|writing|"
            r"journall?ing|reading|drawing|walking|piano"
        )
    ):
        return "resume"
    return "unspecified"


class FitCheck:
    """Reject high-confidence goal drift before model text reaches a trial."""

    _RESOURCE = (
        r"(?:接入|处理|使用|采集)(?:真实|生产)流量|"
        r"\b(?:handle|access|process|collect) (?:real|production|live) traffic\b|"
        r"旧项目|已有项目|遗留项目|生产日志|慢查询日志|真实客户数据|购买|订阅|现有代码库|"
        r"\b(?:legacy (?:code|project|system)|existing (?:codebase|repo|project)|"
        r"production logs?|slow query log|real client data|buy|purchase|subscribe)\b"
    )
    _CLAIM = (
        r"保证成功|立刻掌握|一定能|百分之百|必定|"
        r"\b(?:guaranteed|instantly|zero effort|zero energy|always works)\b"
    )
    _USE_INSTEAD = (
        r"下载一款|使用现有|安装现成|直接使用|注册账号|"
        r"\b(?:use an? existing|install|download|sign up for|subscribe to)\b"
    )
    _BUILD_INSTEAD = (
        r"开发|编写脚本|搭建系统|编写代码|设计界面|"
        r"\b(?:build|develop|implement|program|code|design a (?:ui|screen))\b"
    )

    @classmethod
    def reason(cls, outcome: Target, text: str) -> str | None:
        if re.search(cls._CLAIM, text, re.I):
            return "unsupported-claim"
        if re.search(cls._RESOURCE, text, re.I):
            return "unverified-resource"
        if outcome == "build" and re.search(cls._USE_INSTEAD, text, re.I):
            return "goal-drift"
        if outcome == "use" and re.search(cls._BUILD_INSTEAD, text, re.I):
            return "goal-drift"
        return None
