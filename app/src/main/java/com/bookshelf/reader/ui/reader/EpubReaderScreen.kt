package com.bookshelf.reader.ui.reader

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Toc
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bookshelf.reader.data.Book
import com.bookshelf.reader.epub.EpubParser
import com.bookshelf.reader.ui.AppViewModel
import com.bookshelf.reader.ui.ImmersiveMode
import com.bookshelf.reader.ui.PageMode
import com.bookshelf.reader.ui.ReaderFont
import com.bookshelf.reader.ui.ReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlin.math.floor
import kotlin.math.roundToInt

private class EpubState(
    val root: File,
    val pkg: EpubParser.EpubPackage,
    val toc: List<EpubParser.TocEntry>,
    /** Spine entries left out because their file couldn't be unpacked. */
    val missingChapters: List<String> = emptyList(),
)

@Composable
fun EpubReaderScreen(vm: AppViewModel, book: Book) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<EpubState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(book.id) {
        try {
            state = withContext(Dispatchers.IO) {
                val root = File(context.filesDir, "epub/${book.id}")
                val done = File(root, ".complete")
                if (!done.exists() || runCatching { done.readText() }.getOrNull() != EpubParser.EXTRACT_VERSION) {
                    root.deleteRecursively()
                    EpubParser.extract(File(book.filePath), root)
                }
                val full = EpubParser.readPackage(root)
                if (full.spine.isEmpty()) throw IOException("This book has no chapters listed.")
                // Leave out chapters that couldn't be unpacked, so the rest of the book still opens.
                val pkg = full.copy(spine = full.spine.filter { File(root, it).isFile })
                val missing = full.spine.filterNot { File(root, it).isFile }
                if (pkg.spine.isEmpty()) {
                    root.deleteRecursively()
                    throw IOException("Every chapter in this file is damaged, so there's nothing to show.")
                }
                val toc = runCatching { EpubParser.readToc(root, pkg) }.getOrDefault(emptyList())
                EpubState(root, pkg, toc, missing)
            }
        } catch (e: Exception) {
            error = "Couldn't open this EPUB.\n${e.message ?: ""}"
        }
    }

    val s = state
    val err = error
    when {
        err != null -> ReaderError(err) { vm.back() }
        s == null -> ReaderLoading()
        else -> EpubReaderContent(vm, book, s)
    }
}

// ------------------------------------------------------------------ WebView glue

private class EpubController(
    val root: File,
    val spine: List<String>,
    /** Spine paths that are fixed-layout pages; they're shown whole, scaled to fit, with no reader styles. */
    val fixedPages: Set<String> = emptySet(),
) {
    var webView: WebView? = null
    /** The reader's text size; fixed-layout pages always use 100 so their text stays where the page put it. */
    var textZoom: Int = 100
    var css: String = ""
    var paged: Boolean = true
    var pendingFraction: Float = 0f
    var pendingFragment: String? = null

    var onChapterLoaded: (Int) -> Unit = {}
    var onPosition: (Float) -> Unit = {}
    var onPageInfo: (Int, Int) -> Unit = { _, _ -> }
    var onTap: () -> Unit = {}
    var onEdge: (Int) -> Unit = {}

    var currentIndex = 0

    /** Recent console messages, JS errors and requests, for "Show debug info". */
    private val log = java.util.ArrayDeque<String>()
    /** Chapter path -> how it was handed to the WebView. */
    val servedAs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val t0 = System.currentTimeMillis()

    fun addLog(line: String) {
        val t = (System.currentTimeMillis() - t0) / 100 / 10.0
        synchronized(log) {
            log.addLast("[${t}s] $line")
            while (log.size > 200) log.removeFirst()
        }
    }

    fun logLines(): List<String> = synchronized(log) { log.toList() }

    fun urlFor(index: Int): String = BOOK_ORIGIN + spine[index.coerceIn(0, spine.lastIndex)]
        .split('/').joinToString("/") { Uri.encode(it) }

    /** Path inside the book for one of our own URLs, or null for anything else. */
    fun pathOf(url: Uri?): String? {
        if (url == null || url.scheme != "https" || url.host != BOOK_HOST) return null
        return EpubParser.resolvePath("", url.encodedPath ?: return null)
    }

    fun isFixed(index: Int): Boolean = spine.getOrNull(index)?.let { it in fixedPages } == true

    fun indexOfUrl(url: String?): Int {
        val path = pathOf(url?.let { Uri.parse(it) }) ?: return -1
        return spine.indexOf(path)
    }

    fun load(index: Int, fraction: Float, fragment: String? = null) {
        val wv = webView ?: return
        pendingFraction = fraction.coerceIn(0f, 1f)
        pendingFragment = fragment
        currentIndex = index.coerceIn(0, spine.lastIndex)
        val fixed = isFixed(currentIndex)
        addLog("load chapter ${currentIndex + 1}: ${spine[currentIndex]}" + if (fixed) " (fixed layout)" else "")
        wv.settings.textZoom = if (fixed) 100 else textZoom
        // Fixed pages can be pinch-zoomed to read small print; reflowed text uses the text size instead.
        wv.settings.setSupportZoom(fixed)
        wv.settings.builtInZoomControls = fixed
        wv.settings.displayZoomControls = false
        wv.alpha = 0f
        val token = ++loadToken
        wv.loadUrl(urlFor(currentIndex))
        // The page is shown when it reports ready. Never leave it invisible if that signal doesn't come.
        wv.postDelayed({
            if (token == loadToken && webView === wv && wv.alpha < 1f) {
                addLog("no ready signal after 2.5s; showing the page anyway")
                wv.alpha = 1f
            }
        }, 2500)
    }

    private var loadToken = 0

    fun js(code: String) {
        webView?.evaluateJavascript(code, null)
    }

    /** Re-applies styles (font size, theme…) and returns to the same spot in the chapter. */
    fun restyle(fraction: Float) {
        if (isFixed(currentIndex)) return
        js(styleJs(css))
        webView?.postDelayed({ restore(fraction) }, 150)
    }

    fun restore(fraction: Float) {
        if (isFixed(currentIndex)) return
        val f = fraction.coerceIn(0f, 1f)
        js(if (paged) "window.__R&&__R.goFraction($f)" else "window.scrollTo(0,(document.documentElement.scrollHeight-window.innerHeight)*$f)")
    }
}

internal const val READER_VIEWPORT = "width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no"
private val VIEWPORT_META = Regex("""<meta\b[^>]*\bname\s*=\s*["']viewport["'][^>]*>""", RegexOption.IGNORE_CASE)
private val HEAD_OPEN = Regex("""<head\b[^>]*>""", RegexOption.IGNORE_CASE)

