import hashlib
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

import build_maven_repo as maven


def release(version, corrupt=False, declared=None):
    pom = (f'<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>{maven.GROUP}</groupId>'
           f"<artifactId>vad</artifactId><version>{declared or version}</version></project>").encode()
    files = {f"vad-{version}.aar": b"aar", f"vad-{version}.pom": pom, f"vad-{version}.module": b"{}"}
    sums = "".join(f"{hashlib.sha256(data).hexdigest()}  {name}\n" for name, data in files.items())
    if corrupt:
        files[f"vad-{version}.aar"] = b"changed"
    return dict(files, SHA256SUMS=sums.encode())


class MavenRepositoryTest(unittest.TestCase):
    def build(self, *items):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        output = Path(directory.name)
        # The fake download address is the payload itself.
        versions = maven.build(output, items, fetch=lambda data: data)
        return output / "io/github/pnthang04/vad/vad", versions

    def test_layout_checksums_and_metadata(self):
        folder, versions = self.build(("1.1.0-alpha.1", release("1.1.0-alpha.1")), ("1.2.0", release("1.2.0")),
                                      ("1.3.0-beta", release("1.3.0-beta")))
        self.assertEqual(["1.1.0-alpha.1", "1.2.0", "1.3.0-beta"], versions)
        self.assertEqual(b"aar", (folder / "1.2.0/vad-1.2.0.aar").read_bytes())
        self.assertEqual(hashlib.sha1(b"aar").hexdigest(), (folder / "1.2.0/vad-1.2.0.aar.sha1").read_text())
        metadata = ET.parse(folder / "maven-metadata.xml")
        self.assertEqual("1.3.0-beta", metadata.findtext("versioning/latest"))
        self.assertEqual("1.2.0", metadata.findtext("versioning/release"))
        self.assertEqual(versions, [node.text for node in metadata.iter("version")])

    def test_rejects_modified_files_wrong_coordinates_and_empty_input(self):
        with self.assertRaisesRegex(ValueError, "Checksum mismatch"):
            self.build(("1.2.0", release("1.2.0", corrupt=True)))
        with self.assertRaisesRegex(ValueError, "Unexpected coordinates"):
            self.build(("1.2.0", release("1.2.0", declared="1.1.0")))
        with self.assertRaisesRegex(ValueError, "No SDK release"):
            self.build()


if __name__ == "__main__":
    unittest.main()
