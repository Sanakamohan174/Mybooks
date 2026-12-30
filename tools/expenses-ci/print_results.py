"""Prints the device-test output, filtered logcat and screenshots (small JPEG, base64) into the job log."""
import base64
import glob
import io
import os

out = "ci-out"
for name in ["prepare.txt", "inbox.txt", "instrument.txt", "instrument-help.txt", "logcat-filtered.txt"]:
    p = os.path.join(out, name)
    if os.path.exists(p):
        print(f"====={name}=====")
        print(open(p, encoding="utf-8", errors="replace").read()[-20000:])

try:
    from PIL import Image
except ImportError:
    Image = None

for img in sorted(glob.glob(os.path.join(out, "screens", "**", "*.png"), recursive=True)):
    raw = open(img, "rb").read()
    if Image is not None:
        im = Image.open(io.BytesIO(raw)).convert("RGB")
        im.thumbnail((540, 1200))
        buf = io.BytesIO()
        im.save(buf, "JPEG", quality=70)
        raw = buf.getvalue()
    data = base64.b64encode(raw).decode()
    print(f"=====SCREEN {os.path.basename(img)}=====")
    for i in range(0, len(data), 4000):
        print(data[i:i + 4000])
    print("=====END SCREEN=====")
