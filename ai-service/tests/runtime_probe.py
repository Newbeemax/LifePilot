"""Run via stdin in the disposable runtime container. No test files are mounted."""

import json
import os
from http.client import HTTPConnection
from importlib.util import find_spec
from pathlib import Path

assert os.getuid() == 10002
assert os.statvfs("/").f_flag & os.ST_RDONLY
status = dict(row.split(":", 1) for row in Path("/proc/self/status").read_text().splitlines())
assert int(status["CapEff"], 16) == 0
assert int(status["NoNewPrivs"]) == 1
assert not Path("/run/secrets").exists()
assert not Path("/app/tests").exists()
assert not Path("/app/requirements-dev.txt").exists()
assert all(find_spec(module) is None for module in ("ruff", "mypy", "pytest", "pluggy"))
assert find_spec("httpx2") is not None  # Production HTTP client for the local adapter.

connection = HTTPConnection("127.0.0.1", 8000, timeout=4)
try:
    connection.request("GET", "/health")
    response = connection.getresponse()
    assert response.status == 200
    assert json.loads(response.read()) == {"status": "UP"}

    connection.request("GET", "/openapi.json?sample=synthetic-private-value")
    response = connection.getresponse()
    assert response.status == 404
    assert json.loads(response.read()) == {"code": "NOT_FOUND"}
finally:
    connection.close()
