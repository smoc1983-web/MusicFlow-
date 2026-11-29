package com.musicflow.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*

/** In-app first-party download view. No interception of player requests,
 * cookie export, DRM handling or external browser launch. Read-only scan of explicit file links. */
class OfficialDownloadActivity : Activity() {
    companion object {
        const val TRACK_PATH = "track_path"
        const val TRACK_TITLE = "track_title"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var browser: WebView? = null
    private var pending = false
    private var scanJob: Job? = null
    private val checkedLinks = mutableSetOf<String>()

    private fun report(message: String) {
        Log.i("MusicFlowDownload", message)
        AppDiagnostics.info("Downloads", message)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDiagnostics.initialize(this)
        report("official browser start; WebView=" + WebView.getCurrentWebViewPackage()?.versionName.orEmpty())
        val page = OfficialTrackPage.zaycev(intent.getStringExtra(TRACK_PATH))
            ?: run { finish(); return }
        val title = intent.getStringExtra(TRACK_TITLE).orEmpty().take(180).ifBlank { "Музыка" }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val close = Button(this).apply {
            text = "Назад в MusicFlow"
            setOnClickListener { finish() }
        }
        val status = TextView(this).apply {
            text = "Используйте штатное скачивание композиции, если оно доступно."
            setPadding(16, 12, 16, 12)
        }
        layout.addView(close)
        layout.addView(status)
        val view = WebView(this)
        browser = view
        layout.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(layout)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        fun verifyOffer(url: String, explicit: Boolean) {
            if (pending || !OfficialWebDownloadPolicy.sameTrackPage(page, view.url)) return
            pending = true
            status.text = "Проверяем предлагаемый файл…"
            scope.launch {
                val info = withContext(Dispatchers.IO) {
                    try { DirectFileSizeInspector.inspect(url, allowAudioAttachmentProbe = true) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        report("download HEAD error=" + error.javaClass.simpleName)
                        null
                    }
                }
                report("download HEAD status=" + (info?.status ?: 0) + "; audio=" +
                    (info?.mimeType?.startsWith("audio/", true) == true) +
                    "; attachment=" + (info?.isAttachment == true) + "; bytes=" + (info?.bytes ?: 0))
                val attachment = info?.let { VerifiedAudioAttachment.from(url, it) }
                val choice = MusicDownloadChoicePolicy.eligible(url, "Zaycev.net")
                val accepted = attachment != null ||
                    (choice != null && info != null && TrackDownloadOfferPolicy.offered(choice, info, explicit))
                if (!accepted || isFinishing || isDestroyed ||
                    !OfficialWebDownloadPolicy.sameTrackPage(page, view.url)) {
                    pending = false
                    status.text = "Не удалось подтвердить доступность файла."
                    return@launch
                }
                report("download verified; confirmation visible")
                AlertDialog.Builder(this@OfficialDownloadActivity)
                    .setTitle("Скачать файл")
                    .setMessage(title + "\n" + DownloadSizeEstimate.format(info?.bytes, false))
                    .setNegativeButton("Отмена") { _, _ -> pending = false }
                    .setPositiveButton("Скачать") { _, _ ->
                        pending = false
                        val result = MediaDownloads.enqueue(this@OfficialDownloadActivity, url, title,
                            DownloadMediaKind.MUSIC, verifiedAudio = attachment)
                        MediaDownloads.showResult(this@OfficialDownloadActivity, result)
                        if (result is DownloadPlanResult.Accepted) finish()
                    }.setOnCancelListener { pending = false }.show()
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val address = request.url.toString()
                val allowed = OfficialWebDownloadPolicy.publicAddress(address) ||
                    OfficialWebDownloadPolicy.sameTrackPage(page, address)
                report("main navigation allowed=" + allowed + "; sameTrack=" +
                    OfficialWebDownloadPolicy.sameTrackPage(page, address))
                return !allowed
            }

            override fun onPageFinished(v: WebView, url: String) {
                val sameTrack = OfficialWebDownloadPolicy.sameTrackPage(page, url)
                report("page finished; sameTrack=" + sameTrack)
                scanJob?.cancel()
                if (sameTrack) scanJob = scope.launch {
                    repeat(30) {
                        delay(1000)
                        if (!pending && OfficialWebDownloadPolicy.sameTrackPage(page, v.url)) {
                            v.evaluateJavascript(RenderedDownloadDiscovery.script) { json ->
                                if (isDestroyed || isFinishing || pending ||
                                    !OfficialWebDownloadPolicy.sameTrackPage(page, v.url)) return@evaluateJavascript
                                val links = RenderedDownloadDiscovery.parse(json)
                                val next = links.firstOrNull { it !in checkedLinks && checkedLinks.size < 24 }
                                if (next != null) {
                                    checkedLinks.add(next)
                                    report("rendered explicit download candidate; count=" + links.size)
                                    verifyOffer(next, true)
                                }
                            }
                        }
                    }
                }
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) report("main page network error=" + error.errorCode)
            }

            override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) report("main page http=" + response.statusCode)
            }
        }
        view.setDownloadListener { url, _, disposition, mime, length ->
            val sameTrack = OfficialWebDownloadPolicy.sameTrackPage(page, view.url)
            val eligible = OfficialWebDownloadPolicy.attachmentEvent(url, disposition, mime)
            report("browser download event; sameTrack=$sameTrack; eligible=$eligible; bytes=$length; pending=$pending")
            if (pending || !sameTrack || !eligible) {
                report("browser event rejected before HEAD")
                status.text = "Источник не предложил поддерживаемый аудиофайл."
                return@setDownloadListener
            }
            verifyOffer(url, false)
        }
        view.loadUrl(page)
    }

    override fun onDestroy() {
        scope.cancel()
        browser?.let {
            it.setDownloadListener(null)
            it.stopLoading()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        browser = null
        super.onDestroy()
    }
}
