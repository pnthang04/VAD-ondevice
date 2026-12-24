"""Fetch a pinned subset of public, human-checked speech timing datasets."""
import argparse
import hashlib
import json
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlencode, urlparse
from urllib.request import urlopen

from fetch_data import download, sha256

ROOT = Path(__file__).resolve().parents[1] / "data" / "human_vad"
MANIFEST = Path(__file__).with_name("human_vad_manifest.json")
HF = "https://huggingface.co"
ROWS = "https://datasets-server.huggingface.co/rows?"
VI = "tuanduy1612/ViYT-Diar"
INDIC = "sarvamai/indic-diarbench"
VOX = "ggfox00000/dia-voxconverse-test"
AMI = "ggfox00000/dia-AMICorpus-all"
REVISIONS = {
    VI: "c66b118709d68c7538408d086232d850356db374",
    INDIC: "92877bad8aab6e598167d91c6ee02aa8ca6ede09",
    VOX: "7e3ea2807400b9ed79451e20513f7a50ac4fd846",
    AMI: "a249db53de253a3a0a864c93a51d613159dfec7c",
}
BUDGET = 2_000_000_000


def api_json(url):
    with urlopen(url, timeout=60) as response:
        return json.load(response)


def rows(repo, config, offset, length):
    query = urlencode(dict(dataset=repo, config=config, split="test",
                           offset=offset, length=length))
    result = api_json(ROWS + query)
    if result.get("partial"):
        raise ValueError("Dataset viewer returned partial data")
    return result["rows"]


def row_payload(repo, item):
    if item["truncated_cells"]:
        raise ValueError("Truncated dataset viewer row")
    row = item["row"]
    src = row["audio"][0]["src"]
    if (urlparse(src).hostname != "datasets-server.huggingface.co"
            or f"/{REVISIONS[repo]}/" not in urlparse(src).path):
        raise ValueError("Unexpected audio source/revision")
    if repo == VI:
        labels = {key: row[key] for key in
                  ("audio_id", "speaker", "timestamps_start", "timestamps_end")}
        name = f'vi_{item["row_idx"]:03d}'
    elif repo == INDIC:
        labels = {key: row[key] for key in
                  ("sample_id", "recording_id", "language", "dataset_type")}
        segments = row["annotated_transcript"]
        if len(segments) != row["num_segments"]:
            raise ValueError("Incomplete transcript timing")
        non_speech = {"<noise>", "<laughter>", "<cry>", "<vocalization>"}
        labels["segments"] = [
            [seg["start_time"], seg["end_time"]]
            for seg in segments if seg["transcript"].strip() not in non_speech
        ]
        labels["excluded_non_speech_segments"] = len(segments) - len(labels["segments"])
        name = row["sample_id"]
    else:
        raise ValueError(f"Unsupported row source: {repo}")
    return name, src, (json.dumps(labels, ensure_ascii=False, sort_keys=True)
                       + "\n").encode("utf-8")


def file_url(repo, path):
    return f"{HF}/datasets/{repo}/resolve/{REVISIONS[repo]}/{path}"


def verified_file(url, path, expected):
    download(url, path, expected["size"], expected["sha256"])
    info = {"size": path.stat().st_size, "sha256": sha256(path)}
    if info != expected:
        raise ValueError(f"Size or SHA-256 mismatch: {path}")
    return info


def fetch_record(entry, root):
    repo = entry["repo"]
    folder = root / entry["dataset"]
    folder.mkdir(parents=True, exist_ok=True)
    name = entry["name"]
    if "row" in entry:
        path = folder / f"{name}.json"
        expected = entry["labels"][0]
        wav = folder / f"{name}.wav"
        if (path.is_file() and path.stat().st_size == expected["size"]
                and sha256(path) == expected["sha256"] and wav.is_file()
                and wav.stat().st_size == entry["audio"]["size"]
                and sha256(wav) == entry["audio"]["sha256"]):
            return entry
        item, = rows(repo, entry["config"], entry["row"], 1)
        if item["row_idx"] != entry["row"]:
            raise ValueError("Row index changed")
        actual_name, url, payload = row_payload(repo, item)
        if actual_name != name:
            raise ValueError("Row identity changed")
        info = {"size": len(payload), "sha256": hashlib.sha256(payload).hexdigest()}
        if info != expected:
            raise ValueError(f"Label checksum mismatch: {name}")
        verified_file(url, wav, entry["audio"])
        partial = path.with_suffix(".json.part")
        partial.write_bytes(payload)
        partial.replace(path)
    else:
        url = file_url(repo, entry["audio_path"])
        for i, label in enumerate(entry["label_paths"]):
            suffix = Path(label).suffix
            path = folder / f"{name}.{i}{suffix}"
            verified_file(file_url(repo, label), path, entry["labels"][i])
        verified_file(url, folder / f"{name}.wav", entry["audio"])
    return entry


def fetch_all(entries, root, attempts=5, wait=15):
    """Fetch every record, retrying failures. Each attempt still checks size and SHA-256."""
    successful, pending = [], list(entries)
    for attempt in range(attempts):
        if attempt:
            time.sleep(wait * 2 ** (attempt - 1))
        failed = []
        with ThreadPoolExecutor(max_workers=4) as pool:
            jobs = [(entry, pool.submit(fetch_record, entry, root)) for entry in pending]
            for entry, job in jobs:
                try:
                    successful.append(job.result())
                except Exception as exc:
                    failed.append(entry)
                    code = getattr(exc, "code", "")
                    print(f'{entry["name"]}: attempt {attempt + 1}: {type(exc).__name__} {code}', flush=True)
        pending = failed
        if not pending:
            break
    return successful, [entry["name"] for entry in pending]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--manifest", type=Path, default=MANIFEST)
    args = parser.parse_args()
    entries = json.loads(args.manifest.read_text(encoding="utf-8"))
    if sum(e["audio"]["size"] + sum(l["size"] for l in e["labels"]) for e in entries) > BUDGET:
        raise ValueError("Selection exceeds download budget")
    successful, failures = fetch_all(entries, args.root)
    print(f"Verified {len(successful)}/{len(entries)} recordings; failures: {failures}")
    if failures:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
