import runpy
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


write_results = runpy.run_path(str(Path(__file__).with_name("check-instrumentation.py")))["write_results"]
STATUS = "INSTRUMENTATION_STATUS: class=vad.Lifecycle\nINSTRUMENTATION_STATUS: test=startStop\n"
START = STATUS + "INSTRUMENTATION_STATUS_CODE: 1\n"
PASS = STATUS + "INSTRUMENTATION_STATUS_CODE: 0\n"
END = "INSTRUMENTATION_RESULT: stream=\n\nOK (1 test)\n\nINSTRUMENTATION_CODE: -1\n"


class InstrumentationResultsTest(unittest.TestCase):
    def test_requires_complete_successful_run(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "raw.log"
            xml = Path(directory) / "results.xml"
            for invalid in (
                END,
                START + END,
                START + STATUS + "INSTRUMENTATION_STATUS_CODE: -3\n" + END,
                START + PASS,
                START + PASS + END.replace("1 test", "2 tests"),
                START + PASS + END.replace("CODE: -1", "CODE: 0"),
            ):
                with self.subTest(output=invalid):
                    report.write_text(invalid, encoding="utf-8")
                    with self.assertRaises(ValueError):
                        write_results(report, xml)
                    self.assertFalse(xml.exists())
            report.write_text(START + PASS + END, encoding="utf-8")
            write_results(report, xml)
            case = ET.parse(xml).getroot().find("testcase")
            self.assertEqual({"classname": "vad.Lifecycle", "name": "startStop"}, case.attrib)
