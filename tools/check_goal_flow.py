"""Exercise goal previews against a disposable, unregistered Windows installation."""

import argparse
import os
import socket
import subprocess
import tempfile
import time
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

from check_windows_installer import DesktopFixture, install

ROOT = Path(__file__).resolve().parents[1]


class GoalFixture(DesktopFixture):
    """Use only the bundled runtime. The temporary account uses UTC."""

    def __init__(self, home, setup):
        program = home / "program"
        install(setup, program)
        rt = program / "runtime"
        super().__init__(home / "runtime", rt / "jre/bin/java.exe", rt / "mysql")
        self.command[2] = str(rt / "lifepilot.jar")
        self.env["LIFEPILOT_MIGRATIONS_DIR"] = str(rt / "db")
        self.env["PATH"] = os.path.join(os.environ["SystemRoot"], "System32")
        self.env["LOCALAPPDATA"] = str(home)
        self.key = ""

    def action(self, op, **kw):
        view = self.call("POST", "/api/v1/goal-previews", dict(id=self.key, action=op, **kw))
        assert len(view) == 12, list(view)
        for _ in range(90):
            if view["status"] != "pending":
                break
            time.sleep(0.45)
            view = self.call("POST", "/api/v1/goal-previews", dict(id=self.key, action="poll"))
        return view

    def tasks(self):
        return self.call("GET", "/api/v1/tasks")["items"]

    def plan(self, day):
        return self.call("GET", "/api/v1/plans/" + day)["days"][0]

    def login(self):
        process = self.launch()
        self.cookie = ""
        try:
            for _ in range(420):
                if process.poll() is not None:
                    raise RuntimeError("startup")
                try:
                    if self.call("GET", "/actuator/health/readiness")["status"] == "UP":
                        break
                except (OSError, RuntimeError):
                    time.sleep(0.4)
            else:
                raise TimeoutError("Readiness timeout")
            self.call(
                "POST", "/api/v1/sessions", {"username": "fixture", "password": self.password}
            )
            return process
        except BaseException:
            process.stdin.close()
            process.wait(timeout=60)
            raise

    def verify_goals(self, live):
        d1, d2 = [
            (datetime.now(UTC).date() + timedelta(days=x)).isoformat() for x in (1, 2)
        ]
        p = self.login()
        try:
            self.key = str(uuid.uuid4())
            a = self.action("start", text="我想学 Java", goalId="")
            print("First response", a["status"], a["source"], len(a["choices"]), flush=True)
            if live:
                assert a["status"] == "choices" and len(a["choices"]) == 2
                b = self.action("choose", index=1, token=a["token"])
                print("Selected second direction", b["status"], len(b["steps"]), flush=True)
                assert b["status"] == "route" and b["stages"][0] == a["choices"][1]["name"]
                assert self.action("save", token=a["token"])["status"] == "expired"
            else:
                assert a["status"] == "manual"
            assert self.action("cancel")["status"] == "cancelled" and not self.tasks()
            assert not self.action("catalog", cursor="")["catalog"]
            self.key = str(uuid.uuid4())
            if live:
                top = self.action(
                    "start", text="I want to improve my English presentation skills", goalId=""
                )
                print("Local provider", top["source"], top["intent"], flush=True)
                assert top["source"] == "model" and top["choices"]
                a = self.action("choose", index=0, token=top["token"])
                assert a["status"] == "route"
                print("Expansion", len(a["steps"]), flush=True)
            else:
                a = self.action("manual", text="Workspace", goalId="")
            draft = dict(
                mode="actions",
                title="Practice",
                stage="First week",
                steps=[
                    dict(title="Draft", evidence="Outline", minutes=30),
                    dict(title="Rehearse", evidence="One example", minutes=25),
                ],
                hours=[dict(day=d, start="10:00", end="10:30") for d in [d1, d2]],
            )
            # A rejected preview must rotate credentials safely and leave the token usable.
            try:
                self.action("review", token=a["token"])
            except RuntimeError as error:
                assert str(error).endswith("(422)")
            else:
                raise AssertionError("Accepted a review without a draft")
            review = self.action("review", token=a["token"], draft=draft)
            assert [s["day"] for s in review["slots"]] == [d1, d2] and not self.tasks()
            repeat = self.action("review", token=review["token"], draft=draft)
            assert (
                self.action("save", token=review["token"])["status"] == "expired"
                and not self.tasks()
            )
            token = repeat["token"]
            for _ in range(2):
                assert self.action("save", token=token)["status"] == "saved"
            assert len(self.tasks()) == 3 and not self.plan(d1)["items"]
            for _ in range(2):
                assert self.action("day", token=token, day=d1)["confirmed"] == [d1]
            assert self.plan(d1)["revision"] == 1 and not self.plan(d2)["items"]
            assert self.plan(d1)["items"][0]["taskId"] == self.tasks()[1]["id"]
            g = self.action("catalog", cursor="")["catalog"]
            assert len(g) == 1 and g[0]["actions"] == 2
            self.action("cancel")
            self.key = str(uuid.uuid4())
            a = self.action("manual", text="Independent", goalId="")
            trial = self.action(
                "review",
                token=a["token"],
                draft=dict(
                    mode="trial", title="", stage="", steps=draft["steps"][:1], hours=[]
                ),
            )
            self.action("save", token=trial["token"])
            assert (
                len(self.tasks()) == 4
                and len(self.action("catalog", cursor="")["catalog"]) == 1
            )
            self.key = str(uuid.uuid4())
            a = self.action("manual", text="Later", goalId="")
            bare = self.action(
                "review",
                token=a["token"],
                draft=dict(mode="goal", title="Later", stage="", steps=[], hours=[]),
            )
            for _ in range(2):
                self.action("save", token=bare["token"])
            assert (
                len(self.tasks()) == 4
                and len(self.action("catalog", cursor="")["catalog"]) == 2
            )
            print(
                "PASS cancel, retries, goal only, standalone task, daily confirmations",
                flush=True,
            )
        finally:
            p.stdin.close()
            p.wait(timeout=60)
        p = self.login()
        try:
            assert (
                len(self.tasks()) == 4
                and len(self.action("catalog", cursor="")["catalog"]) == 2
            )
            assert len(self.plan(d1)["items"]) == 1 and not self.plan(d2)["items"]
            print("PASS restart preserves goals, tasks, plans", flush=True)
            self.verify_schedule()
        finally:
            p.stdin.close()
            p.wait(timeout=60)
        p = self.login()
        try:
            assert len(self.plan(d1)["items"]) == 2 and len(self.plan(d2)["items"]) == 2
            print("PASS restart preserves dates, times and original reservations", flush=True)
        finally:
            p.stdin.close()
            p.wait(timeout=60)

    def verify_schedule(self):
        dates = [(datetime.now(UTC).date() + timedelta(days=i)).isoformat() for i in range(1, 15)]
        draft = dict(
            mode="actions", title="PTE 14 days", stage="Mock practice",
            steps=[dict(title=f"Exercise {i}", evidence=f"Score {i}", minutes=45) for i in range(14)],
            hours=[dict(day=d, start="10:00", end="13:00") for d in dates],
        )
        self.key = str(uuid.uuid4())
        initial = self.action("manual", text="PTE", goalId="")
        proposal = self.action("review", token=initial["token"], draft=draft)
        assert [s["day"] for s in proposal["slots"]] == dates
        assert proposal["slots"][0]["start"] == "10:30"
        assert proposal["slots"][0]["end"] == "11:15"
        assert len(self.tasks()) == 4
        # Change the LAST day after preview. All preceding days and new tasks must roll back.
        standalone = self.tasks()[0]["id"]
        item = dict(taskId=standalone, start="10:00", end="10:15", estimated=False)
        self.call("PUT", "/api/v1/plans", {"days": [dict(day=dates[-1], revision=0, items=[item])]})
        try:
            self.action("schedule", token=proposal["token"])
        except RuntimeError as error:
            assert str(error).endswith("(409)"), str(error)
        else:
            raise AssertionError("Accepted stale final day")
        assert len(self.tasks()) == 4 and len(self.plan(dates[0])["items"]) == 1
        assert not self.plan(dates[-2])["items"]
        proposal = self.action("review", token=proposal["token"], draft=draft)
        for _ in range(2):
            receipt = self.action("schedule", token=proposal["token"])
            assert receipt["confirmed"] == dates
        assert len(self.tasks()) == 19
        for slot in proposal["slots"]:
            assert any(item["start"] == slot["start"] and item["end"] == slot["end"]
                       for item in self.plan(slot["day"])["items"])
        print("PASS 14 days, skip busy time, rollback on stale final day, idempotent commit", flush=True)

        original = next(t for t in self.tasks() if t["title"].startswith("Rehearse"))
        self.key = str(uuid.uuid4())
        arrangement = dict(picks=[dict(id=original["id"], minutes=35, repeat=3)],
                           hours=[dict(day=d, start="19:00", end="20:00") for d in dates[1:4]])
        preview = self.action("arrange", arrangement=arrangement)
        assert len(preview["slots"]) == 3 and len(self.tasks()) == 19
        for _ in range(2):
            assert self.action("schedule", token=preview["token"])["confirmed"] == dates[1:4]
        assert len(self.tasks()) == 21
        assert any(i["taskId"] == original["id"] and i["end"] == "19:35" for i in self.plan(dates[1])["items"])
        print("PASS existing step references, independent repeats and no duplicate on retry", flush=True)


