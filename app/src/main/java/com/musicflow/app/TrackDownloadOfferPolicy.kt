package com.musicflow.app

import java.net.URI

/** Only explicitly offered, finite audio attachments may be suggested by the
 * new row-download lookup. A playback URL is not permission to download. */
internal object TrackDownloadOfferPolicy {
    fun candidates(artist: String, title: String, durationSec: Long, recordings: List<Track>): List<MusicDownloadChoice> =
        MusicDownloadChoicePolicy.choices(recordings.filter {
            recordingMatches(it, artist, title, durationSec)
        }.flatMap { it.streams() }).filter { choice ->
            val uri = runCatching { URI(choice.url) }.getOrNull()
            !choice.isAdaptive && uri != null && uri.rawQuery == null && uri.rawFragment == null
        }

    fun offered(choice: MusicDownloadChoice, info: DirectTransferInfo, explicitDownload: Boolean = false): Boolean {
        val plan = MediaDownloadPolicy.plan(choice.url, "Audio", DownloadMediaKind.MUSIC)
        return !choice.isAdaptive && plan is DownloadPlanResult.Accepted &&
            info.status == 200 && (info.isAttachment || explicitDownload) && (info.bytes ?: 0) > 0 &&
            (info.mimeType.equals(plan.value.mimeType, ignoreCase = true) ||
                (explicitDownload && choice.source.startsWith("Openverse · ") &&
                    plan.value.mimeType == "audio/ogg" &&
                    info.mimeType.equals("application/ogg", ignoreCase = true)))
    }
}
