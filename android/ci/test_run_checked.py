"""Exercise retry behavior with deterministic subprocesses, without Gradle or network."""
import contextlib
import importlib.util
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("run_checked", Path(__file__).with_name("run-checked.py"))
runner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(runner)

RATE_LIMIT = (
    "Could not GET 'https://repo.maven.apache.org/maven2/org/jacoco/"
    "org.jacoco.agent/0.8.12/org.jacoco.agent-0.8.12.pom'. "
    "Received status code 429 from server: Too Many Requests"
)


class MavenRetryTest(unittest.TestCase):
    def run_attempts(self, outcomes, enabled=True):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            counter = root / "attempt"
            log = root / "command.log"
            # A fresh process records each attempt and writes the selected outcome.
            command = [sys.executable, "-c", (
                "from pathlib import Path; import sys; "
                f"p = Path({str(counter)!r}); "
                "i = int(p.read_text()) if p.exists() else 0; "
                "p.write_text(str(i + 1)); "
                f"code, message = {outcomes!r}[i]; "
                "print(message); sys.exit(code)"
            )]
            with patch.object(runner.time, "sleep") as sleep, contextlib.redirect_stdout(io.StringIO()):
                status = runner.run_command(log, command, retry_maven=enabled)
            return status, int(counter.read_text()), log.read_text(), sleep.call_args_list

    def test_recovers_after_real_maven_rate_limit_message(self):
        status, count, log, sleeps = self.run_attempts([(1, RATE_LIMIT), (0, "BUILD SUCCESSFUL")])
        self.assertEqual((0, 2), (status, count))
        self.assertIn(RATE_LIMIT, log)
        self.assertIn("BUILD SUCCESSFUL", log)
        self.assertEqual([30], [call.args[0] for call in sleeps])

    def test_persistent_rate_limit_stays_failure(self):
        status, count, log, sleeps = self.run_attempts([(1, RATE_LIMIT)] * 3)
        self.assertEqual((1, 3), (status, count))
        self.assertEqual(3, log.count(RATE_LIMIT))
        self.assertEqual([30, 90], [call.args[0] for call in sleeps])

    def test_lint_and_test_failures_are_not_retried(self):
        for message in ("Lint found 1 errors", "1 test failed", RATE_LIMIT.replace("429", "404"),
                        RATE_LIMIT.replace("repo.maven.apache.org", "other.example")):
            with self.subTest(message=message):
                status, count, _, sleeps = self.run_attempts([(1, message)])
                self.assertEqual((1, 1, []), (status, count, sleeps))

    def test_rate_limit_cannot_retry_a_reported_test_or_lint_failure(self):
        for message in ("Lint found 1 errors", "There were failing tests", "5 tests completed, 1 failed",
                        "e: Kotlin compilation failed"):
            with self.subTest(message=message):
                status, count, _, sleeps = self.run_attempts([(1, RATE_LIMIT + "\n" + message)])
                self.assertEqual((1, 1, []), (status, count, sleeps))

    def test_build_error_after_retry_is_still_failure(self):
        status, count, _, sleeps = self.run_attempts([(1, RATE_LIMIT), (1, "Compilation failed")])
        self.assertEqual((1, 2), (status, count))
        self.assertEqual(1, len(sleeps))

    def test_without_opt_in_no_retry(self):
        status, count, _, sleeps = self.run_attempts([(1, RATE_LIMIT)], enabled=False)
        self.assertEqual((1, 1, []), (status, count, sleeps))


if __name__ == "__main__":
    unittest.main()
