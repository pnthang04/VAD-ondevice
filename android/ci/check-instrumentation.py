"""Validate raw AndroidJUnitRunner results and emit JUnit XML for CI."""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def write_results(report, destination):
    output = report.read_text(encoding="utf-8")
    suite = ET.Element("testsuite")
    pending = None
    finished = set()
    fields = {}
    for line in output.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, separator, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            if separator:
                fields[key] = value
        if not line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            continue
        code = int(line.split(": ", 1)[1])
        if code in (0, 1):
            case = (fields["class"], fields["test"])
            if code == 1:
                if pending is not None or case in finished:
                    raise ValueError(f"Unexpected test start: {case}")
                pending = case
            else:
                if pending != case:
                    raise ValueError(f"Unexpected test completion: {case}")
                finished.add(case)
                ET.SubElement(suite, "testcase", classname=case[0], name=case[1])
                pending = None
        elif code < 0:
            raise ValueError(f"Test failed or was skipped ({code}): {fields}")
        fields.clear()

    count = len(finished)
    if (pending is not None or not count
            or not re.search(rf"^OK \({count} tests?\)\s*$", output, re.MULTILINE)
            or re.findall(r"^INSTRUMENTATION_CODE: (.+)$", output, re.MULTILINE) != ["-1"]
            or re.search(r"^INSTRUMENTATION_(FAILED|ABORTED):", output, re.MULTILINE)):
        raise ValueError(f"Incomplete AndroidJUnitRunner results: {count} completed")
    suite.set("tests", str(count))
    destination.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(suite).write(destination, encoding="utf-8", xml_declaration=True)


if __name__ == "__main__":
    write_results(Path(sys.argv[1]), Path(sys.argv[2]))
