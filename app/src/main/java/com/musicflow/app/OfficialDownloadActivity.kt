package com.musicflow.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*

/** In-app first-party download view. No interception of player requests,
 * JS injection, cookie export, DRM handling or external browser launch. */
class OfficialDownloadActivity : Activity() {
    companion object {
        const val TRACK_PATH = "track_path"
        const val TRACK_TITLE = "track_title"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var browser: WebView? = null
    private var pending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !OfficialWebDownloadPolicy.publicAddress(request.url.toString())
        }
        view.setDownloadListener { url, _, disposition, mime, _ ->
            if (pending || view.url != page ||
                !OfficialWebDownloadPolicy.attachmentEvent(url, disposition, mime)) {
                AppDiagnostics.info("Downloads", "browser event rejected: not an explicit public audio attachment")
                status.text = "Источник не предложил поддерживаемый аудиофайл."
                return@setDownloadListener
            }
            pending = true
            status.text = "Проверяем предлагаемый файл…"
            scope.launch {
                val info = withContext(Dispatchers.IO) {
                    try { DirectFileSizeInspector.inspect(url, allowAudioAttachmentProbe = true) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                }
                val attachment = info?.let { VerifiedAudioAttachment.from(url, it) }
                val choice = MusicDownloadChoicePolicy.eligible(url, "Zaycev.net")
                val accepted = attachment != null ||
                    (choice != null && info != null && TrackDownloadOfferPolicy.offered(choice, info))
                if (!accepted || isFinishing || isDestroyed) {
                    pending = false
                    status.text = "Не удалось подтвердить доступность файла."
                    return@launch
                }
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
