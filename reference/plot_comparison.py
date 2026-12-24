"""Draw the README comparison figure from the committed benchmark results."""
import json
from html import escape
from pathlib import Path

DOCS = Path(__file__).resolve().parents[1] / "docs"
ROWS = (("silero", "Dự án này (Silero)"), ("ten", "TEN VAD"), ("webrtc-3", "WebRTC, mức 3"))
PANELS = (("f1", "F1, càng cao càng tốt"), ("far", "Báo nhầm, càng thấp càng tốt"))
WIDTH, LABELS, PLOT, GAP, TOP, STEP, BAR = 880, 140, 300, 64, 92, 40, 18
INK, MUTED, GRID, SURFACE, ACCENT, OTHER = "#142a25", "#475f57", "#dfe7e3", "#ffffff", "#086451", "#a3b3ac"


def percent(value):
    return f"{100 * value:.1f}%".replace(".", ",")


def text(x, y, value, size=13, color=INK, anchor="start", weight=400):
    return (f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" fill="{color}" '
            f'text-anchor="{anchor}" font-weight="{weight}">{escape(value)}</text>')


def bar(x, y, width, color):
    radius = 4
    return (f'<path fill="{color}" d="M{x:.1f} {y}h{width - radius:.1f}a{radius} {radius} 0 0 1 {radius} {radius}'
            f'v{BAR - 2 * radius}a{radius} {radius} 0 0 1 -{radius} {radius}h-{width - radius:.1f}z"/>')


def figure(result):
    height = TOP + STEP * len(ROWS) + 52
    parts = [text(24, 32, "Phát hiện tiếng nói trên 20 video tiếng Việt (ViYT-Diar)", 17, weight=700),
             text(24, 54, "Ngưỡng 0,5, chưa làm mượt. Vạch mảnh là khoảng tin cậy 95% theo video.", 13, MUTED)]
    for index, (_, name) in enumerate(ROWS):
        parts.append(text(24, TOP + STEP * index + BAR / 2 + 4.5, name, weight=700 if index == 0 else 400))
    for panel, (metric, title) in enumerate(PANELS):
        left = 24 + LABELS + panel * (PLOT + GAP)
        bottom = TOP + STEP * len(ROWS) - (STEP - BAR) + 8
        parts.append(text(left, TOP - 14, title, weight=700))
        for tick in range(0, 101, 25):
            x = left + PLOT * tick / 100
            parts.append(f'<path d="M{x:.1f} {TOP - 4}V{bottom}" stroke="{GRID}"/>')
            parts.append(text(x, bottom + 18, f"{tick}%", 11, MUTED, "middle"))
        for index, (key, _) in enumerate(ROWS):
            row = result["detectors"][key]["datasets"]["viyt"]
            low, high = (left + PLOT * value for value in row[f"{metric}_ci95"])
            y = TOP + STEP * index
            parts.append(bar(left, y, PLOT * row[metric], ACCENT if index == 0 else OTHER))
            parts.append(f'<path d="M{low:.1f} {y + BAR / 2}H{high:.1f}M{low:.1f} {y + 5}v{BAR - 10}M{high:.1f} {y + 5}v{BAR - 10}" '
                         f'stroke="{INK}" stroke-width="1.5" fill="none"/>')
            parts.append(text(high + 7, y + BAR / 2 + 4.5, percent(row[metric]), weight=700 if index == 0 else 400))
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {WIDTH} {height}" width="{WIDTH}" height="{height}" '
            'role="img" aria-label="So sánh F1 và tỷ lệ báo nhầm của ba bộ phát hiện tiếng nói" '
            'font-family="system-ui,-apple-system,Segoe UI,Roboto,sans-serif">'
            f'<rect width="{WIDTH}" height="{height}" rx="12" fill="{SURFACE}"/>' + "".join(parts) + "</svg>\n")


def main():
    result = json.loads((DOCS / "benchmarks" / "vad-comparison.json").read_text(encoding="utf-8"))
    path = DOCS / "images" / "vad-comparison.svg"
    path.write_text(figure(result), encoding="utf-8", newline="\n")
    print(path)


if __name__ == "__main__":
    main()
