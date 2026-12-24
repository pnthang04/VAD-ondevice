"""Validate Android Lint, JVM coverage and APK packaging in CI using the standard library."""
import base64
import csv
import hashlib
import os
import struct
from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
ARM64_APK_MAX_BYTES = 20 * 1024**2
MODEL_SHA = "4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c"


def summary(text):
    print(text)
    if destination := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(destination, "a", encoding="utf-8") as file:
            file.write(text + "\n")


def line_coverage(element):
    counter = element.find("counter[@type='LINE']")
    assert counter is not None, f"No line coverage for {element.attrib}"
    covered, missed = int(counter.get("covered")), int(counter.get("missed"))
    assert covered + missed > 0
    return 100 * covered / (covered + missed)


def escape_annotation(value, property_value=False):
    value = str(value).replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    if property_value:
        value = value.replace(":", "%3A").replace(",", "%2C")
    return value


def check_lint():
    failures = 0
    summary("### Android Lint (errors and fatal issues)")
    for module in ("sample", "vad"):
        for variant in ("debug", "release"):
            report = ROOT / module / f"build/reports/lint-results-{variant}.xml"
            if not report.is_file():
                print(f"::error::Missing lint XML: {module}/{variant}")
                failures += 1
                continue
            issues = [issue for issue in ET.parse(report).iter("issue")
                      if issue.get("severity", "").lower() in {"error", "fatal"}]
            summary(f"- {module}/{variant}: {len(issues)} errors")
            failures += len(issues)
            for issue in issues:
                message = f"{module}/{variant} [{issue.get('id')}]: {issue.get('message')}"
                properties = []
                location = issue.find("location")
                if location is not None:
                    file = Path(location.get("file", ""))
                    if not file.is_absolute():
                        file = ROOT / module / file
                    try:
                        relative = file.resolve().relative_to(ROOT.parent)
                    except ValueError:
                        pass
                    else:
                        properties.append(f"file={escape_annotation(relative.as_posix(), True)}")
                        for field in ("line", "column"):
                            if location.get(field):
                                key = "col" if field == "column" else field
                                properties.append(f"{key}={escape_annotation(location.get(field), True)}")
                suffix = " " + ",".join(properties) if properties else ""
                print(f"::error{suffix}::{escape_annotation(message)}")
    if failures:
        raise SystemExit(f"Android Lint failed: {failures} errors or missing reports")


def report_test_failures(device=False):
    for module in ("vad", "sample"):
        directory = ("outputs/androidTest-results/connected" if device
                     else "test-results/testDebugUnitTest")
        reports = sorted((ROOT / module / "build" / directory).rglob("TEST-*.xml"))
        if not reports:
            print(f"::error::No test XML for {module}/{directory}; inspect Gradle output for failures before test execution")
        for report in reports:
            for case in ET.parse(report).iter("testcase"):
                for failure in (*case.findall("failure"), *case.findall("error")):
                    name = f"{module}: {case.get('classname')}.{case.get('name')}"
                    message = failure.get("message") or "Test failed"
                    details = "\n".join((failure.text or "").splitlines()[:15])
                    print(f"::error::{escape_annotation(name + ': ' + message + chr(10) + details)}")


