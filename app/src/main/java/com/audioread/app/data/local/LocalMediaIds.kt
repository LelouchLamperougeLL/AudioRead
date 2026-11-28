package com.audioread.app.data.local

import java.security.MessageDigest

object LocalMediaIds {
    const val LOCAL_PREFIX = "local::"

    fun isLocalId(id: String?): Boolean = id?.startsWith(LOCAL_PREFIX) == true

    fun toLocalFileId(documentUri: String): String =
        if (isLocalId(documentUri)) documentUri else "$LOCAL_PREFIX$documentUri"

    fun extractLocalUri(fileId: String): String =
        if (isLocalId(fileId)) fileId.removePrefix(LOCAL_PREFIX) else fileId

    fun toLocalBookId(treeUri: String, uniqueNodeKey: String): String =
        "${LOCAL_PREFIX}book::${sha256Hex("$treeUri|$uniqueNodeKey").take(24)}"

    fun epubCacheFileName(epubFileId: String): String =
        if (isLocalId(epubFileId)) {
            "local_${sha256Hex(epubFileId).take(24)}.epub"
        } else {
            "$epubFileId.epub"
        }

    fun mediaCoverCacheFileName(bookId: String, audioKey: String): String =
        "cover_${sha256Hex("$bookId|$audioKey").take(24)}.img"

    internal fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(((b.toInt() shr 4) and 0xF).toString(16))
                append((b.toInt() and 0xF).toString(16))
            }
        }
    }
}
