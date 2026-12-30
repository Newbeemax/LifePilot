"""One local suggestion from explicitly supplied JSON. No database or system scans."""

import asyncio
import sys

from app.inference import ModelFailure, invoke
from app.qwen import LocalQwen, ToolChoice, ToolRequest


async def main() -> int:
    if sys.argv[1:] == ["--warmup"]:
        try:
            await LocalQwen().warmup()
        except Exception:
            sys.stderr.write("MODEL_UNAVAILABLE\n")
            return 1
        return 0
    raw = sys.stdin.buffer.read(16385)
    if len(raw) > 16384:
        return 2
    try:
        request = ToolRequest.model_validate_json(raw)
    except ValueError:
        return 2
    result = await invoke(LocalQwen(), request, ToolChoice, timeout_seconds=25)
    if isinstance(result, ModelFailure):
        sys.stderr.write(result.value + "\n")
        return 1
    sys.stdout.write(result.model_dump_json() + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
