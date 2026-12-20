"""Run a CI command, retain its output and expose actionable failure details."""
import re
import subprocess
import sys
import time
from pathlib import Path


FAILURE = re.compile(
    r"(^\s*e: |error|exception|\bfailed\b|\bfailure\b|what went wrong|"
    r"could not|cannot |missing |\bFAILURES?!!!|INSTRUMENTATION_CODE: 0|"
    r"INSTRUMENTATION_STATUS_CODE: -[12]|fatal|assertion|traceback)", re.IGNORECASE
)

# Retry only explicit Maven Central HTTP rate limits, never arbitrary failures.
MAVEN_RATE_LIMIT = re.compile(
    r"Could not (?:GET|HEAD) ['\"]https://(?:repo\.maven\.apache\.org|repo1\.maven\.org)/maven2/"
    r"[^\r\n]+Received status code 429\b"
)
MAVEN_RETRY_DELAYS = (30, 90)
QUALITY_FAILURE = re.compile(
    r"^\s*e: |Lint found [1-9]\d* errors?\b|There were failing tests\b|"
    r"\b[1-9]\d* tests? (?:completed, [1-9]\d* failed|failed)\b|Compilation error",
    re.IGNORECASE,
)


def annotation(message):
    escaped = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error::{escaped}", flush=True)


def report_failure(path, heading):
    lines = [line for line in path.read_text(encoding="utf-8", errors="replace").splitlines()
             if not line.startswith(("::error", "::notice", "::warning"))]
    # Report the end first, so Gradle's failure summary survives GitHub's
    # per-step annotation limits even when a test suite produces noisy logs.
    tail_start = max(0, len(lines) - 35)
    annotation(heading + "\n" + "\n".join(lines[tail_start:])[-6000:])
    selected = set()
    for index, line in enumerate(lines):
        if FAILURE.search(line):
            selected.update(range(max(0, index - 2), min(tail_start, index + 5)))
    # Combine relevant excerpts into a few annotations, while retaining the
    # unabridged log as an artifact for errors that exceed the display limit.
    group = []
    previous = -2
    size = 0
    remaining = 8
    for index in sorted(selected):
        line = lines[index]
        if group and size + len(line) > 6000:
            annotation("\n".join(group))
            group = []
            size = 0
            remaining -= 1
            if not remaining:
                annotation(f"Further diagnostics retained in {path}")
                return
        if index != previous + 1 and group:
            group.append("...")
            size += 4
        group.append(line[:6000])
        size += min(len(line), 6000) + 1
        previous = index
    if group:
        annotation("\n".join(group))


def run_command(path, command, retry_maven=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8") as log:
        delays = iter(MAVEN_RETRY_DELAYS if retry_maven else ())
        while True:
            rate_limited = False
            quality_failed = False
            try:
                with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                      text=True, encoding="utf-8", errors="replace") as process:
                    for line in process.stdout:
                        print(line, end="" if line.endswith("\n") else "\n", flush=True)
                        log.write(line)
                        log.flush()
                        rate_limited |= bool(MAVEN_RATE_LIMIT.search(line))
                        quality_failed |= bool(QUALITY_FAILURE.search(line))
                    status = process.wait()
            except OSError as error:
                log.write(str(error) + "\n")
                status = 1
            if status <= 0 or not rate_limited or quality_failed:
                break
            delay = next(delays, None)
            if delay is None:
                break
            message = f"Maven Central returned HTTP 429; retrying Gradle in {delay}s"
            print(f"::warning::{message}", flush=True)
            log.write(message + "\n")
            log.flush()
            time.sleep(delay)
    if status:
        report_failure(path, f"{Path(command[0]).name} failed (exit {status}): {' '.join(command[1:])}")
    return status if status >= 0 else 128 - status


def main():
    if sys.argv[1] == "--report":
        report_failure(Path(sys.argv[2]), sys.argv[3])
        return 0
    args = sys.argv[1:]
    retry_maven = args[0] == "--retry-maven"
    if retry_maven:
        args = args[1:]
    path, *command = args
    return run_command(Path(path), command, retry_maven=retry_maven)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as error:
        annotation(f"CI diagnostics failed: {type(error).__name__}: {error}")
        raise
