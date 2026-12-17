// Renders the test book's fixed-layout pages in headless Chrome the way the reader does, twice:
//  "reflow": with the reader's reflow styles and page-turn script (what the app did before), and
//  "fixed":  with the fixed-layout script (what the app does now for pre-paginated books).
// It counts how many of each page's text blocks are actually visible on the phone-sized screen.
// The fixed path must show every block and fit the whole page; the reflow result is reported for comparison.
//
// Usage: node render-test.mjs <reader-web dir> <output dir>   (CHROME_PATH points at Chrome)
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import puppeteer from "puppeteer-core";

const here = path.dirname(new URL(import.meta.url).pathname);
const webDir = path.resolve(process.argv[2] || "../../app/build/reader-web");
const outDir = path.resolve(process.argv[3] || "out");
fs.mkdirSync(outDir, { recursive: true });
const books = { fixed: path.join(here, "book", "OEBPS"), reflow: path.join(here, "reflow-book", "OEBPS") };
// Same types the app's EpubClient uses: .html is served as HTML, .xhtml as XHTML.
const mime = { ".xhtml": "application/xhtml+xml", ".html": "text/html", ".css": "text/css", ".svg": "image/svg+xml" };

const server = http.createServer((req, res) => {
  const [, which, ...rest] = decodeURIComponent(req.url.split("?")[0]).split("/");
  const bookDir = books[which];
  const file = bookDir && path.join(bookDir, path.normalize(rest.join("/")).replace(/^([/\\])+/, ""));
  if (!file || !file.startsWith(bookDir) || !fs.existsSync(file)) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { "Content-Type": mime[path.extname(file)] || "application/octet-stream" });
  fs.createReadStream(file).pipe(res);
});
await new Promise((r) => server.listen(0, "127.0.0.1", r));
const origin = `http://127.0.0.1:${server.address().port}/`;

const script = (name) => fs.readFileSync(path.join(webDir, name), "utf8");
const pagedStyle = script("paged-style.js"), pagedJs = script("paged.js"), fixedJs = script("fixed.js");
const scrollStyle = script("scroll-style.js"), scrollJs = script("scroll.js");

const browser = await puppeteer.launch({
  executablePath: process.env.CHROME_PATH,
  headless: true,
  args: ["--no-sandbox", "--disable-gpu"],
});
// A phone screen in CSS pixels. Not "mobile" emulation: the app's WebView ignores the page's viewport meta.
const viewport = { width: 411, height: 780, deviceScaleFactor: 2 };

async function render(pageName, mode) {
  const page = await browser.newPage();
  await page.setViewport(viewport);
  const logs = [];
  page.on("console", (m) => logs.push(m.text()));
  page.on("pageerror", (e) => logs.push("pageerror: " + e.message));
  await page.evaluateOnNewDocument(() => {
    window.ReaderBridge = { onPage() {}, onReady() {}, onEdge() {}, onTap() {}, onScroll() {} };
  });
  await page.goto(origin + (mode === "scroll" || pageName.startsWith("Text/") ? "reflow/" : "fixed/") + pageName, { waitUntil: "load" });
  if (mode === "reflow") {
    await page.evaluate(pagedStyle);
    await page.evaluate(pagedJs);
    await page.evaluate("__R.fixSparse();__R.goFraction(0);");
  } else if (mode === "scroll") {
    await page.evaluate(scrollStyle);
    await page.evaluate(scrollJs);
  } else {
    await page.evaluate(fixedJs);
    await page.evaluate("__F.fit();");
  }
  await new Promise((r) => setTimeout(r, 400));
  const result = await page.evaluate(() => {
    const vw = innerWidth, vh = innerHeight;
    const blocks = [...document.querySelectorAll(".t")];
    const visible = blocks.filter((e) => {
      const cs = getComputedStyle(e);
      if (cs.display === "none" || cs.visibility === "hidden" || +cs.opacity === 0) return false;
      const r = e.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && r.right > 0 && r.bottom > 0 && r.left < vw && r.top < vh;
    });
    const missing = blocks.filter((e) => !visible.includes(e)).map((e) => e.textContent.trim());
    const b = document.body.getBoundingClientRect();
    return {
      blocks: blocks.length,
      visible: visible.length,
      missing,
      pageBox: [Math.round(b.left), Math.round(b.top), Math.round(b.right), Math.round(b.bottom)],
      fitsScreen: b.left >= -1 && b.top >= -1 && b.right <= vw + 1 && b.bottom <= vh + 1,
      scale: window.__F ? window.__F.s : null,
      pages: window.__R ? window.__R.total : null,
      textOnScreen: (() => {
        const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT); let n = 0;
        while (w.nextNode()) {
          const t = w.currentNode, s = t.nodeValue.trim(); if (!s) continue;
          const r = document.createRange(); r.selectNodeContents(t);
          if ([...r.getClientRects()].some((q) => q.width > 0 && q.height > 0 && q.right > 0 && q.bottom > 0 && q.left < vw && q.top < vh)) n += s.length;
        }
        return n;
      })(),
    };
  });
  await page.screenshot({ path: path.join(outDir, `${path.basename(pageName).replace(/\.x?html$/, "")}-${mode}.png`) });
  await page.close();
  return { ...result, logs };
}

let failed = false;
for (const p of ["page1.xhtml", "page2.xhtml"]) {
  const before = await render(p, "reflow");
  const after = await render(p, "fixed");
  console.log(`${p} reflow (old path): ${before.visible}/${before.blocks} text blocks visible; missing: ${JSON.stringify(before.missing)}`);
  console.log(`${p} fixed  (new path): ${after.visible}/${after.blocks} visible, page box ${after.pageBox}, scale ${after.scale}, fits screen ${after.fitsScreen}`);
  for (const l of [...before.logs, ...after.logs]) console.log("   console: " + l);
  if (after.visible !== after.blocks || !after.fitsScreen) { failed = true; console.log(`FAIL: ${p} fixed-layout page is not fully visible`); }
  if (before.visible === before.blocks) console.log(`NOTE: ${p} the old reflow path also showed every block`);
}
// Ordinary reflowable book (XHTML 1.1 in .html files, like many publishers' EPUB 2 books):
// the first screen of each chapter must show its text in both reading modes.
for (const p of ["Text/contents.html", "Text/script.html"]) {
  for (const mode of ["reflow", "scroll"]) {
    const r = await render(p, mode);
    const label = mode === "reflow" ? "page turn" : "scroll";
    console.log(`${p} ${label}: ${r.textOnScreen} characters on the first screen${r.pages ? `, ${r.pages} pages` : ""}`);
    for (const l of r.logs) console.log("   console: " + l);
    if (r.textOnScreen < (p.endsWith("contents.html") ? 20 : 300)) { failed = true; console.log(`FAIL: ${p} shows too little text in ${label} mode`); }
    if (mode === "reflow" && p.endsWith("script.html") && !(r.pages > 5)) { failed = true; console.log(`FAIL: ${p} should run to many pages`); }
  }
}
await browser.close();
server.close();
if (failed) process.exit(1);
console.log("Fixed-layout render test passed.");
