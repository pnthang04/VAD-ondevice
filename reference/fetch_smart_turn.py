"""Fetch the pinned model and a bounded Vietnamese sample of public test data."""
import argparse
import concurrent.futures
import hashlib
import json
from pathlib import Path
import tempfile
import time

import requests

from smart_turn import MODEL, MODEL_SHA256, MODEL_SIZE

ROOT = MODEL.parent
MODEL_REVISION = 'f766f81d3cfdf7737ac64aad813d91bbfd56bf93'
MODEL_URL = (
    f'https://huggingface.co/pipecat-ai/smart-turn-v3/resolve/{MODEL_REVISION}/{MODEL.name}'
)
DATASET = 'pipecat-ai/smart-turn-data-v3.1-test'
REVISION = '22b4ec796d222da74beac14245603fba7653ac3f'
API = 'https://datasets-server.huggingface.co/rows'
# A systematic sample across the UUID-sorted dataset, at most 6,000 rows.
OFFSETS = range(0, 30000, 500)
MAX_FILE = 1_900_000


def get(url, **kwargs):
    for attempt in range(3):
        try:
            response = requests.get(url, timeout=35, **kwargs)
            response.raise_for_status()
            return response
        except requests.RequestException:
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


def fetch_model():
    ROOT.mkdir(parents=True, exist_ok=True)
    if MODEL.is_file() and MODEL.stat().st_size == MODEL_SIZE:
        if hashlib.sha256(MODEL.read_bytes()).hexdigest() == MODEL_SHA256:
            print(f'Model already verified: {MODEL} (SHA-256 {MODEL_SHA256})')
            return

    # Validate the download before publishing it at the final model path.
    with tempfile.TemporaryDirectory(dir=ROOT) as directory:
        temporary = Path(directory) / MODEL.name
        digest = hashlib.sha256()
        size = 0
        with get(MODEL_URL, stream=True) as response, temporary.open('wb') as output:
            for chunk in response.iter_content(65536):
                size += len(chunk)
                if size > MODEL_SIZE:
                    raise ValueError('Smart Turn model exceeds expected size')
                digest.update(chunk)
                output.write(chunk)
        if size != MODEL_SIZE or digest.hexdigest() != MODEL_SHA256:
            raise ValueError('Smart Turn model size or SHA-256 mismatch')
        temporary.replace(MODEL)
    print(f'Model verified: {MODEL} (SHA-256 {MODEL_SHA256})')


def page(offset):
    path = ROOT / f'page-{offset:05d}.json'
    if path.exists():
        return json.loads(path.read_text(encoding='utf-8'))
    rowset = get(API, params=dict(dataset=DATASET, config='default', split='train',
                                  offset=offset, length=100)).json()['rows']
    rows = []
    for item in rowset:
        row = item['row']
        if row['language'] != 'vie':
            continue
        url = row.pop('audio')[0]['src']
        if f'/--/{REVISION}/--/' not in url:
            raise ValueError('Dataset revision changed')
        row['row_idx'] = item['row_idx']
        filename = ROOT / (row['id'] + '.flac')
        with get(url, stream=True) as response:
            audio = bytearray()
            for chunk in response.iter_content(65536):
                audio.extend(chunk)
                if len(audio) > MAX_FILE:
                    raise ValueError('Audio exceeds per-file limit')
        if audio[:4] != b'fLaC':
            raise ValueError('Expected FLAC')
        filename.write_bytes(audio)
        row['sha256'] = hashlib.sha256(audio).hexdigest()
        row['bytes'] = len(audio)
        rows.append(row)
    path.write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding='utf-8')
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model-only', action='store_true',
                        help='Fetch and verify the ONNX model without downloading audio')
    args = parser.parse_args()
    fetch_model()
    if args.model_only:
        return
    # At the pinned revision upstream reports 1,004 Vietnamese rows.
    # Even downloading every one at the per-file cap is below 2 GB.
    failed = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        futures = {pool.submit(page, offset): offset for offset in OFFSETS}
        for future in concurrent.futures.as_completed(futures):
            try:
                print(f'page {futures[future]}: {len(future.result())} Vietnamese clips', flush=True)
            except Exception as error:
                failed.append(futures[future])
                print(f'page {futures[future]} failed: {type(error).__name__}', flush=True)
    if failed:
        raise RuntimeError(f'Retry failed pages: {sorted(failed)}')
    rows = [row for path in sorted(ROOT.glob('page-*.json'))
            for row in json.loads(path.read_text(encoding='utf-8'))]
    print(f'{len(rows)} clips; {sum(row["bytes"] for row in rows)} bytes')


if __name__ == '__main__':
    main()

