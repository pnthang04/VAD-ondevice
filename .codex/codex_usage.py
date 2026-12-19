"""Print Codex plan usage from local session logs. Reads only the rate-limit fields."""
import glob
import json
import os
import time


def latest_limits(home):
    pattern = os.path.join(home, "sessions", "**", "*.jsonl")
    best = None
    for path in sorted(glob.glob(pattern, recursive=True), key=os.path.getmtime, reverse=True)[:12]:
        with open(path, encoding="utf-8", errors="ignore") as handle:
            for line in handle:
                if '"rate_limits"' not in line:
                    continue
                try:
                    entry = json.loads(line)
                except ValueError:
                    continue
                limits = (entry.get("payload") or {}).get("rate_limits")
                if limits and (best is None or entry.get("timestamp", "") > best[0]):
                    best = (entry.get("timestamp", ""), limits)
    return best


def main():
    """Show usage for every Codex home: ~/.codex, ~/.codex-acc2, and so on."""
    homes = [p for p in sorted(glob.glob(os.path.expanduser("~/.codex*"))) if os.path.isdir(os.path.join(p, "sessions"))]
    for home in homes:
        best = latest_limits(home)
        print(os.path.basename(home))
        if not best:
            print("  no rate limit data")
            continue
        stamp, limits = best
        print("  as of", stamp)
        for key in ("primary", "secondary"):
            window = limits.get(key)
            if window:
                reset = window.get("resets_at")
                when = time.strftime("%Y-%m-%d %H:%M", time.localtime(reset)) if reset else "?"
                print(f"  {key}: {window.get('used_percent')}% of {window.get('window_minutes')} min, resets {when}")


if __name__ == "__main__":
    main()
