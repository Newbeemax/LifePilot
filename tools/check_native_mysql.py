"""Windows integration test for a private, disposable MySQL 8.4 workspace."""
import argparse
import hashlib
import http.client
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import time
import socket
import uuid

ROOT = Path(__file__).resolve().parents[1]


class DesktopFixture:
    """Use a temporary login, never credentials or schemas from the development stack."""

    def __init__(self, home, java, mysql):
        self.home = home
        self.token = secrets.token_hex(32)
        self.password = secrets.token_hex(12)
        self.cookie = ""
        self.command = [str(java.resolve()), "-jar", str(ROOT / "backend/target/lifepilot.jar"), "--managed-desktop"]
        self.env = dict(os.environ, LIFEPILOT_RUNTIME_DIR=home.as_posix(),
                        LIFEPILOT_MYSQL_HOME=str(mysql.resolve()), LIFEPILOT_MIGRATIONS_DIR=str(ROOT / "db"))
        credentials = home / "secrets"
        credentials.mkdir(parents=True)
        salt = os.urandom(16)
        key = hashlib.pbkdf2_hmac("sha256", self.password.encode(), salt, 600000)
        (credentials / "lifepilot.token-sha256").write_text(hashlib.sha256(self.token.encode()).hexdigest())
        (credentials / "lifepilot.local-login").write_text("fixture|UTC|" + (salt + key).hex())

    def launch(self):
        return subprocess.Popen(self.command, env=self.env, cwd=self.home, stdin=subprocess.PIPE,
                                creationflags=subprocess.CREATE_NO_WINDOW)

    def call(self, method, path, data=None):
        client = http.client.HTTPConnection("127.0.0.1", 18081, timeout=6)
        headers = {"Authorization": "Bearer " + self.token, "Content-Type": "application/json"}
        if self.cookie:
            headers["Cookie"] = self.cookie
        try:
            client.request(method, path, json.dumps(data) if data else None, headers)
            response = client.getresponse()
            # Match the native client: a rejected edit can rotate the login cookie too.
            for line in response.headers.get_all("Set-Cookie", []):
                pair = line.split(";", 1)[0].strip()
                if pair.startswith("JSESSIONID="):
                    self.cookie = pair
            if response.status not in (200, 201):
                raise RuntimeError(f"{method} {path} failed ({response.status})")
            return json.load(response)
        finally:
            client.close()

    def rejected(self):
        process = self.launch()
        process.stdin.close()
        if process.wait(timeout=30) == 0:
            raise RuntimeError("Unsafe workspace accepted")

    def verify_plan_connection(self):
        """Offline only. A signed-out preview must not fall back or commit a task."""
        def goal(action, **fields):
            return self.call("POST", "/api/v1/goal-previews",
                             {"id": str(uuid.uuid4()), "action": action, **fields})

        if goal("gptPreference")["value"] != "local":
            raise RuntimeError("Unexpected default provider")
        goal("gptPreference", model="Standard")
        if goal("gptPreference")["value"] != "Standard":
            raise RuntimeError("Provider preference did not persist")
        goal("gptPreference", model="local")
        status = goal("gptStatus")
        for _ in range(20):
            if status["status"] != "connecting":
                break
            time.sleep(.25)
            status = goal("gptStatus")
        if status != dict(status="connection", connected=False, tokens=0, issue="", models=[]):
            raise RuntimeError("Unexpected account state or extra fields")
        i = str(uuid.uuid4())
        result = goal("start", id=i, text="Learn Java", model="gpt-unknown", goalId="")
        for _ in range(20):
            if result["status"] != "pending":
                break
            time.sleep(.25)
            result = goal("poll", id=i)
        if result["status"] != "gptError" or result["source"] != "models":
            raise RuntimeError("Expected unavailable model to fail closed")
        goal("cancel", id=i)
        print("Preference, disconnected account and rejected cloud preview verified", flush=True)

    def verify(self, first, *, check_ai=False, check_plan=False):
        start = time.monotonic()
        process = self.launch()
        self.cookie = ""
        try:
            while time.monotonic() - start < 140:
                if process.poll() is not None:
                    raise RuntimeError("Managed runtime exited during startup")
                try:
                    if self.call("GET", "/actuator/health/readiness")["status"] == "UP":
                        break
                except (OSError, RuntimeError):
                    time.sleep(.3)
            else:
                raise TimeoutError("Startup timed out")
            print("First run" if first else "Restart", round(time.monotonic()-start, 2), "seconds", flush=True)
            if (self.home / "bootstrap.sql").exists():
                raise RuntimeError("Startup credentials left on disk")
            self.call("POST", "/api/v1/sessions", {"username": "fixture", "password": self.password})
            if check_plan:
                self.verify_plan_connection()
            if check_ai:
                request_id = str(uuid.uuid4())
                path = "/api/v1/drafts"
                reply = self.call("POST", path, {"action": "generate", "mode": "extract",
                                                 "id": request_id, "text": "Read a book"})
                deadline = time.monotonic() + 40
                while reply["status"] == "pending" and time.monotonic() < deadline:
                    time.sleep(.5)
                    reply = self.call("POST", path, {"action": "poll", "id": request_id})
                if reply["status"] != "ready" or not reply["titles"]:
                    raise RuntimeError("Local AI failed to produce a preview")
                print("Authenticated Java to Qwen preview verified", flush=True)
            if first:
                self.rejected()
                task = self.call("POST", "/api/v1/tasks", {"title": "Test task", "requestKey": str(uuid.uuid4())})
                item = {"taskId": task["id"], "start": "10:00", "end": "10:30", "estimated": False}
                self.call("PUT", "/api/v1/plans", {"days": [{"day": "2030-01-08", "revision": 0, "items": [item]}]})
            tasks = self.call("GET", "/api/v1/tasks")["items"]
            days = self.call("GET", "/api/v1/plans/2030-01-08")["days"]
            if len(tasks) != 1 or tasks[0]["title"] != "Test task" or days[0]["items"] != [
                    {"taskId": tasks[0]["id"], "start": "10:00", "end": "10:30", "estimated": False}]:
                raise RuntimeError("Unexpected task or plan content")
        finally:
            process.stdin.close()
            rc = process.wait(timeout=60)
        if rc:
            raise RuntimeError("Backend shutdown failed")


if __name__ == "__main__":
    args = argparse.ArgumentParser()
    args.add_argument("--java", type=Path, required=True)
    args.add_argument("--mysql", type=Path, required=True)
    options = args.parse_args()
    with tempfile.TemporaryDirectory(prefix="LifePilot test ") as tmp:
        fixture = DesktopFixture(Path(tmp) / "runtime", options.java, options.mysql)
        with socket.socket() as reserved:
            reserved.bind(("127.0.0.1", 13307))
            reserved.listen()
            fixture.rejected()
            if (fixture.home / "mysql").exists():
                raise RuntimeError("Initialized on port conflict")
        fixture.verify(True)
        fixture.verify(False)
        marker = fixture.home / "store.id"
        identity = marker.read_text()
        marker.write_text(str(uuid.uuid4()))
        fixture.rejected()
        marker.write_text(identity)
        marker.rename(fixture.home / "saved.id")
        fixture.rejected()
        if marker.exists():
            raise RuntimeError("Missing identity was recreated")
        print("Native MySQL checks passed")
