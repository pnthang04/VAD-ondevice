"""Download recordings without speech and split them by source, for false alarm measurements.

--kind speech instead fetches the public-domain speech of the same corpus, used only for training.

MUSAN (https://www.openslr.org/17/) provides the audio. Each file keeps its own licence, listed in the
LICENSE files of the corpus. Music marked as containing vocals is left out, because singing is neither
clearly speech nor clearly non-speech. Whole artists, or blocks of ten consecutive noise files, stay in
one split, so tuning and training never see a source used for testing.
"""
import argparse
import hashlib
import io
import json
import re
import tarfile
import time
import urllib.request
import wave
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data" / "nonspeech"
MANIFEST = Path(__file__).with_name("nonspeech_manifest.json")
MIRROR = ("https://huggingface.co/{}datasets/FluidInference/musan/{}/3edcfdf89b56dbe6a395ff29f9c29489e03d1321/")
ARCHIVE = "https://www.openslr.org/resources/17/musan.tar.gz"
MUSIC = ("fma", "fma-western-art", "hd-classical", "jamendo", "rfm")
NOISE = ("free-sound", "sound-bible")
MUSIC_SECONDS = 60
RATE = 16000


def split(group):
    """Fixed before any detector was run on these recordings."""
    value = int.from_bytes(hashlib.sha256(f"vad-nonspeech-v1:{group}".encode()).digest()[:8], "big") / 2 ** 64
    return "test" if value < .35 else "dev" if value < .5 else "train"


def fetch(url, start=0):
    headers = {"User-Agent": "nonspeech-fetch"}
    if start:
        headers["Range"] = f"bytes={start}-"
    return urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60)


def annotations(path):
    with fetch(MIRROR.format("", "resolve") + path) as response:
        return response.read().decode("utf-8", "replace").splitlines()


def noise_items():
    ambient = {line.strip() for line in annotations("noise/free-sound/ANNOTATIONS")}
    for folder in NOISE:
        with fetch(MIRROR.format("api/", "tree") + f"noise/{folder}?limit=1000") as response:
            entries = json.load(response)
        for entry in entries:
            name = Path(entry["path"]).stem
            if not entry["path"].endswith(".wav"):
                continue
            group = f"{folder}-{int(name.rsplit('-', 1)[1]) // 10}"
            # MUSAN warns that ambient recordings can contain indistinct voices.
            yield dict(name=name, path=entry["path"], group=group, split=split(group),
                       kind="ambient" if name in ambient else "noise", source_sha256=entry["lfs"]["oid"])


def music_items():
    for folder in MUSIC:
        for line in annotations(f"music/{folder}/ANNOTATIONS"):
            fields = line.split()
            if len(fields) >= 4 and fields[2] == "N":
                group = "artist-" + fields[3]
                yield dict(name=fields[0], path=f"music/{folder}/{fields[0]}.wav", group=group,
                           split=split(group), kind="music", genre=fields[1])


class Resumable(io.RawIOBase):
    """Sequential download that reconnects at the current offset."""

    def __init__(self, url):
        self.url, self.offset, self.response = url, 0, None

    def readable(self):
        return True

    def readinto(self, buffer):
        for attempt in range(8):
            try:
                self.response = self.response or fetch(self.url, self.offset)
                data = self.response.read(len(buffer))
                buffer[:len(data)] = data
                self.offset += len(data)
                return len(data)
            except OSError:
                self.response = None
                time.sleep(2 ** attempt)
        raise OSError("download failed at byte " + str(self.offset))


def save(item, blob):
    with wave.open(io.BytesIO(blob)) as source:
        if (source.getframerate(), source.getnchannels(), source.getsampwidth()) != (RATE, 1, 2):
            raise ValueError("unexpected format: " + item["path"])
        length = source.getnframes()
        if item["kind"] == "music":
            # The middle of a track avoids fades and silence at both ends.
            keep = min(length, MUSIC_SECONDS * RATE)
            source.setpos((length - keep) // 2)
            length = keep
        pcm = source.readframes(length)
    target = DATA / item["split"] / (item["name"] + ".wav")
    target.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(target), "wb") as output:
        output.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        output.writeframes(pcm)
    return dict(item, samples=length, sha256=hashlib.sha256(pcm).hexdigest())


def fetch_noise(item):
    with fetch(MIRROR.format("", "resolve") + item["path"]) as response:
        blob = response.read()
    if hashlib.sha256(blob).hexdigest() != item["source_sha256"]:
        raise ValueError("checksum mismatch: " + item["path"])
    return save(item, blob)


def fetch_music(items):
    wanted = {"musan/" + item["path"]: item for item in items}
    with tarfile.open(fileobj=io.BufferedReader(Resumable(ARCHIVE), 1 << 20), mode="r|gz") as archive:
        for member in archive:
            name = re.sub(r"^\./", "", member.name)
            if name in wanted:
                yield save(wanted.pop(name), archive.extractfile(member).read())
                if not wanted:
                    return
    raise ValueError(f"{len(wanted)} music files are missing from the archive")


def fetch_speech(folder, seconds=480):
    """The middle eight minutes of every LibriVox and US government recording (public domain)."""
    folder.mkdir(parents=True, exist_ok=True)
    count = 0
    with tarfile.open(fileobj=io.BufferedReader(Resumable(ARCHIVE), 1 << 20), mode="r|gz") as archive:
        for member in archive:
            if "/speech/" not in member.name or not member.name.endswith(".wav"):
                continue
            with wave.open(io.BytesIO(archive.extractfile(member).read())) as source:
                keep = min(source.getnframes(), seconds * RATE)
                source.setpos((source.getnframes() - keep) // 2)
                with wave.open(str(folder / Path(member.name).name), "wb") as output:
                    output.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
                    output.writeframes(source.readframes(keep))
            count += 1
    print(count, "speech recordings")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--kind", choices=("noise", "music", "speech"), required=True)
    parser.add_argument("--splits", nargs="+", default=["dev", "test", "train"])
    args = parser.parse_args()
    if args.kind == "speech":
        return fetch_speech(DATA.parent / "speech")
    if args.kind == "noise":
        with ThreadPoolExecutor(8) as pool:
            rows = list(pool.map(fetch_noise, [i for i in noise_items() if i["split"] in args.splits]))
    else:
        rows = fetch_music([i for i in music_items() if i["split"] in args.splits])
    fetched = {}
    for row in rows:
        name = row.pop("name")
        fetched[name] = row
        if args.kind == "music":
            print(name, row["split"], flush=True)
    # Read late: the music download is long and may overlap with a noise download.
    known = json.loads(MANIFEST.read_text()) if MANIFEST.exists() else {}
    changed = [name for name, row in fetched.items() if known.get(name, row)["sha256"] != row["sha256"]]
    if changed:
        raise ValueError("content differs from the manifest: " + ", ".join(changed[:5]))
    known.update(fetched)
    MANIFEST.write_text(json.dumps(dict(sorted(known.items())), indent=1) + "\n", newline="\n")
    print(f"{sum(row['samples'] for row in fetched.values()) / RATE / 3600:.2f} h")


if __name__ == "__main__":
    main()
