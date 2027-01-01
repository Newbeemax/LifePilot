from pathlib import Path
import argparse
import hashlib
import os
import subprocess
import tempfile
import time
from check_native_mysql import DesktopFixture


def install(setup, target, corrupt=False):
    """Apply the installer transaction without registry changes or shortcuts."""
    process = subprocess.Popen([str(setup.resolve()), "/S", "/EXTRACTONLY"],
                               env=dict(os.environ, LIFEPILOT_EXTRACT_DIR=str(target)))
    injected = False
    try:
        if corrupt:
            candidate = target.with_name(target.name + ".lp-update") / "candidate"
            deadline = time.monotonic() + 90
            while process.poll() is None and time.monotonic() < deadline:
                # Only damage a disposable staged copy, never a running program.
                if (candidate / "runtime").is_dir() and (candidate / "LifePilot.exe").is_file():
                    try:
                        with (candidate / "LifePilot.exe").open("ab") as binary:
                            binary.write(b"invalid test payload")
                        injected = True
                        break
                    except PermissionError:
                        pass
                time.sleep(.02)
        code = process.wait(timeout=180)
    finally:
        if process.poll() is None:
            process.terminate()
            process.wait(timeout=15)
    if corrupt:
        if not injected or code == 0:
            raise RuntimeError("Expected installer to reject a damaged candidate")
    elif code:
        raise RuntimeError(f"Setup exited with code {code}")
    if not (target / "LifePilot.exe").is_file() or (target / "Uninstall.exe").exists():
        raise RuntimeError("Expected an unregistered installer payload")


def fingerprint(folder):
    files = {}
    for path in folder.rglob("*"):
        if path.is_file():
            with path.open("rb") as stream:
                files[path.relative_to(folder)] = hashlib.file_digest(stream, "sha256").digest()
    return files


def verify(setup, previous=None, *, check_ai=False):
    with tempfile.TemporaryDirectory(prefix="LifePilot install ") as folder:
        target = Path(folder) / "program"
        if not previous:
            target.mkdir()
        install(previous or setup, target)
        rt = target / "runtime"
        fixture = DesktopFixture(Path(folder) / "profile" / "runtime",
                                 rt / "jre/bin/java.exe", rt / "mysql")
        fixture.command[2] = str(rt / "lifepilot.jar")
        fixture.env["LIFEPILOT_MIGRATIONS_DIR"] = str(rt / "db")
        fixture.env["PATH"] = os.path.join(os.environ["SystemRoot"], "System32")
        for name in ("JAVA_HOME", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS",
                     "CLASSPATH", "DOCKER_HOST", "MYSQL_HOME", "SPRING_PROFILES_ACTIVE"):
            fixture.env.pop(name, None)
        fixture.verify(True)
        if previous:
            # Local companion state belongs to this device, outside the installation.
            prefs = {"companion.txt": b"hide still", "companion-position.txt": b"0 0 26 54"}
            for name, value in prefs.items():
                (fixture.home / name).write_bytes(value)
            original = fingerprint(target)
            store = (fixture.home / "store.id").read_bytes()
            login = fingerprint(fixture.home / "secrets")
            install(setup, target, corrupt=True)
            if fingerprint(target) != original:
                raise RuntimeError("Failed upgrade modified the original files")
            fixture.verify(False)
            print("Rejected corrupt upgrade and restarted previous version", flush=True)
            # Reproduce an interruption between the two directory renames.
            scratch = target.with_name(target.name + ".lp-update")
            scratch.mkdir()
            (scratch / "owner").write_text("app.lifepilot.desktop/update-v1")
            (scratch / "candidate").mkdir()
            target.rename(scratch / "previous")
            install(setup, target)
            if scratch.exists() or fingerprint(target) == original:
                raise RuntimeError("Incomplete recovery or upgrade")
            if store != (fixture.home / "store.id").read_bytes() or login != fingerprint(fixture.home / "secrets"):
                raise RuntimeError("Upgrade replaced the database or login")
            print("Interrupted upgrade recovered and new version installed", flush=True)
        ai = target / "ai"
        if b"\r" in (ai / "pull-model.sh").read_bytes() or not (ai / "bridge.tar").stat().st_size:
            raise RuntimeError("Invalid packaged AI assets")
        fixture.verify(False, check_ai=check_ai, check_plan=True)
        if previous:
            if any((fixture.home / name).read_bytes() != value for name, value in prefs.items()):
                raise RuntimeError("Upgrade or restart changed the companion preferences")
            print("Companion position, visibility and motion preferences preserved")
        print("Bundled runtime and restart verified")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("setup", type=Path)
    parser.add_argument("--previous", type=Path)
    parser.add_argument("--check-ai", action="store_true", help="Require a running desktop AI stack")
    args = parser.parse_args()
    verify(args.setup, args.previous, check_ai=args.check_ai)
