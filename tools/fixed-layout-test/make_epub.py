"""Zips tools/fixed-layout-test/book into a valid EPUB (mimetype first, stored)."""
import os
import sys
import zipfile

here = os.path.dirname(os.path.abspath(__file__))
src = os.path.join(here, "book")
out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "fixed-layout-test.epub")
os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
with zipfile.ZipFile(out, "w") as z:
    z.write(os.path.join(src, "mimetype"), "mimetype", compress_type=zipfile.ZIP_STORED)
    for root, _, files in os.walk(src):
        for f in sorted(files):
            full = os.path.join(root, f)
            name = os.path.relpath(full, src).replace(os.sep, "/")
            if name != "mimetype":
                z.write(full, name, compress_type=zipfile.ZIP_DEFLATED)
print(out)
