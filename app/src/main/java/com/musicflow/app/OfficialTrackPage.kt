package com.musicflow.app

/** Accept only the official public track-page paths already provided by the catalog. */
internal object OfficialTrackPage {
    fun zaycev(path: String?): String? =
        path?.takeIf { Regex("/pages/[0-9]+/[0-9]+[.]shtml").matches(it) }
            ?.let { "https://zaycev.net" + it }
}
