"""Offline tests for the repository policy. All writes use a temporary Git repository."""

import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import check_repo as checks


class PolicyTests(unittest.TestCase):
    def test_branch_names(self):
        for valid in ("main", "develop", "feat/task-entry", "fix/local-time", "chore/git-workflow"):
            self.assertIsNotNone(checks.BRANCH.fullmatch(valid))
        for invalid in ("Develop", "develop/test", "feat/", "feat/Task", "feat/a/b", "fix/a--b"):
            self.assertIsNone(checks.BRANCH.fullmatch(invalid))

    def test_commit_titles(self):
        for title in ("feat(ui): add input", "fix: 修正日期", "refactor(api)!: change shape"):
            self.assertFalse(checks.check_subject(title))
        for title in ("update", "feat(app): ", "fix: " + "x" * 68, "other: change"):
            self.assertTrue(checks.check_subject(title))

    def test_private_filenames(self):
        for path in ("x/.env.local", ".local/x", "x.db-wal", "x.LPB", "backup.dpapi", "key.pem"):
            self.assertRegex(path, checks.PRIVATE)
        for path in (".env.example", "src/.env.example", "db/V001__initial.sql"):
            self.assertNotRegex(path, checks.PRIVATE)

    def test_bilingual_sets(self):
        docs = {f"docs/Spec_{lang}.{ext}" for lang in ("CH", "EN") for ext in ("md", "docx")}
        self.assertFalse(checks.check_documents(docs))
        for path in docs:
            self.assertTrue(checks.check_documents(docs - {path}))
        self.assertTrue(checks.check_documents({"docs/figures/Flow_EN.png"}))
        self.assertTrue(checks.check_documents({"docs/Spec.md"}))


class IndexTests(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[1]
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(temp.name)
        self.run_git("init", "-q", "-b", "main")
        for name in (
            "desktop/package.json", "desktop/package-lock.json", "desktop/src-tauri/tauri.conf.json",
            "desktop/src-tauri/Cargo.toml", "desktop/src-tauri/Cargo.lock", "backend/pom.xml",
        ):
            path = Path(name)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes((root / name).read_bytes())
        Path("db").mkdir()
        Path("db/V001__base.sql").write_text("SELECT 1;\n", encoding="utf8")
        self.run_git("add", ".")
        self.run_git("-c", "user.name=Fixture", "-c", "user.email=test@example.invalid",
                     "commit", "-qm", "test: initialise fixture", "--no-gpg-sign")

    def run_git(self, *args):
        subprocess.run(["git", *args], check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)

    def test_base_matches_the_repository_object_format(self):
        base = checks.git("rev-parse", "HEAD").strip()
        self.assertFalse(checks.check_index(base=base))
        for invalid in ("", base[:-1], base[:40] if len(base) == 64 else base + "0" * 24):
            with self.subTest(length=len(invalid)), self.assertRaises(ValueError):
                checks.check_index(base=invalid)

    def test_candidate_tag(self):
        version = checks.staged("desktop/package.json")
        tag = "v" + json.loads(version)["version"]
        self.assertFalse(checks.check_index(tag=tag))
        self.assertTrue(checks.check_index(tag=tag + "-mismatch"))

    def test_index_cannot_be_masked_by_a_clean_worktree_file(self):
        path = Path("sample.txt")
        path.write_text('password = "synthetic-only"\n', encoding="utf8")
        self.run_git("add", str(path))
        path.write_text("safe\n", encoding="utf8")
        errors = checks.check_index()
        self.assertTrue(any("sample.txt" in error for error in errors))
        self.assertNotIn("synthetic-only", str(errors))

    def test_historical_path_is_not_confused_with_current_index(self):
        path = Path("test.dpapi")
        path.write_text("synthetic\n", encoding="utf8")
        self.run_git("add", "-f", str(path))
        self.run_git("-c", "user.name=Fixture", "-c", "user.email=test@example.invalid",
                     "commit", "-qm", "test: add historical marker", "--no-gpg-sign")
        self.run_git("rm", "--cached", str(path))
        self.assertFalse(checks.check_index())
        self.assertTrue(any(str(path) in item for item in checks.check_index(history=True)))

    def test_forced_private_file_and_migration_replacement(self):
        Path(".local").mkdir()
        Path(".local/demo").write_text("synthetic\n", encoding="utf8")
        self.run_git("mv", "db/V001__base.sql", "db/V002__new.sql")
        self.run_git("add", "-f", ".local/demo")
        errors = checks.check_index()
        self.assertTrue(any(".local/demo" in error for error in errors))
        self.assertTrue(any("V001" in error for error in errors))


if __name__ == "__main__":
    unittest.main()
