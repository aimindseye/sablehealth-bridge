"""Test routing using real Git diffs and fail-closed event cases."""
import subprocess
import tempfile
import unittest
from pathlib import Path

from tools import ci_change_scope as scope


class ScopeTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.write("README.md")
        self.write("app/code.kt")
        self.base = self.commit()

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.root), *args], stderr=subprocess.PIPE)

    def write(self, name, value="fixture"):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value, encoding="utf-8")

    def commit(self):
        self.git("add", "-A")
        self.git("commit", "-qm", "fixture")
        return self.git("rev-parse", "HEAD").decode().strip()

    def full(self, head, event="pull_request", base=None):
        base = self.base if base is None else base
        return scope.full_required(event, {"pull_request": {"base": {"sha": base}}, "before": base}, head, self.git)

    def test_markdown_only(self):
        self.write("README.md", "changed")
        self.write("docs/nested/guide.md")
        head = self.commit()
        self.assertFalse(self.full(head))
        self.assertFalse(self.full(head, "push"))
        self.assertTrue(self.full(head, "workflow_dispatch"))
        self.assertTrue(self.full(head, "schedule"))

    def test_mixed_and_workflows(self):
        self.write("docs/guide.md")
        self.write("app/code.kt", "changed")
        self.assertTrue(self.full(self.commit()))
        self.write(".github/workflows/android.yml")
        self.assertTrue(self.full(self.commit()))

    def test_unknown_and_rename(self):
        self.git("mv", "app/code.kt", "renamed.md")
        self.assertTrue(self.full(self.commit()))
        self.write("docs/guide.html")
        self.assertTrue(self.full(self.commit()))

    def test_mode_and_symlink(self):
        self.write("docs/executable.md")
        (self.root / "docs/executable.md").chmod(0o755)
        head = self.commit()
        self.assertTrue(self.full(head))
        (self.root / "docs/link.md").symlink_to("../README.md")
        self.assertTrue(self.full(self.commit(), base=head))

    def test_delete_docs(self):
        (self.root / "README.md").unlink()
        self.assertFalse(self.full(self.commit()))

    def test_missing_and_empty_evidence(self):
        self.assertTrue(self.full(self.base))
        self.assertTrue(self.full(self.base, base="0" * 40))
        self.assertTrue(self.full("f" * 40))
        self.assertTrue(scope.full_required("pull_request", {}, self.base, self.git))
        self.assertFalse(scope.docs_only(b""))
        self.assertFalse(scope.docs_only(b":bad\0README.md\0"))
        self.assertFalse(scope.docs_only(b":100644 100644 a b M\0README.md"))

    def test_sensitive_and_unusual_paths(self):
        for name in ("docs/AGENTS.md", "docs/SECURITY.md", "docs/guide\n.md", "tools/readme.md"):
            with self.subTest(name=name):
                self.assertFalse(scope.docs_only(b":100644 100644 a b M\0" + name.encode() + b"\0"))


if __name__ == "__main__":
    unittest.main()