/**
 * Replaces any viewport the chapter sets with a phone-width one that can't be zoomed. Without it the WebView
 * shrinks a page that is wider than the screen (paged mode lays pages side by side) down to a quarter size.
 */
internal fun withReaderViewport(doc: String): String {
    val cleaned = doc.replace(VIEWPORT_META, "")
    val head = HEAD_OPEN.find(cleaned) ?: return doc
    val tag = "<meta name=\"viewport\" content=\"$READER_VIEWPORT\"/>"
    return cleaned.substring(0, head.range.last + 1) + tag + cleaned.substring(head.range.last + 1)
}

internal fun styleJs(css: String) =
    "(function(){var m=document.querySelector('meta[name=\"viewport\"]');if(!m&&document.head){m=document.createElement('meta');" +
        "m.name='viewport';m.content='$READER_VIEWPORT';document.head.appendChild(m);}" +
        "var s=document.getElementById('__rs');if(!s){s=document.createElement('style');s.id='__rs';" +
        "(document.head||document.documentElement).appendChild(s);}s.textContent=${JSONObject.quote(css)};})();"

/**
 * Paged mode: the chapter is laid out in CSS columns one screen wide. Dragging moves the page with
 * your finger, release snaps to the next/previous page with an eased slide; taps on the left/right
 * edge turn pages and a tap in the middle shows the menus. Reaching either end asks for the next chapter.
 */
internal const val PAGED_JS = """
(function(){
if(window.__R){window.__R.go(window.__R.cur,false);return;}
var R=window.__R={cur:0,total:1};
function W(){return document.documentElement.clientWidth||window.innerWidth;}
function el(){return document.body;}
(function(){var b=document.body;if(!b)return;var h=document.documentElement.clientHeight||window.innerHeight;
 if(b.getBoundingClientRect().height<h*0.5){console.log('reader: page height came out as '+Math.round(b.getBoundingClientRect().height)+'px; using '+window.innerHeight+'px');
  document.documentElement.style.setProperty('height',window.innerHeight+'px','important');b.style.setProperty('height',window.innerHeight+'px','important');}})();
function total(){var sw=el().scrollWidth;return Math.max(1,Math.ceil((sw-2)/W()));}
function setX(x){el().scrollLeft=x;}
function getX(){return el().scrollLeft;}
var anim=null;
function animateTo(x,done){if(anim)cancelAnimationFrame(anim);var s=getX(),d=x-s,t0=null,dur=280;
 function step(ts){if(!t0)t0=ts;var k=Math.min(1,(ts-t0)/dur);var e=1-Math.pow(1-k,3);setX(s+d*e);
  if(k<1){anim=requestAnimationFrame(step);}else{anim=null;if(done)done();}}
 anim=requestAnimationFrame(step);}
function report(){ReaderBridge.onPage(R.cur,R.total);}
R.go=function(p,animate){R.total=total();p=Math.max(0,Math.min(R.total-1,p));R.cur=p;
 if(animate){animateTo(p*W(),report);}else{setX(p*W());report();}};
R.next=function(){R.total=total();if(R.cur<R.total-1)R.go(R.cur+1,true);else ReaderBridge.onEdge(1);};
R.prev=function(){if(R.cur>0)R.go(R.cur-1,true);else ReaderBridge.onEdge(-1);};
R.goFraction=function(f){R.total=total();R.go(Math.round(f*(R.total-1)),false);};
R.goAnchor=function(id){var e=document.getElementById(id);if(!e){R.go(0,false);return;}
 var x=e.getBoundingClientRect().left+getX();R.go(Math.floor(x/W()),false);};
R.fraction=function(){return R.total>1?R.cur/(R.total-1):0;};
(function(){var all=document.body?document.body.getElementsByTagName('*'):[];
 for(var k=0;k<all.length;k++){if(getComputedStyle(all[k]).position==='fixed')all[k].style.position='static';}})();
R.fixSparse=function(){if(R.sparseFixed)return;R.sparseFixed=true;var t=total();if(t<4)return;
 var n=((document.body&&document.body.innerText)||'').replace(/\s+/g,' ').length;
 console.log('reader: fixSparse pages='+t+' chars='+n+(n/t>=120?' (book styles kept)':' (book styles dropped)'));
 if(n/t>=120)return;
 var ss=document.styleSheets;for(var i=0;i<ss.length;i++){var o=ss[i].ownerNode;if(!o||o.id!=='__rs')ss[i].disabled=true;}
 var els=document.body.querySelectorAll('[style]');
 for(var j=0;j<els.length;j++){if(!(els[j].closest&&els[j].closest('svg')))els[j].removeAttribute('style');}};
var sx=0,sy=0,st=0,down=false,moved=false,baseX=0;
document.addEventListener('touchstart',function(e){if(e.touches.length>1){down=false;return;}
 if(anim){cancelAnimationFrame(anim);anim=null;}var t=e.touches[0];sx=t.clientX;sy=t.clientY;st=Date.now();
 R.total=total();baseX=R.cur*W();down=true;moved=false;},{passive:true});
document.addEventListener('touchmove',function(e){if(!down)return;var t=e.touches[0];var dx=t.clientX-sx,dy=t.clientY-sy;
 if(!moved&&Math.abs(dx)<8&&Math.abs(dy)<8)return;moved=true;if(e.cancelable)e.preventDefault();
 var resist=((R.cur==0&&dx>0)||(R.cur==R.total-1&&dx<0))?0.3:1;setX(baseX-dx*resist);},{passive:false});
document.addEventListener('touchend',function(e){if(!down)return;down=false;var t=e.changedTouches[0];
 var dx=t.clientX-sx,dt=Date.now()-st;
 if(!moved){if(dt<500)tap(t.clientX,e.target);return;}
 var flick=Math.abs(dx)>40&&dt<300;
 if(dx<-W()*0.2||(flick&&dx<0)){if(R.cur<R.total-1)R.go(R.cur+1,true);else{animateTo(baseX);ReaderBridge.onEdge(1);}}
 else if(dx>W()*0.2||(flick&&dx>0)){if(R.cur>0)R.go(R.cur-1,true);else{animateTo(baseX);ReaderBridge.onEdge(-1);}}
 else animateTo(baseX);},{passive:true});
function tap(x,target){if(target&&target.closest&&target.closest('a'))return;
 var sel=window.getSelection&&window.getSelection();if(sel&&String(sel).length>0)return;
 var w=W();if(x<w*0.28)R.prev();else if(x>w*0.72)R.next();else ReaderBridge.onTap();}
window.addEventListener('resize',function(){var f=R.fraction();setTimeout(function(){R.goFraction(f);},120);});
window.addEventListener('load',function(){var f=R.fraction();R.goFraction(f);});
})();
"""

