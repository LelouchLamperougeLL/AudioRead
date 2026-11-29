package com.audioread.app.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import kotlin.math.roundToLong

/**
 * Reads a Readium guided-navigation package (.gnp) as written by `stalign align --out-format gnp`:
 *
 *  - manifest.json       { readingOrder: [ { href: "GND/<spine-id>.json", ... } ] }
 *  - GND/<spine-id>.json { guided: [ { children: [ { textref, audioref: "Audio/x.m4b#t=1.2,3.4" } ] } ] }
 *
 * Objects may nest arbitrarily (seq/par); every object carrying both a textref with a
 * fragment and a timed audioref becomes one [SyncClip], in reading order.
 */
object GnpParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(input: InputStream): List<SyncClip> {
        val entries = LinkedHashMap<String, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                    entries[entry.name.trimStart('/')] = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        return parseEntries(entries)
    }

    /** [entries]: archive path -> JSON text. Exposed for tests. */
    fun parseEntries(entries: Map<String, String>): List<SyncClip> {
        val order = readingOrder(entries["manifest.json"])
        val docNames = buildList {
            order.forEach { if (entries.containsKey(it)) add(it) }
            // Documents the manifest does not list still carry timings; keep them, after.
            entries.keys
                .filter { it.startsWith("GND/") && it !in order }
                .sorted()
                .forEach { add(it) }
        }

        val clips = ArrayList<SyncClip>()
        for (name in docNames) {
            val root = runCatching { json.parseToJsonElement(entries.getValue(name)) }.getOrNull() ?: continue
            val guided = (root as? JsonObject)?.get("guided") as? JsonArray ?: continue
            collect(guided, clips)
        }
        return clips
    }

    private fun readingOrder(manifest: String?): List<String> {
        if (manifest.isNullOrBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(manifest).jsonObject }.getOrNull() ?: return emptyList()
        val items = root["readingOrder"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { item ->
            (item as? JsonObject)?.get("href")?.jsonPrimitive?.contentOrNull
                ?.substringBefore('#')
                ?.trimStart('/')
        }
    }

    private fun collect(nodes: JsonArray, out: MutableList<SyncClip>) {
        for (node in nodes) {
            val obj = node as? JsonObject ?: continue
            val textref = obj.string("textref")
            val audioref = obj.string("audioref")
            if (textref != null && audioref != null) {
                toClip(textref, audioref)?.let(out::add)
            }
            (obj["children"] as? JsonArray)?.let { collect(it, out) }
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    internal fun toClip(textref: String, audioref: String): SyncClip? {
        val href = textref.substringBefore('#').trimStart('/')
        val fragment = textref.substringAfter('#', "").takeIf { it.isNotEmpty() } ?: return null
        val audioPath = audioref.substringBefore('#')
        val time = audioref.substringAfter('#', "")
        val (start, end) = parseMediaFragment(time) ?: return null
        val audioFile = decode(audioPath.substringAfterLast('/'))
        if (href.isEmpty() || audioFile.isEmpty()) return null
        return SyncClip(
            href = decode(href),
            fragment = decode(fragment),
            audioFile = audioFile,
            startMs = (start * 1000.0).roundToLong(),
            endMs = (end * 1000.0).roundToLong(),
        )
    }

    /** Parses a W3C media fragment such as "t=12.5,14" or "t=npt:12.5,14". */
    internal fun parseMediaFragment(fragment: String): Pair<Double, Double>? {
        val value = fragment.split('&').firstOrNull { it.startsWith("t=") }?.removePrefix("t=") ?: return null
        val parts = value.removePrefix("npt:").split(',')
        val start = parseClock(parts.getOrNull(0)) ?: return null
        val end = parseClock(parts.getOrNull(1)) ?: return null
        if (end < start) return null
        return start to end
    }

    /** Seconds, or [hh:]mm:ss[.fff]. */
    private fun parseClock(raw: String?): Double? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (':' !in text) return text.toDoubleOrNull()
        val pieces = text.split(':').map { it.toDoubleOrNull() ?: return null }
        return pieces.fold(0.0) { acc, part -> acc * 60.0 + part }
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
}
