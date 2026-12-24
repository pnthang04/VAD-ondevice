"""Rebuild the static Maven repository from the checksummed files of every GitHub release."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
from urllib.request import Request, urlopen
import xml.etree.ElementTree as ET

GROUP = "io.github.pnthang04.vad"
ARTIFACT = "vad"
FIRST_VERSION = (1, 1, 0)


def read(url, token=None):
    headers = {"User-Agent": "maven-repository-builder"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    with urlopen(Request(url, headers=headers), timeout=60) as response:
        return response.read()


def releases(repository, token=None):
    """Published SDK releases, oldest first, as (version, {file name: download URL})."""
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com")
    found = []
    for release in json.loads(read(f"{api}/repos/{repository}/releases?per_page=100", token)):
        match = re.fullmatch(r"v((\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?)", release["tag_name"])
        if release["draft"] or not match or tuple(map(int, match.groups()[1:])) < FIRST_VERSION:
            continue
        found.append((release["published_at"], match.group(1),
                      {asset["name"]: asset["browser_download_url"] for asset in release["assets"]}))
    return [(version, assets) for _, version, assets in sorted(found)]


def verified_files(version, assets, fetch=read):
    sums = dict(reversed(line.split(maxsplit=1))
                for line in fetch(assets["SHA256SUMS"]).decode().splitlines() if line.strip())
    files = {}
    for suffix in ("aar", "pom", "module"):
        name = f"{ARTIFACT}-{version}.{suffix}"
        data = fetch(assets[name])
        if hashlib.sha256(data).hexdigest() != sums[name]:
            raise ValueError(f"Checksum mismatch: {name}")
        files[name] = data
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    pom = ET.fromstring(files[f"{ARTIFACT}-{version}.pom"])
    coordinates = tuple(pom.findtext(f"m:{key}", namespaces=ns)
                        for key in ("groupId", "artifactId", "version"))
    if coordinates != (GROUP, ARTIFACT, version):
        raise ValueError(f"Unexpected coordinates for {version}: {coordinates}")
    return files


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    for algorithm in ("sha1", "sha256"):
        path.with_name(f"{path.name}.{algorithm}").write_text(
            hashlib.new(algorithm, data).hexdigest(), encoding="ascii")


def metadata(versions):
    root = ET.Element("metadata")
    ET.SubElement(root, "groupId").text = GROUP
    ET.SubElement(root, "artifactId").text = ARTIFACT
    versioning = ET.SubElement(root, "versioning")
    ET.SubElement(versioning, "latest").text = versions[-1]
    if stable := [version for version in versions if "-" not in version]:
        ET.SubElement(versioning, "release").text = stable[-1]
    listed = ET.SubElement(versioning, "versions")
    for version in versions:
        ET.SubElement(listed, "version").text = version
    ET.indent(root)
    return ET.tostring(root, encoding="utf-8", xml_declaration=True) + b"\n"


def build(output, published, fetch=read):
    folder = output / Path(*GROUP.split(".")) / ARTIFACT
    versions = []
    for version, assets in published:
        for name, data in verified_files(version, assets, fetch).items():
            write(folder / version / name, data)
        versions.append(version)
    if not versions:
        raise ValueError("No SDK release found")
    write(folder / "maven-metadata.xml", metadata(versions))
    return versions


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--repository", default="pnthang04/VAD-ondevice")
    args = parser.parse_args()
    versions = build(args.output, releases(args.repository, os.environ.get("GITHUB_TOKEN")))
    print(versions[-1])


if __name__ == "__main__":
    main()