/**
 * Fixed-layout (pre-paginated) page: reads the page size from its viewport meta (or its SVG, first image
 * or content), scales the whole page to fit the screen and centres it. Swipe or tap the sides to turn
 * pages, tap the middle for the menus. Pinch zoom is left to the WebView.
 */
internal const val FIXED_JS = """
(function(){
if(window.__F){window.__F.fit();return;}
var F=window.__F={};
function num(re,s){var m=re.exec(s);return m?parseFloat(m[1]):0;}
function dims(){var w=0,h=0,m=document.querySelector('meta[name="viewport"]');
 if(m){var c=m.getAttribute('content')||'';w=num(/width\s*=\s*([0-9.]+)/i,c);h=num(/height\s*=\s*([0-9.]+)/i,c);}
 if(!w||!h){var sv=document.querySelector('svg');var vb=sv&&sv.viewBox&&sv.viewBox.baseVal;
  if(vb&&vb.width&&vb.height){w=vb.width;h=vb.height;}}
 if(!w||!h){var im=document.images[0];if(im&&im.naturalWidth){w=im.naturalWidth;h=im.naturalHeight;}}
 if(!w||!h){var b=document.body;w=Math.max(1,b.scrollWidth);h=Math.max(1,b.scrollHeight);}
 return [w,h];}
F.fit=function(){var b=document.body,de=document.documentElement;if(!b)return;
 var d=dims(),w=d[0],h=d[1],vw=window.innerWidth,vh=window.innerHeight,s=Math.min(vw/w,vh/h);
 de.style.margin='0';de.style.padding='0';de.style.overflow='hidden';de.style.width=vw+'px';de.style.height=vh+'px';
 b.style.margin='0';b.style.width=w+'px';b.style.height=h+'px';b.style.overflow='hidden';
 b.style.transformOrigin='0 0';
 b.style.transform='translate('+((vw-w*s)/2)+'px,'+((vh-h*s)/2)+'px) scale('+s+')';
 F.w=w;F.h=h;F.s=s;};
window.addEventListener('resize',function(){F.fit();});
window.addEventListener('load',function(){F.fit();});
function zoomed(){return !!(window.visualViewport&&visualViewport.scale>1.05);}
var sx=0,sy=0,st=0,down=false,multi=false;
document.addEventListener('touchstart',function(e){if(e.touches.length>1){multi=true;down=false;return;}
 multi=false;var t=e.touches[0];sx=t.clientX;sy=t.clientY;st=Date.now();down=true;},{passive:true});
document.addEventListener('touchend',function(e){if(!down)return;down=false;if(multi)return;
 var t=e.changedTouches[0],dx=t.clientX-sx,dy=t.clientY-sy,dt=Date.now()-st,w=window.innerWidth;
 var tg=e.target;if(tg&&tg.closest&&tg.closest('a'))return;
 if(zoomed()){if(Math.abs(dx)<10&&Math.abs(dy)<10&&dt<500)ReaderBridge.onTap();return;}
 if(Math.abs(dx)>50&&Math.abs(dx)>Math.abs(dy)*1.5&&dt<800){ReaderBridge.onEdge(dx<0?1:-1);return;}
 if(Math.abs(dx)<10&&Math.abs(dy)<10&&dt<500){
  if(t.clientX<w*0.28)ReaderBridge.onEdge(-1);else if(t.clientX>w*0.72)ReaderBridge.onEdge(1);else ReaderBridge.onTap();}},
 {passive:true});
})();
"""

internal const val SCROLL_JS = """
(function(){
if(window.__S)return;window.__S=true;var t=null;
window.addEventListener('scroll',function(){if(t)return;t=setTimeout(function(){t=null;
 var h=document.documentElement.scrollHeight-window.innerHeight;ReaderBridge.onScroll(String(h>0?window.scrollY/h:1));},200);});
document.addEventListener('click',function(e){if(e.target.closest&&e.target.closest('a'))return;ReaderBridge.onTap();});
})();
"""

private class ReaderBridge(private val c: EpubController) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onPage(cur: Int, total: Int) {
        main.post {
            c.onPageInfo(cur, total)
            c.onPosition(if (total > 1) cur.toFloat() / (total - 1) else 0f)
        }
    }

    @JavascriptInterface
    fun onScroll(f: String) {
        val v = f.toFloatOrNull() ?: return
        main.post { c.onPosition(v.coerceIn(0f, 1f)) }
    }

    @JavascriptInterface
    fun onTap() {
        main.post { c.onTap() }
    }

    @JavascriptInterface
    fun onEdge(dir: Int) {
        main.post { c.onEdge(dir) }
    }

    @JavascriptInterface
    fun onReady() {
        main.post {
            c.addLog("page ready, showing it")
            c.webView?.animate()?.alpha(1f)?.setDuration(120)?.start()
        }
    }
}

/**
 * The unpacked book is served from a private https origin instead of file:// URLs. That keeps the
 * book's fonts and styles loading (file:// pages can't load web fonts) and lets us choose how each
 * chapter is parsed.
 */
private const val BOOK_HOST = "bookshelf.local"
private const val BOOK_ORIGIN = "https://$BOOK_HOST/"

private val VOID_TAGS = "area|base|br|col|embed|hr|img|input|link|meta|param|source|track|wbr"
private val SELF_CLOSING = Regex("<(?!(?:$VOID_TAGS)\\b)([A-Za-z][\\w:.-]*)(\\s[^<>]*?)?\\s*/>")

private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "xhtml", "xht" -> "application/xhtml+xml"
    "html", "htm" -> "text/html"
    "css" -> "text/css"
    "js" -> "text/javascript"
    "svg" -> "image/svg+xml"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    "woff" -> "font/woff"
    "woff2" -> "font/woff2"
    "xml", "opf", "ncx" -> "application/xml"
    "mp3" -> "audio/mpeg"
    "mp4", "m4v" -> "video/mp4"
    else -> "application/octet-stream"
}

/** Null if the bytes parse as XML, else the parser's error. WebView shows only the part before the first XML error. */
private fun xmlError(bytes: ByteArray): String? = try {
    val p = android.util.Xml.newPullParser()
    p.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    p.setInput(bytes.inputStream(), null)
    while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) Unit
    null
} catch (e: Exception) {
    (e.message ?: e.javaClass.simpleName).take(300)
}