def check_coverage():
    thresholds = {
        "vad": {
            "SileroVad.kt": 65,
            "VadEventDetector.kt": 80,
            "PcmFrameAssembler.kt": 80,
            "UtteranceSegmenter.kt": 90,
            "VadConfig.kt": 90,
            "io/github/pnthang04/vad/CaptureHealth": 80,
        },
        "sample": {"SessionStats.kt": 80, "DeviceCheck.kt": 90},
    }
    summary("### JVM line coverage")
    summary("| Module / file | Coverage | Minimum |\n|---|---:|---:|")
    failures = []
    for module, gates in thresholds.items():
        reports = list((ROOT / module / "build/reports/jacoco/unitTestCoverage").rglob("*.xml"))
        assert len(reports) == 1, f"Expected one coverage XML for {module}, found {reports}"
        report = ET.parse(reports[0]).getroot()
        summary(f"| {module} (all classes) | {line_coverage(report):.1f}% | reported |")
        for name, minimum in gates.items():
            tag = "sourcefile" if name.endswith(".kt") else "class"
            elements = [e for e in report.iter(tag) if e.get("name") == name]
            assert len(elements) == 1, f"Missing or duplicated coverage element {name}"
            value = line_coverage(elements[0])
            summary(f"| {name} | {value:.1f}% | {minimum}% |")
            if value < minimum:
                failures.append(f"{name}: {value:.1f}% < {minimum}%")
        tests = list((ROOT / module / "build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        cases = [c for report in tests for c in ET.parse(report).iter("testcase")]
        assert cases, f"No JVM tests for {module}"
        assert all(c.find("skipped") is None for c in cases), f"Skipped JVM tests in {module}"
        assert all(c.find("failure") is None and c.find("error") is None for c in cases)
        if module == "vad":
            required = {
                ("io.github.pnthang04.vad.CaptureHealthTest", "negativeReadRemainsTerminalWhenStopWasRequested"),
                ("io.github.pnthang04.vad.CoreSdkTest", "corruptModelFailsAndDoesNotPoisonSubsequentSessions"),
                ("io.github.pnthang04.vad.CoreSdkTest", "modelWithUnexpectedOutputNameIsRejectedAtLoad"),
                ("io.github.pnthang04.vad.CoreSdkTest", "modelCloseSerializesWithInferenceAndReset"),
                ("io.github.pnthang04.vad.CoreSdkTest", "modelResetCloseAndInvalidFrame"),
                ("io.github.pnthang04.vad.UtteranceSegmenterTest", "matchesReferenceSpansAndAudio"),
                ("io.github.pnthang04.vad.VectorTest", "optimizedModelMatchesReferenceAndResets"),
                ("io.github.pnthang04.vad.VectorTest", "originalModelMatchesReferenceAndResets"),
            }
            executed = {(c.get("classname"), c.get("name")) for c in cases}
            assert required <= executed, f"Missing JVM regression tests: {required - executed}"
    assert not failures, "; ".join(failures)


def check_benchmark():
    """Decode evidence from this run and require one record for every benchmark."""
    raw = ROOT / "vad/build/vad-benchmark.b64"
    destination = raw.with_suffix(".log")
    assert raw.is_file(), f"Missing benchmark evidence file: {raw}"
    lines = [base64.b64decode(line, validate=True).decode("utf-8")
             for line in raw.read_bytes().splitlines()]
    assert all(line.startswith("VAD_BENCHMARK ") and "\n" not in line and "\r" not in line
               for line in lines), "Malformed benchmark record"
    destination.write_text("\n".join(lines) + "\n", encoding="utf-8")
    labels = ("model+detector", "soak=capture_cycles", "soak=realtime_pcm", "soak=long_pcm")
    errors = []
    api = os.environ.get("VAD_EMULATOR_API", "unknown")
    for label in labels:
        matches = [line for line in lines if line.startswith(f"VAD_BENCHMARK {label} ")]
        if len(matches) != 1:
            errors.append(f"Expected one benchmark measurement for {label}, got {len(matches)}")
        else:
            print(f"::notice::{escape_annotation(f'Android API {api} x86_64 emulator: {matches[0]}')}")
    if len(lines) != len(labels):
        errors.append(f"Expected {len(labels)} total benchmark measurements, got {len(lines)}")
    assert not errors, "\n".join(errors)


def verify_elf_page_size(data, name):
    # 64-bit Android ABIs use little-endian ELF. PT_LOAD segments must be
    # aligned for 16 KiB pages, including all native dependencies in the APK.
    assert data[:6] == b"\x7fELF\x02\x01", f"Expected ELF64: {name}"
    header = struct.unpack_from("<16sHHIQQQIHHHHHH", data)
    offset, entry_size, count = header[5], header[9], header[10]
    assert entry_size >= 56 and offset + entry_size * count <= len(data), name
    loads = 0
    for index in range(count):
        segment = struct.unpack_from("<IIQQQQQQ", data, offset + index * entry_size)
        if segment[0] != 1:  # PT_LOAD
            continue
        loads += 1
        file_offset, address, alignment = segment[2], segment[3], segment[7]
        assert alignment >= 16384 and alignment & (alignment - 1) == 0, (
            f"{name}: ELF PT_LOAD alignment {alignment} is incompatible with 16 KiB pages"
        )
        assert (file_offset - address) % alignment == 0, f"Misaligned ELF PT_LOAD: {name}"
    assert loads, f"No ELF PT_LOAD segments: {name}"


def native_sizes(archive):
    libraries = [entry for entry in archive.infolist()
                 if entry.filename.startswith("lib/") and entry.filename.endswith(".so")]
    return sum(entry.file_size for entry in libraries), sum(entry.compress_size for entry in libraries)


def check_apks():
    build = ROOT / "sample/build"
    debug = build / "outputs/apk/debug/sample-debug.apk"
    release = build / "outputs/apk/release"
    mapping = build / "outputs/mapping/release/mapping.txt"
    assert mapping.is_file() and mapping.stat().st_size > 0, "R8 mapping missing"
    mapping_lines = mapping.read_text(encoding="utf-8").splitlines()
    assert any(line.startswith("io.github.pnthang04.vad.SileroVad -> ") and
               line != "io.github.pnthang04.vad.SileroVad -> io.github.pnthang04.vad.SileroVad:"
               for line in mapping_lines), "VAD class was not obfuscated by R8"
    baseline = debug.stat().st_size
    with ZipFile(debug) as archive:
        baseline_abis = {n.split("/")[1] for n in archive.namelist()
                         if n.startswith("lib/") and n.endswith("/libonnxruntime.so")}
        debug_native = native_sizes(archive)
    assert baseline_abis == EXPECTED_ABIS, f"Unexpected debug ABIs: {baseline_abis}"
    summary("### APK sizes (same CI build, actual APK file bytes)")
    summary("| APK | Bytes | MiB | Reduction | Native raw bytes | Native ZIP bytes |\n"
            "|---|---:|---:|---:|---:|---:|")
    rows = [(debug.name, baseline, 0.0, *debug_native)]
    size_failures = []
    artifacts = sorted(release.glob("*.apk"))
    expected = {"universal"} | EXPECTED_ABIS
    seen = set()
    for apk in artifacts:
        with ZipFile(apk) as archive:
            names = archive.namelist()
            native_raw, native_zip = native_sizes(archive)
            for entry in archive.infolist():
                if entry.filename.startswith("lib/") and entry.filename.endswith(".so"):
                    if entry.compress_type != ZIP_DEFLATED:
                        size_failures.append(f"{apk.name}: native library is not deflated: {entry.filename}")
            assert hashlib.sha256(archive.read("assets/silero_vad.onnx")).hexdigest() == MODEL_SHA
            for license_name in ("Silero-VAD-LICENSE.txt", "ONNX-Runtime-LICENSE.txt"):
                asset = f"assets/licenses/{license_name}"
                assert archive.read(asset) == (ROOT / "vad/src/main" / asset).read_bytes(), (apk, asset)
            abis = {n.split("/")[1] for n in names if n.startswith("lib/") and n.endswith(".so")}
            abi = apk.name.removeprefix("sample-").removesuffix("-release.apk")
            assert abi in expected and abi not in seen, f"Unexpected APK: {apk}"
            seen.add(abi)
            assert abis == (baseline_abis if abi == "universal" else {abi}), (apk, abis)
            for native_abi in abis:
                for library in ("libonnxruntime.so", "libonnxruntime4j_jni.so"):
                    assert f"lib/{native_abi}/{library}" in names, (apk, library)
            for name in names:
                if name.startswith(("lib/arm64-v8a/", "lib/x86_64/")) and name.endswith(".so"):
                    verify_elf_page_size(archive.read(name), f"{apk.name}:{name}")
            assert not any(n.startswith("assets/testvectors/") for n in names)
        size = apk.stat().st_size
        if abi != "universal" and size >= baseline:
            size_failures.append(f"ABI APK did not shrink: {apk}")
        if abi == "arm64-v8a" and size > ARM64_APK_MAX_BYTES:
            size_failures.append(f"ARM64 sample exceeds the 20 MiB APK budget: {size}")
        rows.append((apk.name, size, 100 * (baseline - size) / baseline, native_raw, native_zip))
    assert seen == expected, f"Missing release APKs: {expected - seen}"
    for name, size, reduction, native_raw, native_zip in rows:
        summary(f"| {name} | {size:,} | {size / 1024**2:.2f} | {reduction:.1f}% | "
                f"{native_raw:,} | {native_zip:,} |")
    aar_size = (ROOT / "vad/build/outputs/aar/vad-release.aar").stat().st_size
    summary(f"Release AAR: {aar_size:,} bytes ({aar_size / 1024**2:.2f} MiB)")
    with (build / "apk-sizes.csv").open("w", encoding="utf-8", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(["apk", "bytes", "reduction_percent", "native_raw_bytes", "native_zip_bytes"])
        writer.writerows(rows)
    for failure in size_failures:
        print(f"::error::{escape_annotation(failure)}")
    assert not size_failures, "; ".join(size_failures)


if __name__ == "__main__":
    import sys
    {"lint": check_lint, "coverage": check_coverage, "apk": check_apks, "benchmark": check_benchmark,
     "junit-failures": report_test_failures,
     "device-failures": lambda: report_test_failures(device=True)}[sys.argv[1]]()
