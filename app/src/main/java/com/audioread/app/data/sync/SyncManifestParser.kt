package com.audioread.app.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Parses Sync/manifest.json (align-library.mjs, version 1). Unknown fields are ignored. */
object SyncManifestParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): SyncLibraryManifest? {
        val root = runCatching { json.parseToJsonElement(text.removePrefix("﻿")) }.getOrNull() as? JsonObject
            ?: return null

        fun JsonObject.str(key: String): String? =
            runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

        fun objects(key: String): List<JsonObject> =
            (root[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        val epubs = objects("epubs").mapNotNull { o ->
            val original = o.str("original") ?: return@mapNotNull null
            val marked = o.str("marked") ?: return@mapNotNull null
            SyncEpubEntry(original, marked)
        }
        val audiobooks = objects("audiobooks").mapNotNull { o ->
            val path = o.str("path") ?: return@mapNotNull null
            SyncAudiobookEntry(o.str("narrator").orEmpty(), path, o.str("kind").orEmpty())
        }
        val alignments = objects("alignments").mapNotNull { o ->
            val original = o.str("originalEpub") ?: return@mapNotNull null
            val syncFile = o.str("syncFile") ?: return@mapNotNull null
            SyncAlignmentEntry(
                originalEpub = original,
                markedEpub = o.str("markedEpub").orEmpty(),
                narrator = o.str("narrator").orEmpty(),
                audioPath = o.str("audioPath").orEmpty(),
                audioKind = o.str("audioKind").orEmpty(),
                syncFile = syncFile,
            )
        }
        return SyncLibraryManifest(
            bookFolder = root.str("bookFolder"),
            epubs = epubs,
            audiobooks = audiobooks,
            alignments = alignments,
        )
    }
}
