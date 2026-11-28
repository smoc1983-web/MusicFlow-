package com.musicflow.app

internal enum class DirectRangeSupport { ADVERTISED, UNSUPPORTED, UNKNOWN }

internal data class DirectTransferInfo(
    val status: Int,
    val bytes: Long?,
    val mimeType: String?,
    val rangeSupport: DirectRangeSupport,
    val hasValidator: Boolean,
    val isAttachment: Boolean = false
) {
    companion object {
        fun fromHeaders(status: Int, length: Long, type: String?, acceptRanges: String?,
            etag: String?, lastModified: String?, disposition: String? = null): DirectTransferInfo {
            if (status !in 200..299)
                return DirectTransferInfo(status, null, null, DirectRangeSupport.UNKNOWN, false)
            val ranges = acceptRanges.orEmpty().split(',').map { it.trim() }
            val support = when {
                ranges.any { it.equals("none", true) } -> DirectRangeSupport.UNSUPPORTED
                ranges.any { it.equals("bytes", true) } -> DirectRangeSupport.ADVERTISED
                else -> DirectRangeSupport.UNKNOWN
            }
            val strongTag = etag?.trim()?.let { it.length >= 2 && it.startsWith('"') && it.endsWith('"') } == true
            return DirectTransferInfo(status, length.takeIf { it > 0L },
                type?.substringBefore(';')?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")) },
                support, strongTag || !lastModified.isNullOrBlank(),
                disposition?.substringBefore(';')?.trim().equals("attachment", true))
        }
    }
}
