"""Regression tests for the APK quality gate using synthetic ZIP entries."""
import contextlib
import csv
import hashlib
import importlib.util
import io
import os
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

SPEC = importlib.util.spec_from_file_location("check_quality", Path(__file__).with_name("check-quality.py"))
quality = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(quality)


def elf64(alignment=16384):
    # A minimal ELF header plus one PT_LOAD. Test the alignment gate without
    # downloading a real native runtime or compiling anything.
    ident = b"\x7fELF\x02\x01" + bytes(10)
    header = struct.pack("<16sHHIQQQIHHHHHH", ident, 3, 183, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
    segment = struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 4096, 4096, alignment)
    return header + segment + bytes(4096 - len(header) - len(segment))


class ApkQualityTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.build = self.root / "sample/build"
        self.release = self.build / "outputs/apk/release"
        self.release.mkdir(parents=True)
        self.model = b"test model"
        self.licenses = self.root / "vad/src/main/assets/licenses"
        self.licenses.mkdir(parents=True)
        for name in ("Silero-VAD-LICENSE.txt", "ONNX-Runtime-LICENSE.txt"):
            (self.licenses / name).write_bytes(b"test license")
        mapping = self.build / "outputs/mapping/release/mapping.txt"
        mapping.parent.mkdir(parents=True)
        mapping.write_text("io.github.pnthang04.vad.SileroVad -> a.b:\n", encoding="utf-8")
        aar = self.root / "vad/build/outputs/aar/vad-release.aar"
        aar.parent.mkdir(parents=True)
        with ZipFile(aar, "w") as archive:
            archive.writestr("assets/silero_vad.onnx", self.model)
        debug = self.build / "outputs/apk/debug/sample-debug.apk"
        debug.parent.mkdir(parents=True)
        self.write_apk(debug, quality.EXPECTED_ABIS, ZIP_STORED)
        self.write_apk(self.release / "sample-universal-release.apk", quality.EXPECTED_ABIS)
        for abi in quality.EXPECTED_ABIS:
            self.write_apk(self.release / f"sample-{abi}-release.apk", {abi})

    def write_apk(self, path, abis, compression=ZIP_DEFLATED, alignment=16384):
        with ZipFile(path, "w", compression=compression) as archive:
            archive.writestr("assets/silero_vad.onnx", self.model)
            for license_file in self.licenses.iterdir():
                archive.write(license_file, f"assets/licenses/{license_file.name}")
            for abi in abis:
                for library in ("libonnxruntime.so", "libonnxruntime4j_jni.so"):
                    archive.writestr(f"lib/{abi}/{library}", elf64(alignment))

    def check(self):
        with patch.object(quality, "ROOT", self.root), \
             patch.object(quality, "MODEL_SHA", hashlib.sha256(self.model).hexdigest()), \
             patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": ""}), contextlib.redirect_stdout(io.StringIO()):
            quality.check_apks()

    def test_compressed_native_libraries_pass_and_sizes_are_recorded(self):
        self.check()
        with (self.build / "apk-sizes.csv").open(encoding="utf-8", newline="") as file:
            rows = list(csv.DictReader(file))
        self.assertEqual(6, len(rows))
        debug, *releases = rows
        self.assertEqual(debug["native_raw_bytes"], debug["native_zip_bytes"])
        for row in releases:
            self.assertLess(int(row["native_zip_bytes"]), int(row["native_raw_bytes"]))

    def test_uncompressed_release_fails_even_if_under_budget(self):
        self.write_apk(self.release / "sample-arm64-v8a-release.apk", {"arm64-v8a"}, ZIP_STORED)
        with self.assertRaisesRegex(AssertionError, "native library is not deflated"):
            self.check()

    def test_size_budget_is_enforced(self):
        self.assertEqual(20 * 1024**2, quality.ARM64_APK_MAX_BYTES)
        with patch.object(quality, "ARM64_APK_MAX_BYTES", 1):
            with self.assertRaisesRegex(AssertionError, "20 MiB APK budget"):
                self.check()

    def test_compression_does_not_bypass_elf_alignment(self):
        self.write_apk(self.release / "sample-arm64-v8a-release.apk", {"arm64-v8a"}, alignment=4096)
        with self.assertRaisesRegex(AssertionError, "incompatible with 16 KiB pages"):
            self.check()

    def test_missing_abi_fails(self):
        (self.release / "sample-x86-release.apk").unlink()
        with self.assertRaisesRegex(AssertionError, "Missing release APKs"):
            self.check()


class LintQualityTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name) / "android"
        for module in ("sample", "vad"):
            for variant in ("debug", "release"):
                report = self.root / module / f"build/reports/lint-results-{variant}.xml"
                report.parent.mkdir(parents=True, exist_ok=True)
                report.write_text("<issues/>", encoding="utf-8")

    def check(self):
        with patch.object(quality, "ROOT", self.root), \
             patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": ""}):
            quality.check_lint()

    def test_all_reports_are_required_and_clean_reports_pass(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.check()
            (self.root / "sample/build/reports/lint-results-release.xml").unlink()
            with self.assertRaisesRegex(SystemExit, "1 errors or missing reports"):
                self.check()

    def test_missing_class_is_reported_and_fails_quality_gate(self):
        source = self.root / "sample/src/main/AndroidManifest.xml"
        report = self.root / "sample/build/reports/lint-results-debug.xml"
        report.write_text(
            '<issues><issue id="MissingClass" severity="Error" message="Class not found">'
            f'<location file="{source.as_posix()}" line="10" column="19"/>'
            '</issue></issues>', encoding="utf-8",
        )
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            with self.assertRaisesRegex(SystemExit, "1 errors or missing reports"):
                self.check()
        self.assertIn("file=android/sample/src/main/AndroidManifest.xml,line=10,col=19", output.getvalue())
        self.assertIn("[MissingClass]", output.getvalue())


if __name__ == "__main__":
    unittest.main()
