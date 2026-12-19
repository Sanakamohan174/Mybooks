"""Prints the device-test summary, filtered logcat and small screenshots (base64) into the job log."""
import base64
import glob
import os
import re

out = "ci-out"
for xml in glob.glob("videoplayer/build/outputs/androidTest-results/connected/**/*.xml", recursive=True):
    text = open(xml, encoding="utf-8", errors="replace").read()
    for m in re.finditer(r'<testcase name="([^"]+)" classname="([^"]+)"[^>]*?(/>|>(.*?)</testcase>)', text, re.S):
        body = m.group(4) or ""
        status = "FAIL" if "<failure" in body else ("SKIP" if "<skipped" in body else "PASS")
        print(f"TEST {status} {m.group(2).split('.')[-1]}.{m.group(1)}")
        if status == "FAIL":
            fail = re.search(r"<failure[^>]*>(.*?)</failure>", body, re.S)
            if fail:
                print("   " + fail.group(1)[:1500].replace("\n", "\n   "))

trace = os.path.join(out, "engine-trace.txt")
if os.path.exists(trace):
    print("=====ENGINE TRACE=====")
    print(open(trace, encoding="utf-8", errors="replace").read()[-30000:])
    print("=====END ENGINE TRACE=====")

path = os.path.join(out, "logcat-filtered.txt")
if os.path.exists(path):
    print("=====LOGCAT=====")
    print(open(path, encoding="utf-8", errors="replace").read()[-20000:])
    print("=====END LOGCAT=====")

for img in sorted(glob.glob(os.path.join(out, "screens", "**", "*.jpg"), recursive=True)):
    data = base64.b64encode(open(img, "rb").read()).decode()
    print(f"=====SCREEN {os.path.basename(img)}=====")
    for i in range(0, len(data), 4000):
        print(data[i:i + 4000])
    print("=====END SCREEN=====")
