package com.musicflow.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable

@Composable
internal fun TrackDownloadButton(title: String, onDownload: () -> Unit) {
    IconButton(onClick = onDownload) {
        Icon(Icons.Filled.FileDownload, contentDescription = "Скачать: " + title,
            tint = LocalMusicFlowPalette.current.accent)
    }
}
