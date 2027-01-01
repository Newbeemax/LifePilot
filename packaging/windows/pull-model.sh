#!/bin/sh
# Only the disposable downloader gets outbound access. No host port or token.
set -eu
export OLLAMA_HOST=127.0.0.1:11434
ollama serve >/dev/null 2>&1 &
server=$!
trap 'kill "$server" 2>/dev/null || true' EXIT
i=0
until ollama list >/dev/null 2>&1; do
    i=$((i+1))
    [ "$i" -lt 45 ] || exit 1
    sleep 1
done
ollama pull qwen3.5:4b
ollama show qwen3.5:4b >/dev/null
