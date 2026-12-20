"""Validate Gradle outputs before publishing an Android test release."""

import hashlib
import json
from pathlib import Path
import re
import shutil
import sys
import xml.etree.ElementTree as ET

tag = sys.argv[1]
build = Path("android/app/build")
apk_dir = build / "outputs/apk/debug"
element, = json.loads((apk_dir / "output-metadata.json").read_text())["elements"]
if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag) or tag != "v" + element["versionName"]:
    sys.exit("Tag does not match the Android APK version")

# The app allows lintDebug to finish even when errors are reported.
report = ET.parse(build / "reports/lint-results-debug.xml")
if any(issue.get("severity") in {"Error", "Fatal"} for issue in report.iter("issue")):
    sys.exit("Android Lint reported errors")

dist = Path("dist")
dist.mkdir(exist_ok=True)
apk = dist / f"SpeakerHeadphoneSwitchMobile-{tag}-android-debug-signed.apk"
shutil.copyfile(apk_dir / element["outputFile"], apk)
digest = hashlib.sha256(apk.read_bytes()).hexdigest()
(dist / "SHA256SUMS.txt").write_text(f"{digest}  {apk.name}\n")
