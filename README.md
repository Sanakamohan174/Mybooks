# BookShelf — PDF, EPUB & audiobook reader for Android

A Google Play Books–style reader that works fully offline. There's no limit on books, audiobooks, shelves, or how many shelves a book can be on.

## Features

**Library**
- Separate **Books** and **Audiobooks** tabs, with a third **Shelves** tab
- "Continue reading" / "Continue listening" rows
- Search, sort (recently opened, recently added, title, author), and filters (PDF/EPUB, not started, in progress, finished)
- Covers come from the EPUB, the first PDF page, or the audio file's embedded art. Books without one get a generated cover
- Long-press any book to open it, add it to shelves, edit its title/author, mark it finished or unread, or delete it
- Duplicates are detected automatically
- "Open with BookShelf" works from file managers, Downloads, WhatsApp and other apps

**Shelves (unlimited)**
- Create, rename and delete shelves, and put a book on as many shelves as you like
- Books, PDFs and audiobooks can share a shelf

**EPUB reader (interactive)**
- **Page-turn mode:** real pages. The page follows your finger as you drag, a flick turns it, and tapping the left or right edge turns it too. Chapters flow into each other
- **Scroll mode** if you prefer one long page
- Tap the middle of the page to show or hide the controls (full-screen immersive reading)
- Themes: Light, Sepia, Grey and Night. Also text size, font (Original, Serif, Sans, Mono), line spacing and margins, all applied live
- Contents (table of contents), a book-wide scrubber, a page counter, and "pages left in chapter"
- Bookmarks
- Remembers your place

**PDF reader (interactive)**
- **Page-turn mode:** swipe with a 3D page-turn effect, or tap the edges
- Pinch to zoom, double-tap to zoom in on a spot, and drag to pan
- Continuous-scroll mode
- Night mode (inverted colours), go to page, a page scrubber, and bookmarks
- Remembers your page

**Audiobooks**
- Import a **whole folder** (each folder becomes one audiobook) or pick files: MP3, M4B, M4A, AAC, FLAC, OGG, Opus, WAV…
- Files play in natural order ("Part 2" comes before "Part 10")
- Background playback with lock-screen, notification, Bluetooth and headset controls
- Back 15 s, forward 30 s, and previous/next chapter
- Speed from 0.75× to 3×
- Sleep timer: 5–90 minutes, or end of chapter
- Chapter list, bookmarks at exact moments, and time left in the book
- Playback pauses when headphones are unplugged

## Build the APK

### Option 1 — GitHub (no PC setup needed)
1. Create a new GitHub repository and upload this whole folder, including the hidden `.github` folder.
2. Open the repo's **Actions** tab. The **Build APK** workflow runs automatically. You can also click **Run workflow**.
3. When it finishes (about 5–8 min), open the run and download **BookShelf-apk** from **Artifacts**.
4. Unzip it and install `app-release.apk` on your phone. You may need to allow "Install unknown apps".

### Option 2 — Android Studio
1. Open this folder in Android Studio (Ladybug or newer) and let Gradle sync.
2. Plug in your phone with USB debugging on, then press **Run** ▶.
   Or choose **Build → Build APK(s)** and install the APK from `app/build/outputs/apk/`.

Requirements: Android 8.0+ (minSdk 26), target SDK 35.

## Project layout
```
app/src/main/java/com/bookshelf/reader/
  MainActivity.kt            entry point, "Open with" handling
  data/                      SQLite database: books, shelves, tracks, bookmarks
  importer/BookImporter.kt   copies files in, reads metadata and covers
  epub/EpubParser.kt         EPUB container/OPF/TOC parser and extractor
  audio/PlaybackService.kt   Media3 background player and sleep timer
  ui/                        library, audiobooks, shelves, dialogs
  ui/reader/                 EPUB reader, PDF reader, audiobook player
```

## Notes
- Imported files are copied into the app's private storage, so they keep working even if you delete or move the originals. Deleting a book from the app frees that space.
- The release APK is signed with the debug key so it installs directly. Use your own signing key before publishing to the Play Store.
- Password-protected PDFs and DRM-protected EPUBs or audiobooks (from Play Books, Kindle, Audible) can't be opened.