private class EpubClient(private val c: EpubController) : WebViewClient() {
    /** Chapter path -> true if it has to be read as HTML because it isn't valid XML. */
    private val asHtml = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val rootPath = c.root.canonicalPath + File.separator

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val path = c.pathOf(request.url) ?: return null
        val file = File(c.root, path)
        if (!file.canonicalPath.startsWith(rootPath) || !file.isFile) {
            c.addLog("request 404: $path")
            return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
        val mime = mimeFor(file.name)
        c.addLog("request ok: $path (${file.length()} bytes, $mime)")
        // Reflowed chapters get a fixed phone-width viewport, so the WebView never zooms the page out.
        val reflowChapter = path in c.spine && path !in c.fixedPages
        if (mime == "text/html" && reflowChapter) {
            val text = withReaderViewport(String(file.readBytes(), Charsets.UTF_8))
            return WebResourceResponse(mime, "utf-8", ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        }
        if (mime != "application/xhtml+xml") {
            return WebResourceResponse(mime, if (mime.startsWith("text/")) "utf-8" else null, FileInputStream(file))
        }
        // XHTML: strict XML parsing stops at the first error (an undefined entity like &nbsp;, a stray
        // ampersand), which leaves only the first heading on screen. Such chapters are read as HTML.
        val bytes = file.readBytes()
        val html = asHtml.getOrPut(path) {
            val err = xmlError(bytes)
            c.servedAs[path] = if (err == null) "XHTML (valid XML, application/xhtml+xml)"
            else "HTML fallback (text/html) because the XML parser said: $err"
            err != null
        }
        if (!html) {
            if (!reflowChapter) return WebResourceResponse(mime, null, ByteArrayInputStream(bytes))
            val xml = withReaderViewport(String(bytes, Charsets.UTF_8))
            return WebResourceResponse(mime, "utf-8", ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        }
        var text = String(bytes, Charsets.UTF_8).replace(SELF_CLOSING) { m ->
            "<${m.groupValues[1]}${m.groupValues[2]}></${m.groupValues[1]}>"
        }
        if (reflowChapter) text = withReaderViewport(text)
        return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        if (c.pathOf(uri) != null) return false // a link inside the book
        if (uri.scheme == "file" || uri.scheme == "about") return true
        runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        return true
    }

    override fun onPageFinished(view: WebView, url: String?) {
        c.addLog("page finished: ${c.pathOf(url?.let { Uri.parse(it) }) ?: url}")
        val idx = c.indexOfUrl(url)
        if (idx >= 0) c.onChapterLoaded(idx)
        if (idx >= 0 && c.isFixed(idx)) {
            // A fixed-layout page: its own styles and positions are the design, so add none of ours.
            view.evaluateJavascript(FIXED_JS, null)
            view.evaluateJavascript(
                "setTimeout(function(){try{__F.fit()}catch(e){console.error('reader: fit failed: '+e)}" +
                    "ReaderBridge.onPage(0,1);ReaderBridge.onReady();},60);",
                null
            )
            c.pendingFragment = null
            c.pendingFraction = 0f
            return
        }
        view.evaluateJavascript(styleJs(c.css), null)
        view.evaluateJavascript(if (c.paged) PAGED_JS else SCROLL_JS, null)
        val frag = c.pendingFragment ?: url?.let { Uri.parse(it).fragment }
        val f = c.pendingFraction
        val restore = if (c.paged) {
            // Pages that come out nearly empty mean the book's own styles fight the page layout; drop them.
            "__R.fixSparse();" +
                if (frag != null) "__R.goAnchor(${JSONObject.quote(frag)});" else "__R.goFraction($f);"
        } else {
            if (frag != null) "var e=document.getElementById(${JSONObject.quote(frag)});if(e)e.scrollIntoView();"
            else "window.scrollTo(0,(document.documentElement.scrollHeight-window.innerHeight)*$f);"
        }
        view.evaluateJavascript(
            "setTimeout(function(){try{$restore}catch(e){console.error('reader: restore failed: '+e)}ReaderBridge.onReady();},90);",
            null
        )
        c.pendingFragment = null
        c.pendingFraction = 0f
    }
}

private fun hex(c: Long) = String.format("#%06X", c and 0xFFFFFF)

internal fun buildCss(theme: ReaderTheme, font: ReaderFont, lineSpacing: Float, margin: Int, paged: Boolean): String = buildString {
    val bg = hex(theme.bg)
    val fg = hex(theme.fg)
    append("html,body{background:$bg !important;color:$fg !important;}")
    if (theme != ReaderTheme.LIGHT) {
        append("body *{color:inherit !important;background-color:transparent !important;}")
    }
    append("a,a *{color:${hex(theme.link)} !important;}")
    append("p,li,blockquote,dd,div{line-height:$lineSpacing !important;}")
    append("img,svg,video{max-width:100% !important;height:auto !important;}")
    append("pre,code{white-space:pre-wrap !important;word-break:break-word;}")
    append("table{max-width:100% !important;}")
    append("body{word-wrap:break-word;overflow-wrap:break-word;-webkit-tap-highlight-color:transparent;}")
    font.css?.let { append("body,p,li,div,span,blockquote{font-family:$it !important;}") }
    // Book styles that fix a block's height or clip its overflow can hide everything after the first
    // heading (the rest is cut off or pushed onto later pages). Let text blocks size to their content.
    append("html,body{display:block !important;}")
    append(
        "div,section,article,aside,header,footer,main,nav,p,ul,ol,li,dl,dt,dd,blockquote,figcaption," +
            "table,h1,h2,h3,h4,h5,h6,a,span{height:auto !important;min-height:0 !important;max-height:none !important;" +
            "overflow:visible !important;}"
    )
    if (paged) {
        // Print page breaks become column breaks here and can leave pages almost empty; ignore them.
        append(
            "*{break-before:auto !important;break-after:auto !important;" +
                "page-break-before:auto !important;page-break-after:auto !important;}"
        )
        append("html{height:100vh !important;overflow:hidden !important;margin:0 !important;padding:0 !important;}")
        append(
            "body{height:100vh !important;width:100vw !important;max-width:none !important;margin:0 !important;" +
                "padding:28px ${margin}px 44px ${margin}px !important;box-sizing:border-box !important;" +
                "-webkit-column-width:calc(100vw - ${2 * margin}px) !important;column-width:calc(100vw - ${2 * margin}px) !important;" +
                "-webkit-column-gap:${2 * margin}px !important;column-gap:${2 * margin}px !important;" +
                "column-fill:auto !important;overflow:hidden !important;}"
        )
        append("img,svg,video{max-height:calc(100vh - 96px) !important;object-fit:contain;break-inside:avoid;}")
        append("h1,h2,h3,h4{break-after:avoid !important;page-break-after:avoid !important;}")
    } else {
        append("body{margin:0 !important;padding:24px ${margin}px 140px ${margin}px !important;}")
    }
}

// ------------------------------------------------------------------ screen

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EpubReaderContent(vm: AppViewModel, book: Book, s: EpubState) {
    val context = LocalContext.current
    val spine = s.pkg.spine
    val start = remember { parseEpubPosition(book.position, spine.size) }
    var chapter by remember { mutableIntStateOf(start.first) }
    var fraction by remember { mutableFloatStateOf(start.second) }
    var pageInChapter by remember { mutableIntStateOf(0) }
    var pagesInChapter by remember { mutableIntStateOf(0) }
    var showBars by remember { mutableStateOf(true) }
    var showToc by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showDebug by remember { mutableStateOf(false) }

    val theme = vm.readerTheme
    val font = vm.readerFont
    val zoom = vm.textZoom
    val spacing = vm.lineSpacing
    val margin = vm.margin
    val mode = vm.epubPageMode
    val paged = mode == PageMode.PAGED
    val css = remember(theme, font, spacing, margin, paged) { buildCss(theme, font, spacing, margin, paged) }
    val bg = Color(theme.bg)
    val fg = Color(theme.fg)

    val controller = remember {
        EpubController(s.root, spine, s.pkg.fixedPages).also { it.css = css; it.paged = paged; it.textZoom = zoom }
    }
    val fixedNow = spine.getOrNull(chapter)?.let { it in s.pkg.fixedPages } == true

    fun overall(ch: Int = chapter, f: Float = fraction) = ((ch + f.coerceIn(0f, 1f)) / spine.size).coerceIn(0f, 1f)

    fun goChapter(index: Int, f: Float = 0f, fragment: String? = null) {
        if (index !in spine.indices) return
        chapter = index
        fraction = f
        controller.load(index, f, fragment)
    }

    SideEffect {
        controller.onChapterLoaded = { chapter = it }
        controller.onPosition = { fraction = it }
        controller.onPageInfo = { cur, total -> pageInChapter = cur; pagesInChapter = total }
        controller.onTap = { showBars = !showBars }
        controller.onEdge = { dir ->
            when {
                dir > 0 && chapter < spine.lastIndex -> goChapter(chapter + 1, 0f)
                dir < 0 && chapter > 0 -> goChapter(chapter - 1, 1f)
                dir > 0 -> {
                    vm.saveProgress(book.id, 1f, "$chapter:1.0")
                    Toast.makeText(context, "You've reached the end of the book", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Apply appearance changes live, keeping your place.
    LaunchedEffect(css) {
        if (controller.css != css) {
            val modeChanged = controller.paged != paged
            controller.css = css
            controller.paged = paged
            controller.webView?.setBackgroundColor(bg.toArgb())
            controller.webView?.isVerticalScrollBarEnabled = !paged
            if (modeChanged) controller.load(chapter, fraction) else controller.restyle(fraction)
        }
    }
    LaunchedEffect(zoom) {
        controller.textZoom = zoom
        val wv = controller.webView ?: return@LaunchedEffect
        if (controller.isFixed(controller.currentIndex)) return@LaunchedEffect
        if (wv.settings.textZoom != zoom) {
            wv.settings.textZoom = zoom
            delay(200)
            controller.restore(fraction)
        }
    }
    LaunchedEffect(chapter, fraction) {
        delay(500)
        vm.saveProgress(book.id, overall(), "$chapter:$fraction")
    }
    DisposableEffect(Unit) {
        onDispose { vm.saveProgress(book.id, overall(), "$chapter:$fraction") }
    }

    ImmersiveMode(hidden = !showBars)

    val chapterTitle = remember(chapter, s.toc) {
        val path = spine[chapter]
        s.toc.lastOrNull { it.path == path }?.title
            ?: s.toc.lastOrNull { e -> spine.indexOf(e.path).let { it in 0..chapter } }?.title
            ?: if (path in s.pkg.fixedPages) "Page ${chapter + 1}" else "Section ${chapter + 1}"
    }

    Box(Modifier.fillMaxSize().background(bg)) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    // Without MATCH_PARENT the WebView gets WRAP_CONTENT from Compose. It then lays the page
                    // out with a height of zero, so 100vh is 0 and the reader's pages collapse to nothing.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(bg.toArgb())
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false // the book is served from its own https origin
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.useWideViewPort = false
                    settings.loadWithOverviewMode = false
                    settings.textZoom = zoom
                    disableForcedDarkening(this)
                    isHorizontalScrollBarEnabled = false
                    isVerticalScrollBarEnabled = !paged
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addJavascriptInterface(ReaderBridge(controller), "ReaderBridge")
                    webViewClient = EpubClient(controller)
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                            val src = m.sourceId()?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
                            controller.addLog(
                                "console ${m.messageLevel()}: ${m.message()}" + (src?.let { " ($it:${m.lineNumber()})" } ?: "")
                            )
                            return true
                        }
                    }
                    controller.webView = this
                    controller.load(chapter, fraction)
                }
            },
            onRelease = { wv ->
                controller.webView = null
                wv.stopLoading()
                wv.removeJavascriptInterface("ReaderBridge")
                wv.destroy()
            },
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
        )

        // Quiet page counter, like a printed book's folio.
        if (!showBars && (fixedNow || (paged && pagesInChapter > 0))) {
            Text(
                if (fixedNow) "${chapter + 1} / ${spine.size}"
                else "${pageInChapter + 1} / $pagesInChapter  ·  ${(overall() * 100).roundToInt()}%",
                color = fg.copy(alpha = 0.55f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
                    .padding(bottom = 10.dp)
            )
        }

        val barColor = if (theme.isDark) Color(0xFF1E1E1E) else MaterialTheme.colorScheme.surface
        val barContent = if (theme.isDark) Color(0xFFE6E6E6) else MaterialTheme.colorScheme.onSurface
        ReaderChrome(
            visible = showBars,
            top = {
                ReaderTopBar(
                    title = book.title, subtitle = chapterTitle,
                    onBack = { vm.back() }, container = barColor, content = barContent
                ) {
                    IconButton(onClick = { showToc = true }) { Icon(Icons.Filled.Toc, "Contents") }
                    IconButton(onClick = {
                        vm.addBookmark(book.id, "$chapter:$fraction", "$chapterTitle · ${(overall() * 100).roundToInt()}%", overall())
                    }) { Icon(Icons.Filled.BookmarkAdd, "Bookmark") }
                    IconButton(onClick = { showBookmarks = true }) { Icon(Icons.Filled.Bookmarks, "Bookmarks") }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.FormatSize, "Display settings") }
                    Box {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Show debug info") },
                                leadingIcon = { Icon(Icons.Filled.BugReport, null) },
                                onClick = { showMenu = false; showDebug = true }
                            )
                        }
                    }
                }
            },
            bottom = {
                Surface(color = barColor, contentColor = barContent, tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        var dragging by remember { mutableStateOf<Float?>(null) }
                        val pos = dragging ?: (chapter + fraction.coerceIn(0f, 0.999f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(enabled = chapter > 0, onClick = { goChapter(chapter - 1) }) {
                                Icon(Icons.Filled.ChevronLeft, "Previous chapter")
                            }
                            Slider(
                                value = pos,
                                onValueChange = { dragging = it },
                                onValueChangeFinished = {
                                    dragging?.let { v ->
                                        val ch = floor(v).toInt().coerceIn(0, spine.lastIndex)
                                        goChapter(ch, (v - ch).coerceIn(0f, 1f))
                                    }
                                    dragging = null
                                },
                                valueRange = 0f..spine.size.toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(enabled = chapter < spine.lastIndex, onClick = { goChapter(chapter + 1) }) {
                                Icon(Icons.Filled.ChevronRight, "Next chapter")
                            }
                        }
                        Row(Modifier.padding(horizontal = 12.dp)) {
                            Text(
                                if (dragging != null) "Section ${floor(pos).toInt().coerceIn(0, spine.lastIndex) + 1} of ${spine.size}"
                                else chapterTitle,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (fixedNow) "Page ${chapter + 1} of ${spine.size}"
                                else if (paged && pagesInChapter > 0) "${pagesInChapter - pageInChapter - 1} pages left in chapter · ${(overall() * 100).roundToInt()}%"
                                else "${(overall() * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        )
    }

    if (showToc) {
        TocSheet(
            toc = s.toc, spine = spine, currentChapter = chapter,
            onPick = { index, fragment -> showToc = false; showBars = false; goChapter(index, 0f, fragment) },
            onDismiss = { showToc = false }
        )
    }
    if (showSettings) {
        DisplaySettingsSheet(vm, onDismiss = { showSettings = false })
    }
    if (showDebug) {
        DebugInfoDialog(book, s, controller, chapter, bg.toArgb(), onDismiss = { showDebug = false })
    }
    if (showBookmarks) {
        BookmarksSheet(
            vm = vm, bookId = book.id, currentLabel = "this page",
            onAddCurrent = { done ->
                vm.addBookmark(book.id, "$chapter:$fraction", "$chapterTitle · ${(overall() * 100).roundToInt()}%", overall(), done)
            },
            onJump = { m ->
                val (ch, f) = parseEpubPosition(m.position, spine.size)
                showBars = false
                goChapter(ch, f)
            },
            onDismiss = { showBookmarks = false }
        )
    }
}

private fun parseEpubPosition(position: String, spineSize: Int): Pair<Int, Float> {
    val ch = position.substringBefore(':').toIntOrNull()?.coerceIn(0, spineSize - 1) ?: 0
    val f = position.substringAfter(':', "0").toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
    return ch to f
}

// ------------------------------------------------------------------ sheets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(
    toc: List<EpubParser.TocEntry>,
    spine: List<String>,
    currentChapter: Int,
    onPick: (Int, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Use the book's own contents; fall back to listing its sections.
    val entries = remember(toc, spine) {
        toc.mapNotNull { e -> spine.indexOf(e.path).takeIf { it >= 0 }?.let { Triple(e, it, e.depth) } }
            .ifEmpty { spine.indices.map { Triple(EpubParser.TocEntry("Section ${it + 1}", spine[it], null, 0), it, 0) } }
    }
    val currentRow = remember(entries, currentChapter) { entries.indexOfLast { it.second <= currentChapter }.coerceAtLeast(0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentRow - 3).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Contents", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.heightIn(max = 560.dp)) {
            itemsIndexed(entries) { row, (entry, index, depth) ->
                val current = row == currentRow
                ListItem(
                    headlineContent = {
                        Text(
                            entry.title,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = if (current) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    else ListItemDefaults.colors(),
                    modifier = Modifier
                        .clickable { onPick(index, entry.fragment) }
                        .padding(start = (depth.coerceAtMost(4) * 16).dp)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisplaySettingsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Display", style = MaterialTheme.typography.titleLarge)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", Modifier.weight(1f))
                OutlinedIconButton(onClick = { vm.updateTextZoom(vm.textZoom - 10) }) { Icon(Icons.Filled.Remove, "Smaller") }
                Text("${vm.textZoom}%", Modifier.width(64.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                OutlinedIconButton(onClick = { vm.updateTextZoom(vm.textZoom + 10) }) { Icon(Icons.Filled.Add, "Larger") }
            }

            Text("Theme")
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ReaderTheme.entries.forEach { t ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(t.bg))
                                .border(
                                    if (vm.readerTheme == t) 3.dp else 1.dp,
                                    if (vm.readerTheme == t) MaterialTheme.colorScheme.primary else Color.Gray,
                                    CircleShape
                                )
                                .clickable { vm.updateReaderTheme(t) },
                            contentAlignment = Alignment.Center
                        ) { Text("Aa", color = Color(t.fg), fontWeight = FontWeight.Bold) }
                        Text(t.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Text("Font")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderFont.entries.forEach { f ->
                    FilterChip(selected = vm.readerFont == f, onClick = { vm.updateReaderFont(f) }, label = { Text(f.label) })
                }
            }

            Text("Line spacing: ${"%.1f".format(vm.lineSpacing)}")
            Slider(value = vm.lineSpacing, onValueChange = { vm.updateLineSpacing((it * 10).roundToInt() / 10f) }, valueRange = 1.0f..2.4f)

            Text("Margins: ${vm.margin}px")
            Slider(value = vm.margin.toFloat(), onValueChange = { vm.updateMargin(it.roundToInt()) }, valueRange = 8f..60f)

            Text("Layout")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PageMode.entries.forEach { m ->
                    FilterChip(selected = vm.epubPageMode == m, onClick = { vm.updateEpubPageMode(m) }, label = { Text(m.label) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ debug info

/** Asks the open page what it actually rendered. Runs in the page; returns a JSON string. */
private const val SNAPSHOT_JS = """
(function(){try{var d=document,b=d.body,de=d.documentElement,out={};
out.url=location.href;out.contentType=d.contentType;out.readyState=d.readyState;out.compatMode=d.compatMode;
out.viewport=innerWidth+'x'+innerHeight;out.layoutViewport=de.clientWidth+'x'+de.clientHeight;out.zoom=window.visualViewport?visualViewport.scale:null;
var vm=d.querySelector('meta[name="viewport"]');out.viewportMeta=vm?vm.content:null;if(b){out.bodyScroll=b.scrollLeft+','+b.scrollTop+' of '+b.scrollWidth+'x'+b.scrollHeight;}out.scrollWidth=de.scrollWidth;out.scrollHeight=de.scrollHeight;
out.scrollLeft=(d.scrollingElement||de).scrollLeft;out.scrollTop=(d.scrollingElement||de).scrollTop;
if(window.__R){out.page=window.__R.cur;out.pages=window.__R.total;out.sparseFixed=!!window.__R.sparseFixed;}
var all=d.getElementsByTagName('*');out.elements=all.length;
var pe=d.getElementsByTagName('parsererror');out.parserError=pe.length?(pe[0].textContent||'').slice(0,300):null;
out.bodyTextLength=b?(b.innerText||'').length:-1;out.bodyTextContentLength=b?(b.textContent||'').length:-1;
if(b){var cs=getComputedStyle(b);out.body={font:cs.fontFamily,fontSize:cs.fontSize,color:cs.color,background:cs.backgroundColor,
display:cs.display,columnWidth:cs.columnWidth,columnCount:cs.columnCount,height:cs.height,overflow:cs.overflow,
visibility:cs.visibility,opacity:cs.opacity,writingMode:cs.writingMode};}
var hidden=0,clear=0,offPage=0,texty=0,samples=[];
for(var i=0;i<all.length&&i<6000;i++){var e=all[i];if(e.closest&&e.closest('head'))continue;var c=getComputedStyle(e);
 var own=0;for(var k=0;k<e.childNodes.length;k++){var n=e.childNodes[k];if(n.nodeType===3&&n.nodeValue.trim())own+=n.nodeValue.trim().length;}
 if(!own)continue;texty++;
 var why=null;if(c.display==='none')why='display:none';else if(c.visibility==='hidden')why='visibility:hidden';
 else if(parseFloat(c.opacity)===0)why='opacity:0';else if(c.color===c.backgroundColor&&c.color!=='rgba(0, 0, 0, 0)')why='color=background';
 else{var r=e.getBoundingClientRect();if(r.width===0||r.height===0)why='zero size';
  else if(r.bottom<-5000||r.top>de.scrollHeight+5000||r.right<-200000)why='far off page ('+Math.round(r.left)+','+Math.round(r.top)+')';}
 if(why){if(why.indexOf('display')===0||why.indexOf('visib')===0)hidden++;else if(why.indexOf('far')===0)offPage++;else clear++;
  if(samples.length<12)samples.push(e.tagName.toLowerCase()+(e.className?'.'+String(e.className).split(' ')[0]:'')+' '+why+': '+(e.textContent||'').trim().slice(0,40));}}
out.textElements=texty;out.textHidden=hidden;out.textInvisible=clear;out.textOffPage=offPage;out.hiddenSamples=samples;
var ss=[];for(var j=0;j<d.styleSheets.length;j++){var s=d.styleSheets[j],nr=-1;try{nr=s.cssRules.length}catch(x){}
 var o=s.ownerNode;ss.push((s.href?s.href.replace(location.origin,''):('inline'+(o&&o.id?'#'+o.id:'')))+' rules='+nr+(s.disabled?' DISABLED':''));}
out.styleSheets=ss;
var imgs=d.images,broken=0;for(var m=0;m<imgs.length;m++){if(imgs[m].complete&&imgs[m].naturalWidth===0)broken++;}
out.images=imgs.length;out.brokenImages=broken;
var links=d.links;out.links=links.length;
out.firstVisibleText=b?(b.innerText||'').replace(/\s+/g,' ').slice(0,300):'';
out.bodyHtmlStart=b?b.innerHTML.slice(0,500):'';
return JSON.stringify(out);}catch(err){return JSON.stringify({snapshotError:String(err)});}})()
"""

/**
 * The reader draws its own themes, so the system must not recolour the page. Phones in dark mode can
 * otherwise darken backgrounds or lighten text in the WebView, which can leave text the same colour as the page.
 */
@Suppress("DEPRECATION")
private fun disableForcedDarkening(wv: WebView) {
    if (android.os.Build.VERSION.SDK_INT >= 29) wv.isForceDarkAllowed = false
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        runCatching { wv.settings.isAlgorithmicDarkeningAllowed = false }
    } else if (android.os.Build.VERSION.SDK_INT >= 29) {
        runCatching { wv.settings.forceDark = WebSettings.FORCE_DARK_OFF }
    }
}

/** What the WebView view itself is doing, and how much of what it actually draws differs from the page colour. */
@Suppress("DEPRECATION")
private fun webViewState(wv: WebView?, bg: Int): String = buildString {
    if (wv == null) { append("(no WebView)\n"); return@buildString }
    fun line(k: String, v: Any?) = append(k).append(": ").append(v).append('\n')
    line("View", "${wv.width}x${wv.height} px, alpha ${wv.alpha}, visibility ${wv.visibility}, shown ${wv.isShown}, attached ${wv.isAttachedToWindow}")
    line("Night mode", (wv.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
    if (android.os.Build.VERSION.SDK_INT >= 29) line("Force dark allowed (view)", wv.isForceDarkAllowed)
    if (android.os.Build.VERSION.SDK_INT >= 33) line("Algorithmic darkening", runCatching { wv.settings.isAlgorithmicDarkeningAllowed }.getOrNull())
    else if (android.os.Build.VERSION.SDK_INT >= 29) line("WebView force dark", runCatching { wv.settings.forceDark }.getOrNull())
    line("Text zoom", wv.settings.textZoom)
    line("Hardware accelerated", wv.isHardwareAccelerated)
    line("Layout size", wv.layoutParams?.let { lp ->
        fun d(v: Int) = when (v) { ViewGroup.LayoutParams.MATCH_PARENT -> "match parent"; ViewGroup.LayoutParams.WRAP_CONTENT -> "wrap content"; else -> "${v}px" }
        "${d(lp.width)} x ${d(lp.height)}"
    } ?: "none")
    val drawn = runCatching {
        val w = (wv.width / 3).coerceAtLeast(1)
        val h = (wv.height / 3).coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.scale(w.toFloat() / wv.width, h.toFloat() / wv.height)
        canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
        wv.draw(canvas)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        fun near(a: Int, b: Int) = Math.abs(((a shr 16) and 255) - ((b shr 16) and 255)) < 24 &&
            Math.abs(((a shr 8) and 255) - ((b shr 8) and 255)) < 24 && Math.abs((a and 255) - (b and 255)) < 24
        val bgCount = px.count { near(it, bg) }
        val first = px.firstOrNull() ?: 0
        "${100 - bgCount * 100 / px.size}% of pixels differ from the page colour (top-left pixel #${Integer.toHexString(first)})"
    }.getOrElse { "couldn't capture: $it" }
    line("Drawn page", drawn)
}

private suspend fun pageSnapshot(wv: WebView?): String {
    if (wv == null) return "(no page open)"
    val raw = kotlinx.coroutines.withTimeoutOrNull(4000) {
        suspendCancellableCoroutine<String?> { cont -> wv.evaluateJavascript(SNAPSHOT_JS) { cont.resume(it) } }
    } ?: return "(the page didn't answer within 4 seconds)"
    return runCatching {
        val str = org.json.JSONTokener(raw).nextValue() as? String ?: return@runCatching raw ?: "null"
        JSONObject(str).toString(2)
    }.getOrElse { raw ?: "null" }
}

private fun buildDebugInfo(
    context: android.content.Context,
    book: Book,
    s: EpubState,
    c: EpubController,
    chapter: Int,
    snapshot: String,
    viewState: String,
): String = buildString {
    fun line(k: String, v: Any?) = append(k).append(": ").append(v).append('\n')
    append("=== BookShelf EPUB debug info ===\n")
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    line("App", version)
    line("Android", "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
    val wvPkg = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
    line("WebView", wvPkg?.let { "${it.packageName} ${it.versionName}" })
    line("Book", book.title)
    val file = File(book.filePath)
    line("Book file size", "${file.length()} bytes")
    line("OPF", s.pkg.opfPath)
    line("Chapters in spine", s.pkg.spine.size + s.missingChapters.size)
    line("Chapters missing after unpacking", s.missingChapters.size)
    s.missingChapters.take(20).forEach { append("  - ").append(it).append('\n') }
    line("Table of contents entries", s.toc.size)
    line("Layout", "${s.pkg.layout} (${s.pkg.fixedPages.size} of ${s.pkg.spine.size} pages fixed)")

    append("\n--- Unpacking ---\n")
    val skippedFile = File(s.root, EpubParser.SKIPPED_FILE)
    if (!skippedFile.isFile) {
        append("No record (book was unpacked by an older build).\n")
    } else {
        val rows = skippedFile.readLines().map { it.substringBefore('\t') to it.substringAfter('\t') }
        val skipped = rows.filter { it.first == "skipped" }.map { it.second }
        val partial = rows.filter { it.first == "partial" }.map { it.second }
        line("Zip entries", rows.firstOrNull { it.first == "entries" }?.second)
        line("Needed streaming fallback", rows.firstOrNull { it.first == "streamed" }?.second)
        line("Skipped entries", skipped.size)
        skipped.take(30).forEach { append("  - ").append(it).append('\n') }
        if (skipped.size > 30) append("  … and ${skipped.size - 30} more\n")
        line("Chapters kept partly read", partial.size)
        partial.take(30).forEach { append("  - ").append(it).append('\n') }
    }

    append("\n--- Current chapter ---\n")
    val path = s.pkg.spine.getOrNull(chapter) ?: ""
    val chFile = File(s.root, path)
    line("Index", "${chapter + 1} of ${s.pkg.spine.size}")
    line("Path", path)
    line("Shown as", if (path in s.pkg.fixedPages) "fixed-layout page (scaled to fit)" else "reflowed text")
    line("Manifest media type", s.pkg.manifest.firstOrNull { it.path == path }?.mediaType)
    line("File exists", chFile.isFile)
    line("File size", "${chFile.length()} bytes")
    line("Served as", c.servedAs[path] ?: "not an .xhtml file, or not requested yet")
    if (chFile.isFile) {
        val head = runCatching {
            chFile.inputStream().use { input ->
                val buf = ByteArray(4096)
                val n = input.read(buf).coerceAtLeast(0)
                String(buf, 0, n, Charsets.UTF_8)
            }
        }.getOrDefault("")
        append("First 300 chars of source:\n").append(head.take(300)).append("\n")
        val tail = runCatching {
            java.io.RandomAccessFile(chFile, "r").use { raf ->
                val n = minOf(200L, raf.length()).toInt()
                raf.seek(raf.length() - n)
                val b = ByteArray(n)
                raf.readFully(b)
                String(b, Charsets.UTF_8)
            }
        }.getOrDefault("")
        append("Last 200 chars of source:\n").append(tail).append("\n")
    }

    append("\n--- What the page rendered ---\n").append(snapshot).append('\n')
    append("\n--- The WebView on screen ---\n").append(viewState)

    append("\n--- Console, errors and requests (newest last) ---\n")
    val lines = c.logLines()
    if (lines.isEmpty()) append("(none)\n") else lines.forEach { append(it).append('\n') }
}

@Composable
private fun DebugInfoDialog(book: Book, s: EpubState, c: EpubController, chapter: Int, bgColor: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var info by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val snapshot = runCatching { pageSnapshot(c.webView) }.getOrElse { "snapshot failed: $it" }
        val viewState = runCatching { webViewState(c.webView, bgColor) }.getOrElse { "view state failed: $it\n" }
        info = withContext(Dispatchers.IO) {
            runCatching { buildDebugInfo(context, book, s, c, chapter, snapshot, viewState) }
                .getOrElse { "Couldn't build debug info: $it\n\n$snapshot" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Debug info") },
        text = {
            Box(Modifier.heightIn(max = 460.dp)) {
                SelectionContainer {
                    Text(
                        info ?: "Collecting…",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = info != null,
                onClick = {
                    clipboard.setText(AnnotatedString(info ?: ""))
                    Toast.makeText(context, "Debug info copied", Toast.LENGTH_SHORT).show()
                }
            ) { Text("Copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
