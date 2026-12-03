package com.basicbrowser.app

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ContentValues
import android.print.PrintAttributes
import android.print.PrintManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import android.text.InputType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var tabsBar: LinearLayout
    private lateinit var address: EditText
    private lateinit var webHost: FrameLayout
    private val pages = mutableListOf<Page>()
    private var active = 0
    private var uploadCallback: ValueCallback<Array<Uri>>? = null
    private val prefs by lazy { getSharedPreferences("browser_state", Context.MODE_PRIVATE) }
    private val orange = Color.rgb(217, 119, 6)
    private val buttonText = Color.WHITE
    private var desktop = false
    private var fullScreen = false
    private var textZoom = 100
    private var customAgent = ""
    private val clockHandler = Handler(Looper.getMainLooper())
    private val animatedButtons = mutableListOf<Button>()
    private var lastHourlyShowKey = ""
    private var lightShowUntil = 0L
    private val lightShowColors = intArrayOf(
        Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.MAGENTA,
        Color.CYAN, Color.rgb(255, 128, 0), Color.rgb(128, 0, 255),
        Color.rgb(255, 64, 128), Color.rgb(128, 255, 0)
    )
    private val hourlyLightRunnable = object : Runnable {
        override fun run() {
            val now = Calendar.getInstance()
            val key = "%04d-%03d-%02d".format(
                now.get(Calendar.YEAR),
                now.get(Calendar.DAY_OF_YEAR),
                now.get(Calendar.HOUR_OF_DAY)
            )
            if (now.get(Calendar.MINUTE) == 0 && now.get(Calendar.SECOND) == 0 &&
                lastHourlyShowKey != key
            ) {
                lastHourlyShowKey = key
                lightShowUntil = android.os.SystemClock.uptimeMillis() + 3000L
            }

            if (android.os.SystemClock.uptimeMillis() < lightShowUntil) {
                animatedButtons.forEach { button ->
                    val color = lightShowColors.random()
                    button.setBackgroundColor(color)
                    button.setTextColor(if (color == Color.YELLOW || color == Color.CYAN ||
                        color == Color.GREEN) Color.BLACK else Color.WHITE)
                }
                if (android.os.SystemClock.uptimeMillis() + 140L >= lightShowUntil) {
                    // The next tick restores the normal button appearance.
                }
            } else if (lightShowUntil != 0L) {
                animatedButtons.forEach {
                    it.setBackgroundColor(orange)
                    it.setTextColor(buttonText)
                }
                lightShowUntil = 0L
            }
            clockHandler.postDelayed(this, 120L)
        }
    }

    data class Page(val web: WebView, var title: String = "New tab", var url: String = "https://www.google.com")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(createWebView(), true)
        buildLayout()
        restoreSession(intent)
    }

    private fun createWebView(): WebView = WebView(this)

    private fun buildLayout() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(248, 249, 250))
        }
        tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(6, 5, 6, 5)
        }
        root.addView(tabsBar, LinearLayout.LayoutParams(-1, dp(42)))
        val tabMenu = makeButton("Tabs ▾") { showTabMenu(it) }
        tabsBar.addView(tabMenu, LinearLayout.LayoutParams(dp(76), -1))
        address = EditText(this).apply {
            singleLine = true
            textSize = 14f
            hint = "Search or enter address"
            setPadding(dp(10), 0, dp(10), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setBackgroundColor(Color.WHITE)
            setOnEditorActionListener { _, _, _ -> navigate(address.text.toString()); true }
        }
        root.addView(address, LinearLayout.LayoutParams(-1, dp(44)).apply {
            setMargins(dp(8), dp(2), dp(8), dp(4))
        })
        addButtonRow(listOf("Send", "File", "Paste", "Select All", "Copy", "Setup")) { name, v ->
            when (name) {
                "Send" -> shareCurrent()
                "File" -> chooseUpload()
                "Paste" -> address.requestFocus()
                "Select All" -> activeWeb()?.evaluateJavascript("document.execCommand('selectAll')", null)
                "Copy" -> activeWeb()?.evaluateJavascript("navigator.clipboard.readText().then(t=>navigator.clipboard.writeText(t))", null)
                "Setup" -> showSetup(v)
            }
        }
        addButtonRow(listOf("Up", "Down", "Back", "Forward")) { name, _ ->
            when (name) {
                "Up" -> activeWeb()?.pageUp(false)
                "Down" -> activeWeb()?.pageDown(false)
                "Back" -> if (activeWeb()?.canGoBack() == true) activeWeb()?.goBack()
                "Forward" -> if (activeWeb()?.canGoForward() == true) activeWeb()?.goForward()
            }
        }
        addButtonRow(listOf("Edit Page", "Normal Page", "Reset")) { name, _ ->
            when (name) {
                "Edit Page" -> activeWeb()?.evaluateJavascript(
                    "document.body.contentEditable='true';document.designMode='on';", null)
                "Normal Page" -> activeWeb()?.evaluateJavascript(
                    "document.body.contentEditable='false';document.designMode='off';", null)
                "Reset" -> activeWeb()?.zoomBy(1.0f)
            }
        }
        addButtonRow(listOf("Save Page", "Bookmark", "Downloads", "Tabs")) { name, v ->
            when (name) {
                "Save Page" -> showSavePageMenu(v)
                "Bookmark" -> addBookmark()
                "Downloads" -> showDownloads()
                "Tabs" -> showTabMenu(v)
            }
        }
        webHost = FrameLayout(this)
        root.addView(webHost, LinearLayout.LayoutParams(-1, 0, 1f))
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(4, 4, 4, 4)
        }
        listOf("Home", "Bookmarks", "Downloads", "Tabs").forEach { label ->
            bottom.addView(makeButton(label) {
                when (label) {
                    "Home" -> navigate("https://www.google.com")
                    "Bookmarks" -> showBookmarks()
                    "Downloads" -> showDownloads()
                    "Tabs" -> showTabMenu(it)
                }
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        root.addView(bottom, LinearLayout.LayoutParams(-1, dp(48)))
        setContentView(root)
        clockHandler.removeCallbacks(hourlyLightRunnable)
        clockHandler.post(hourlyLightRunnable)
    }

    private fun addButtonRow(labels: List<String>, action: (String, View) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(2), dp(5), dp(2))
        }
        labels.forEach { label ->
            row.addView(makeButton(label) { action(label, it) },
                LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        root.addView(row, LinearLayout.LayoutParams(-1, dp(42)))
    }

    private fun makeButton(label: String, click: (View) -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            setTextColor(buttonText)
            setBackgroundColor(orange)
            setPadding(dp(2), 0, dp(2), 0)
            animatedButtons.add(this)
            setOnClickListener { click(this) }
        }

    private fun newPage(url: String = "https://www.google.com") {
        val web = WebView(this)
        configureWebView(web)
        val page = Page(web, url = url)
        pages.add(page)
        activate(pages.lastIndex)
        web.loadUrl(url)
        refreshTabs()
    }

    private fun configureWebView(web: WebView) {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            textZoom = this@MainActivity.textZoom
            userAgentString = currentAgent()
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "mailto" || uri.scheme == "tel" || uri.scheme == "intent") {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
                return false
            }
            override fun onPageFinished(view: WebView, url: String) {
                val p = pages.firstOrNull { it.web === view } ?: return
                p.url = url
                p.title = view.title ?: url
                if (pages.indexOf(p) == active) address.setText(url)
                saveSession()
                refreshTabs()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView, filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                uploadCallback?.onReceiveValue(null)
                uploadCallback = filePathCallback
                val intent = fileChooserParams.createIntent().apply {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try { startActivityForResult(intent, 101); true }
                catch (_: Exception) { uploadCallback = null; false }
            }
        }
        web.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(url, userAgent, contentDisposition, mimeType)
        })
    }

    private fun currentAgent(): String {
        if (customAgent.isNotBlank()) return customAgent
        val web = WebView(this)
        val mobile = web.settings.userAgentString
        web.destroy()
        if (!desktop) return mobile
        return mobile.replace(Regex("\\s*\\(Linux; Android[^)]*\\)"), " (X11; Linux x86_64)")
            .replace("Mobile ", "")
    }

    private fun activate(index: Int) {
        if (pages.isEmpty()) return
        active = index.coerceIn(0, pages.lastIndex)
        webHost.removeAllViews()
        val web = pages[active].web
        (web.parent as? ViewGroup)?.removeView(web)
        webHost.addView(web, FrameLayout.LayoutParams(-1, -1))
        address.setText(pages[active].url)
        refreshTabs()
    }

    private fun activeWeb(): WebView? = pages.getOrNull(active)?.web

    private fun refreshTabs() {
        if (!::tabsBar.isInitialized) return
        val menu = tabsBar.getChildAt(0)
        tabsBar.removeAllViews()
        tabsBar.addView(menu)
        pages.forEachIndexed { index, page ->
            val b = Button(this).apply {
                text = "${index + 1}: ${page.title.take(10)}"
                textSize = 9f
                isAllCaps = false
                setPadding(2, 0, 2, 0)
                setOnClickListener { activate(index) }
                setBackgroundColor(if (index == active) Color.rgb(255, 224, 178) else Color.LTGRAY)
            }
            tabsBar.addView(b, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun showTabMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("New tab").setOnMenuItemClickListener { newPage(); true }
            menu.add("Close this tab").setOnMenuItemClickListener { closeTab(active); true }
            menu.add("Close all tabs").setOnMenuItemClickListener {
                pages.toList().forEach { it.web.destroy() }; pages.clear()
                newPage(); true
            }
            show()
        }
    }

    private fun closeTab(index: Int) {
        if (pages.size <= 1) { pages[index].web.loadUrl("about:blank"); return }
        pages.removeAt(index).web.destroy()
        activate((index - 1).coerceAtLeast(0))
        saveSession()
    }

    private fun showSetup(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("User Agent").setOnMenuItemClickListener { showUserAgentDialog(); true }
            menu.add("Full Screen").setOnMenuItemClickListener { toggleFullScreen(); true }
            menu.add("Font Size").setOnMenuItemClickListener { showTextSizeDialog(); true }
            menu.add("Mobile").setOnMenuItemClickListener { setDesktop(false); true }
            menu.add("Desktop / Windows").setOnMenuItemClickListener { setDesktop(true); true }
            menu.add("Downloads").setOnMenuItemClickListener { showDownloads(); true }
            menu.add("Bookmarks").setOnMenuItemClickListener { showBookmarks(); true }
            show()
        }
    }

    private fun showUserAgentDialog() {
        val choices = arrayOf("Default / Android", "MacBook Safari", "iMac Safari", "Mac Pro Safari",
            "Windows 11 Chrome", "Windows 10 Chrome", "iPhone Safari", "iPad Safari", "Custom")
        AlertDialog.Builder(this).setTitle("User Agent").setItems(choices) { _, which ->
            if (which == 8) {
                val input = EditText(this).apply { hint = "Paste custom User Agent" }
                AlertDialog.Builder(this).setTitle("Custom User Agent").setView(input)
                    .setPositiveButton("Save") { _, _ ->
                        customAgent = input.text.toString()
                        applyAgent()
                    }.setNegativeButton("Cancel", null).show()
            } else {
                customAgent = when (which) {
                    0 -> ""
                    1 -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
                    2 -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 13_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
                    3 -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 12_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.0 Safari/605.1.15"
                    4 -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
                    5 -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36"
                    6 -> "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1"
                    else -> "Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1"
                }
                applyAgent()
            }
        }.show()
    }

    private fun applyAgent() {
        pages.forEach { it.web.settings.userAgentString = currentAgent(); it.web.reload() }
    }

    private fun setDesktop(value: Boolean) {
        desktop = value
        pages.forEach {
            it.web.settings.userAgentString = currentAgent()
            it.web.settings.useWideViewPort = true
            it.web.settings.loadWithOverviewMode = value
            it.web.reload()
        }
    }

    private fun showTextSizeDialog() {
        val seek = SeekBar(this).apply { max = 150; progress = textZoom - 50 }
        val label = TextView(this).apply { text = "Text size: ${textZoom}%"; gravity = Gravity.CENTER }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                textZoom = p + 50; label.text = "Text size: ${textZoom}%"
                pages.forEach { it.web.settings.textZoom = textZoom }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12); addView(label); addView(seek) }
        AlertDialog.Builder(this).setTitle("Font Size").setView(box).setPositiveButton("Done", null).show()
    }

    private fun toggleFullScreen() {
        fullScreen = !fullScreen
        if (fullScreen) window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }

    private fun navigate(value: String) {
        val text = value.trim()
        val url = if (text.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*"))) text
            else if (text.contains(".") && !text.contains(" ")) "https://$text"
            else "https://www.google.com/search?q=" + Uri.encode(text)
        pages.getOrNull(active)?.let { it.url = url; it.web.loadUrl(url) } ?: newPage(url)
        address.clearFocus()
    }

    private fun showSavePageMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Web page (.html)").setOnMenuItemClickListener { savePageAsTextOrHtml(false); true }
            menu.add("Plain text (.txt)").setOnMenuItemClickListener { savePageAsTextOrHtml(true); true }
            menu.add("Web archive (.mhtml)").setOnMenuItemClickListener { savePageAsMhtml(); true }
            menu.add("PDF (.pdf)").setOnMenuItemClickListener { savePageAsPdf(); true }
            show()
        }
    }

    private fun savePageAsTextOrHtml(plainText: Boolean) {
        val web = activeWeb() ?: return
        val title = pages.getOrNull(active)?.title ?: "webpage"
        val safeName = title.replace(Regex("[\\\\\\\\/:*?\\\"<>|]"), "_").take(70).ifBlank { "webpage" }
        val mime = if (plainText) "text/plain" else "text/html"
        val extension = if (plainText) ".txt" else ".html"
        val create = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, safeName + extension)
        }
        pendingSavePlainText = plainText
        startActivityForResult(create, 103)
    }

    private var pendingSavePlainText = true

    private var pendingMhtmlFile: File? = null

    private fun savePageAsMhtml() {
        val web = activeWeb() ?: return
        val title = pages.getOrNull(active)?.title ?: "webpage"
        val safeName = title.replace(Regex("[\\\\\\\\/:*?\\\"<>|]"), "_").take(70).ifBlank { "webpage" }
        val archive = File(cacheDir, "$safeName.mhtml")
        web.saveWebArchive(archive.absolutePath, false) { path ->
            if (path.isNullOrBlank()) {
                Toast.makeText(this, "Could not create web archive", Toast.LENGTH_LONG).show()
                return@saveWebArchive
            }
            pendingMhtmlFile = File(path)
            val create = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "multipart/related"
                putExtra(Intent.EXTRA_TITLE, "$safeName.mhtml")
            }
            startActivityForResult(create, 104)
        }
    }

    private fun savePageAsPdf() {
        val web = activeWeb() ?: return
        val title = pages.getOrNull(active)?.title ?: "webpage"
        val safeName = title.replace(Regex("[\\\\\\\\/:*?\\\"<>|]"), "_").take(70).ifBlank { "webpage" }
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = web.createPrintDocumentAdapter(safeName)
        printManager.print(
            safeName,
            adapter,
            PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setResolution(android.print.PrintAttributes.Resolution("browser", "Browser", 300, 300))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build()
        )
    }

    private fun chooseUpload() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(Intent.createChooser(intent, "Select files to upload"), 102)
    }

    @Deprecated("Deprecated by Android but retained for broad API compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 101) {
            val results = if (resultCode == RESULT_OK && data != null) {
                data.clipData?.let { clip ->
                    Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                } ?: data.data?.let { arrayOf(it) }
            } else null
            uploadCallback?.onReceiveValue(results)
            uploadCallback = null
        } else if (requestCode == 102 && resultCode == RESULT_OK && data != null) {
            Toast.makeText(this, "Select the upload control on the website and choose files.", Toast.LENGTH_LONG).show()
        } else if (requestCode == 103 && resultCode == RESULT_OK && data?.data != null) {
            val destination = data.data!!
            val js = if (pendingSavePlainText) "document.body ? document.body.innerText : document.documentElement.innerText"
                      else "'<!doctype html>\\n' + document.documentElement.outerHTML"
            activeWeb()?.evaluateJavascript(js) { encoded ->
                runCatching {
                    val decoded = org.json.JSONTokener(encoded).nextValue()?.toString() ?: ""
                    contentResolver.openOutputStream(destination)?.use { output ->
                        output.write(decoded.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Cannot open destination")
                    Toast.makeText(this, "Page saved", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this, "Save failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        } else if (requestCode == 104 && resultCode == RESULT_OK && data?.data != null) {
            val source = pendingMhtmlFile
            val destination = data.data!!
            runCatching {
                if (source == null || !source.exists()) throw IllegalStateException("Archive not found")
                contentResolver.openOutputStream(destination)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("Cannot open destination")
                Toast.makeText(this, "MHTML archive saved", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "Archive save failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
            pendingMhtmlFile = null
        }
    }

    private fun startDownload(url: String, agent: String, disposition: String, mime: String) {
        val name = URLUtil.guessFileName(url, disposition, mime)
        val edit = EditText(this).apply { setText(name); selectAll() }
        AlertDialog.Builder(this).setTitle("Download file").setMessage("File name")
            .setView(edit).setPositiveButton("Download") { _, _ ->
                runCatching {
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setTitle(edit.text.toString())
                        .setDescription(url)
                        .setMimeType(mime)
                        .addRequestHeader("User-Agent", agent)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, edit.text.toString())
                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                    Toast.makeText(this, "Download started. See Android Downloads.", Toast.LENGTH_LONG).show()
                }.onFailure { Toast.makeText(this, "Could not start download: ${it.message}", Toast.LENGTH_LONG).show() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showDownloads() {
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val cursor = manager.query(DownloadManager.Query())
        val lines = mutableListOf<String>()
        cursor.use {
            while (it.moveToNext()) {
                val title = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE))
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val size = if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else "${formatBytes(done)} / total unknown"
                lines.add("$title\n$size\n${downloadStatus(status)}")
            }
        }
        AlertDialog.Builder(this).setTitle("Downloads")
            .setItems(lines.toTypedArray()) { _, which ->
                Toast.makeText(this, lines.getOrNull(which) ?: "", Toast.LENGTH_LONG).show()
            }.setPositiveButton("Close", null).show()
    }

    private fun formatBytes(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
        n < 1024L * 1024L * 1024L -> "%.1f MB".format(n / (1024.0 * 1024))
        else -> "%.2f GB".format(n / (1024.0 * 1024 * 1024))
    }

    private fun downloadStatus(status: Int): String = when (status) {
        DownloadManager.STATUS_SUCCESSFUL -> "Completed"
        DownloadManager.STATUS_FAILED -> "Failed"
        DownloadManager.STATUS_RUNNING -> "Downloading"
        DownloadManager.STATUS_PAUSED -> "Paused"
        else -> "Pending"
    }

    private fun showBookmarks() {
        val saved = prefs.getString("bookmarks", "[]") ?: "[]"
        val array = JSONArray(saved)
        val items = Array(array.length()) { i -> array.getJSONObject(i).optString("title") + "\n" + array.getJSONObject(i).optString("url") }
        AlertDialog.Builder(this).setTitle("Bookmarks")
            .setItems(items) { _, which -> navigate(array.getJSONObject(which).optString("url")) }
            .setPositiveButton("Add current page") { _, _ -> addBookmark() }
            .setNegativeButton("Close", null).show()
    }

    private fun addBookmark() {
        val array = JSONArray(prefs.getString("bookmarks", "[]") ?: "[]")
        val p = pages.getOrNull(active) ?: return
        array.put(JSONObject().put("title", p.title).put("url", p.url))
        prefs.edit().putString("bookmarks", array.toString()).apply()
        Toast.makeText(this, "Bookmark saved", Toast.LENGTH_SHORT).show()
    }

    private fun shareCurrent() {
        val p = pages.getOrNull(active) ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "${p.title}\n${p.url}")
        }
        startActivity(Intent.createChooser(send, "Share page"))
    }

    private fun restoreSession(incoming: Intent?) {
        val incomingUrl = incoming?.dataString
            ?: incoming?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)
        if (incomingUrl != null) {
            newPage(incomingUrl)
            return
        }
        val saved = prefs.getString("tabs", null)
        if (saved.isNullOrBlank()) { newPage(); return }
        runCatching {
            val arr = JSONArray(saved)
            for (i in 0 until arr.length()) {
                val url = arr.getJSONObject(i).optString("url", "https://www.google.com")
                val web = WebView(this); configureWebView(web)
                pages.add(Page(web, url = url))
            }
            active = prefs.getInt("active", 0).coerceIn(0, pages.lastIndex)
            activate(active)
            pages.forEach { it.web.loadUrl(it.url) }
        }.onFailure { pages.clear(); newPage() }
    }

    private fun saveSession() {
        val arr = JSONArray()
        pages.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title)) }
        prefs.edit().putString("tabs", arr.toString()).putInt("active", active).apply()
    }

    override fun onResume() {
        super.onResume()
        clockHandler.removeCallbacks(hourlyLightRunnable)
        clockHandler.post(hourlyLightRunnable)
    }

    override fun onPause() {
        clockHandler.removeCallbacks(hourlyLightRunnable)
        if (lightShowUntil != 0L) {
            animatedButtons.forEach {
                it.setBackgroundColor(orange)
                it.setTextColor(buttonText)
            }
            lightShowUntil = 0L
        }
        saveSession()
        super.onPause()
    }

    override fun onDestroy() {
        clockHandler.removeCallbacks(hourlyLightRunnable)
        saveSession()
        uploadCallback?.onReceiveValue(null)
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
