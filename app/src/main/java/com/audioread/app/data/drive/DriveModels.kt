package com.audioread.app.data.drive

import kotlinx.serialization.Serializable

@Serializable
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: String? = null,
    val parents: List<String> = emptyList(),
    val shortcutDetails: ShortcutDetails? = null,
    val thumbnailLink: String? = null
) {
    val effectiveId: String
        get() = shortcutDetails?.targetId?.takeIf { it.isNotBlank() } ?: id

    val effectiveMimeType: String
        get() = shortcutDetails?.targetMimeType?.takeIf { it.isNotBlank() } ?: mimeType

    val sizeBytes: Long
        get() = size?.toLongOrNull() ?: 0L

    val isFolder: Boolean
        get() = effectiveMimeType == MIME_FOLDER

    val isShortcut: Boolean
        get() = mimeType == MIME_SHORTCUT

    companion object {
        const val MIME_FOLDER = "application/vnd.google-apps.folder"
        const val MIME_SHORTCUT = "application/vnd.google-apps.shortcut"
    }
}

@Serializable
data class ShortcutDetails(
    val targetId: String = "",
    val targetMimeType: String = ""
)

@Serializable
data class DriveFileList(
    val nextPageToken: String? = null,
    val files: List<DriveFile> = emptyList()
)