def verify(setup, live):
    if not __debug__:
        raise RuntimeError("Enable Python assertions to run this acceptance test.")
    for port in [18081, 13307] + ([18082] if live else []):
        with socket.socket() as s:
            s.bind(("127.0.0.1", port))
    with tempfile.TemporaryDirectory(prefix="LifePilotGoal") as tmp:
        home = Path(tmp)
        fixture = GoalFixture(home, setup)
        if not live:
            fixture.verify_goals(False)
            return
        # Isolate the local bridge and its token from the user's running services.
        project = "lifepilotgoal" + uuid.uuid4().hex
        env = dict(
            os.environ,
            LOCALAPPDATA=str(home),
            COMPOSE_PROJECT_NAME=project,
            LIFEPILOT_AI_TOKEN_FILE=str(home / "LifePilot" / "task-ai.token"),
        )
        try:
            subprocess.run(
                ["pwsh", "-NoProfile", "-File", "./Start-TaskAI.ps1"],
                cwd=ROOT,
                env=env,
                check=True,
                timeout=340,
            )
            fixture.verify_goals(True)
        finally:
            subprocess.run(
                [
                    "docker",
                    "compose",
                    "-p",
                    project,
                    "-f",
                    "compose.yaml",
                    "-f",
                    "compose.drafts.yaml",
                    "--profile",
                    "local-model",
                    "down",
                ],
                cwd=ROOT,
                env=env,
                check=True,
            )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("setup", type=Path)
    parser.add_argument(
        "--live",
        action="store_true",
        help="Requires Docker Desktop and a provisioned Qwen volume.",
    )
    args = parser.parse_args()
    verify(args.setup, args.live)
