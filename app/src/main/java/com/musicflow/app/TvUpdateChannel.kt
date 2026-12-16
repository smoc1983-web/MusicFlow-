package com.musicflow.app

/** Public identity of the independent ARM TV release channel. No private key here. */
internal object TvUpdateChannel {
    const val PACKAGE = "com.musicflow.preview.tv.dev"
    const val CERTIFICATE = "a08d130ce58140602906c31eea316f517bfe7c28399b0ba6db874b763ac55b50"
    private const val PREFIX = "https://github.com/smoc1983-web/MusicFlow-/releases/download/"
    private val pattern = Regex("""^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)-tv$""")

    fun versionCode(tag: String): Long? {
        val match = pattern.matchEntire(tag) ?: return null
        val major = match.groupValues[1].toLongOrNull() ?: return null
        val minor = match.groupValues[2].toLongOrNull() ?: return null
        val patch = match.groupValues[3].toLongOrNull() ?: return null
        if (major !in 0L..100_000L || minor !in 0L..99L || patch !in 0L..99L) return null
        return major * 10_000L + minor * 100L + patch
    }

    fun assetName(tag: String): String? =
        if (versionCode(tag) != null) "MusicFlow-TV_${tag.removePrefix("v").removeSuffix("-tv")}.apk" else null

    fun acceptsUrl(tag: String, url: String): Boolean {
        val name = assetName(tag) ?: return false
        return url == PREFIX + tag + "/" + name
    }

    fun acceptsSigners(current: Set<String>, incoming: Set<String>): Boolean =
        current == setOf(CERTIFICATE) && incoming == setOf(CERTIFICATE)
}
