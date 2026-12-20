"""Test the packaged manifest gate against fixed aapt outputs."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

MIC = "uses-permission: name='android.permission.RECORD_AUDIO'"
INTERNET = "uses-permission: name='android.permission.INTERNET'"
NETWORK = "uses-permission-sdk-23: name='android.permission.ACCESS_NETWORK_STATE'"
PROVIDER = 'A: android:name="ai.onnxruntime.TelemetryInitializer"'
SCRIPT = Path(__file__).with_name("verify-apk-manifest.sh").resolve()


class ManifestGateTest(unittest.TestCase):
    def test_manifest_policy(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            aapt = root / "build-tools/34.0.0/aapt"
            aapt.parent.mkdir(parents=True)
            aapt.write_text(
                '#!/usr/bin/env bash\n'
                'case "$2" in\n'
                'permissions) printf "%s\\n" "$MOCK_PERMISSIONS";;\n'
                'xmltree) printf "%s\\n" "$MOCK_MANIFEST";;\n'
                '*) exit 2;;\n'
                'esac\n',
                encoding="utf-8", newline="\n",
            )
            aapt.chmod(0o755)
            for permissions, manifest, expected in (
                (MIC, "", 0),
                ("", "", 1),
                (MIC + "\n" + INTERNET, "", 1),
                (MIC + "\n" + NETWORK, "", 1),
                (MIC, PROVIDER, 1),
            ):
                with self.subTest(permissions=permissions, manifest=manifest):
                    env = dict(os.environ, ANDROID_HOME=root.as_posix(),
                               MOCK_PERMISSIONS=permissions, MOCK_MANIFEST=manifest)
                    result = subprocess.run(
                        ["bash", SCRIPT.as_posix(), "mock.apk"], env=env,
                        capture_output=True, text=True, timeout=10,
                    )
                    self.assertEqual(expected, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
