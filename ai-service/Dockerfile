FROM python:3.12-slim AS base
WORKDIR /app
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 PIP_NO_CACHE_DIR=1
COPY requirements.txt ./
RUN python -m pip install --only-binary=:all: --no-deps -r requirements.txt && python -m pip check

FROM base AS verify
COPY requirements-dev.txt ./
RUN python -m pip install --only-binary=:all: --no-deps -r requirements-dev.txt && python -m pip check
COPY pyproject.toml ./
COPY app/ app/
COPY tests/ tests/
USER 10002:10002
CMD ["sh", "-ec", "ruff format --check --no-cache app tests && ruff check --no-cache app tests && python -m mypy --cache-dir=/dev/null app tests && python -m pytest -q -p no:cacheprovider"]

FROM base AS runtime
COPY app/ app/
USER 10002:10002
EXPOSE 8000
HEALTHCHECK --interval=10s --timeout=4s --start-period=10s --retries=3 CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health',timeout=3).close()"]
CMD ["python", "-m", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--no-access-log", "--no-proxy-headers"]
