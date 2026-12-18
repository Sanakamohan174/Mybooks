# PDF Splitter for Android

A small offline app that reads, splits and edits PDFs. It lives next to BookShelf in this repo and builds as its own APK.

**Download:** https://github.com/Sanakamohan174/Mybooks/releases/download/pdf-splitter/PdfSplitter.apk

## Read
- Scroll through every page, pinch to zoom (up to 5x) or double tap to zoom in and out
- Tap the page number to jump to a page
- PDFs opened or shared from other apps open in the reader

## Split
- **Every page:** one PDF per page
- **Page ranges:** type `1-5, 6-10, 11-` and each range becomes a PDF (`11-` runs to the last page)
- **Every N pages:** equal parts, the last one holds what's left
- **Pick pages:** tap pages on the thumbnail grid (or type `1, 3, 5-8`) and save them as one PDF or as separate PDFs
- **By size:** type the largest size each file can be (for example 30 MB), and optionally the most pages per file. Each file gets as many pages as fit, in order. A single page bigger than the limit gets a file of its own, and the app says so
- Password-protected PDFs: asks for the password; the split files are saved without it
- Pages are copied whole, so text stays selectable and images keep their quality
- Output goes to `Download/PdfSplitter/<name of the PDF>/`, named like `Report_p1-5.pdf`
- Open or share each file, or share them all at once
- "Open with" and "Share to" PDF Splitter work from other apps

## Edit
- **Pages:** pick pages, then turn them, move them earlier or later (or to a page number), remove them, or add all pages of another PDF
- **Mark up:** draw or sign with a pen, highlight, add typed text, erase marks, undo
- Saves as a new file, `Download/PdfSplitter/<name>/<name>_edited.pdf`; the original is never changed
- The words already in a PDF can't be changed; typed text is added on top (DejaVu Sans font, see `src/main/assets/fonts/`)

## Build
`./gradlew :pdfsplitter:assembleRelease`. GitHub Actions (`.github/workflows/pdf-splitter.yml`) runs the unit tests,
builds the APK and puts it on the `pdf-splitter` release. Splitting is done with PdfBox-Android.
