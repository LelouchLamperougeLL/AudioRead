package com.audioread.app.data.parser

data class ParsedFolderMeta(
    val rawName: String,
    val cleanTitle: String,
    val author: String?,
    val year: String?,
    val sortKey: String
)

data class ParsedFileMeta(
    val fileName: String,
    val stem: String,
    val baseTitle: String,
    val editionLabel: String,
    val bracketTag: String?
)

object BookMetadataParser {

    private val leadingBracketRegex = Regex("""^\[([^\]]+)]\s*(.+)$""")
    private val trailingBracketRegex = Regex("""^(.*?)\s*\[([^\]]+)]\s*$""")
    private val parentheticalRegex = Regex("""\(([^)]+)\)\s*$""")
    private val yearRegex = Regex("""^\d{4}(?:\s*-\s*\d{4})?$""")
    private val numberPaddingRegex = Regex("""\d+""")

    fun parseFolderName(rawName: String): ParsedFolderMeta {
        val trimmed = rawName.trim()
        val match = leadingBracketRegex.matchEntire(trimmed)
        if (match == null) {
            return ParsedFolderMeta(
                rawName = rawName,
                cleanTitle = trimmed,
                author = null,
                year = null,
                sortKey = buildSortKey(year = null, title = trimmed)
            )
        }

        val bracketContent = match.groupValues[1].trim()
        val titlePart = match.groupValues[2].trim().ifEmpty { trimmed }
        val segments = bracketContent.split(';').map { it.trim() }.filter { it.isNotEmpty() }

        var author: String? = null
        var year: String? = null

        when {
            segments.size >= 2 -> {
                val last = segments.last()
                if (yearRegex.matches(last)) {
                    year = last
                    author = segments.dropLast(1).joinToString("; ")
                } else {
                    author = segments.joinToString("; ")
                }
            }
            segments.size == 1 -> {
                val only = segments.first()
                if (yearRegex.matches(only)) {
                    year = only
                } else {
                    author = only
                }
            }
        }

        return ParsedFolderMeta(
            rawName = rawName,
            cleanTitle = titlePart,
            author = author?.takeIf { it.isNotBlank() },
            year = year?.takeIf { it.isNotBlank() },
            sortKey = buildSortKey(year = year, title = titlePart)
        )
    }

    fun parseMediaFileName(fileName: String, bookAuthor: String? = null): ParsedFileMeta {
        val dotIdx = fileName.lastIndexOf('.')
        val stem = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName

        val bracketMatch = trailingBracketRegex.matchEntire(stem)
        val beforeBracket = bracketMatch?.groupValues?.get(1)?.trim() ?: stem
        val bracketTag = bracketMatch?.groupValues?.get(2)?.trim()?.takeIf { it.isNotEmpty() }

        val parenMatch = parentheticalRegex.find(beforeBracket)
        val parenQualifier = parenMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val baseTitle = if (parenMatch != null) {
            beforeBracket.removeRange(parenMatch.range).trim()
        } else {
            beforeBracket.trim()
        }

        val labelParts = buildList {
            if (!parenQualifier.isNullOrBlank()) {
                add(parenQualifier)
            }
            if (!bracketTag.isNullOrBlank()) {
                val normalizedBracket = bracketTag.trim()
                val sameAsAuthor = !bookAuthor.isNullOrBlank() &&
                    normalizedBracket.equals(bookAuthor.trim(), ignoreCase = true)
                if (!sameAsAuthor || isEmpty()) {
                    add(normalizedBracket)
                }
            }
        }

        val editionLabel = when {
            labelParts.isNotEmpty() -> labelParts.joinToString(" · ")
            baseTitle.isNotBlank() && !baseTitle.equals(stem, ignoreCase = true) -> baseTitle
            else -> "Standard"
        }

        return ParsedFileMeta(
            fileName = fileName,
            stem = stem,
            baseTitle = baseTitle.ifBlank { stem },
            editionLabel = editionLabel,
            bracketTag = bracketTag
        )
    }

    fun stripExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    fun buildSortKey(year: String?, title: String): String {
        val yearPart = year?.take(4)?.padStart(4, '0') ?: "9999"
        val paddedTitle = numberPaddingRegex.replace(title.lowercase()) { m ->
            m.value.padStart(5, '0')
        }
        return "${yearPart}_$paddedTitle"
    }
}
