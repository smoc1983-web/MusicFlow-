package com.musicflow.app

import android.content.Context

/** Store only explicit, confirmed user choices; never infer permission from VPN use. */
internal object TorrentPreferences {
    private const val PREFS = "torrent_preferences"
    private const val VPN = "skip_vpn_warning"
    private const val CONSENT = "permission_acknowledged"
    private const val SUBTITLES = "subtitles_enabled"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun skipVpnWarning(context: Context) = prefs(context).getBoolean(VPN, false)
    fun setSkipVpnWarning(context: Context, value: Boolean) { prefs(context).edit().putBoolean(VPN, value).apply() }
    fun hasConsent(context: Context) = prefs(context).getBoolean(CONSENT, false)
    fun setConsent(context: Context, value: Boolean) { prefs(context).edit().putBoolean(CONSENT, value).apply() }
    fun subtitlesEnabled(context: Context) = prefs(context).getBoolean(SUBTITLES, false)
    fun setSubtitlesEnabled(context: Context, value: Boolean) { prefs(context).edit().putBoolean(SUBTITLES, value).apply() }
}
