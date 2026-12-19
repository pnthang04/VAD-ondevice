"""Download pinned public audio assets without executing dataset code."""

import argparse
import csv
import hashlib
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

PUBLIC = Path(__file__).resolve().parents[1] / 'data' / 'public'
FLEURS = ('https://huggingface.co/datasets/google/fleurs/resolve/'
          '70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio')
ARCHIVES = {
    'dev': (214500592, '8821a394c99069409b3ce7bb5cd14b10b709f2ee2fea16f42b4701e1cc9ef673'),
    'test': (544139865, 'b359261216ef14b8eea159abce794e270c2a0be903218cf1e1e8f7c7c1565b5c'),
}
ESC = ('https://raw.githubusercontent.com/karolpiczak/ESC-50/'
       '33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6')
NOISE_CATEGORIES = ('rain', 'sea_waves', 'helicopter', 'crackling_fire')
NOISE_PER_CATEGORY = 2
NOISE_FOLDS = {'dev': '1', 'test': '2'}


def sha256(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def download(url, path, limit, digest=None):
    """Fetch atomically, rejecting oversized or checksum-mismatched files."""
    if path.is_file() and path.stat().st_size <= limit:
        if digest is None or sha256(path) == digest:
            return
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_suffix(path.suffix + '.part')
    try:
        with urllib.request.urlopen(url, timeout=60) as response, partial.open('wb') as output:
            size = 0
            while chunk := response.read(1024 * 1024):
                size += len(chunk)
                if size > limit:
                    raise ValueError(f'Download exceeds {limit} bytes: {url}')
                output.write(chunk)
        if not size or (digest and sha256(partial) != digest):
            raise ValueError(f'Empty or checksum-mismatched download: {url}')
        partial.replace(path)
        print(f'{path.name}: {size:,} bytes', flush=True)
    finally:
        partial.unlink(missing_ok=True)


def select_noise(rows, fold):
    selected = []
    for category in NOISE_CATEGORIES:
        sources = set()
        for row in sorted(rows, key=lambda item: item['filename']):
            if (row['fold'] == fold and row['esc10'] == 'True'
                    and row['category'] == category and row['src_file'] not in sources):
                selected.append(row['filename'])
                sources.add(row['src_file'])
                if len(sources) == NOISE_PER_CATEGORY:
                    break
        if len(sources) != NOISE_PER_CATEGORY:
            raise ValueError(f'Insufficient noise sources: {fold}/{category}')
    return selected


def fetch_noise(root):
    meta = root / 'noise' / 'esc50.csv'
    download(f'{ESC}/meta/esc50.csv', meta, 1_000_000)
    download(f'{ESC}/LICENSE', root / 'noise' / 'LICENSE', 1_000_000)
    with meta.open(newline='', encoding='utf-8') as stream:
        rows = list(csv.DictReader(stream))
    for split, fold in NOISE_FOLDS.items():
        for name in select_noise(rows, fold):
            download(f'{ESC}/audio/{name}', root / 'noise' / split / name, 1_000_000)


def fetch(root):
    # At most 758,640,457 bytes of speech plus 18 MB for noise and metadata.
    with ThreadPoolExecutor(max_workers=3) as pool:
        jobs = [pool.submit(download, f'{FLEURS}/{split}.tar.gz',
                            root / 'fleurs' / f'{split}.tar.gz', size, digest)
                for split, (size, digest) in ARCHIVES.items()]
        jobs.append(pool.submit(fetch_noise, root))
        for job in jobs:
            job.result()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=PUBLIC)
    fetch(parser.parse_args().root)
