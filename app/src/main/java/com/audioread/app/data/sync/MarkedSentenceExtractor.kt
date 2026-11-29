package com.audioread.app.data.sync

/**
 * Pulls the sentence spans out of one XHTML file of a Storyteller-marked EPUB:
 *
 *   <span id="Section0001.xhtml-s4" epub:type="storyteller:sentence-span">Mr. Bennet replied…</span>
 *
 * A small tag scanner rather than an XML parser: real-world XHTML carries HTML entities,
 * stray DOCTYPEs and the odd malformed tag, none of which should cost us the sentences.
 */
object MarkedSentenceExtractor {

    private val SKIPPED_ELEMENTS = setOf("rt", "rp", "script", "style")
    private val tagNameRegex = Regex("""^/?\s*([A-Za-z][\w:.-]*)""")
    private val attrRegex = Regex("""([A-Za-z_:][\w:.-]*)\s*=\s*("([^"]*)"|'([^']*)')""")
    private val sentenceIdRegex = Regex(""".+-s\d+$""")
    private val whitespace = Regex("""\s+""")

    fun extract(xhtml: String): List<SentenceText> {
        val out = ArrayList<SentenceText>()
        var i = 0
        val n = xhtml.length

        var currentId: String? = null
        var spanDepth = 0          // nested <span> depth inside the current sentence
        var skipDepth = 0          // inside <rt>/<rp>/<script>/<style>: text the reader does not show inline
        val text = StringBuilder()

        fun finish() {
            val id = currentId ?: return
            val cleaned = whitespace.replace(decodeEntities(text.toString()), " ").trim()
            if (cleaned.isNotEmpty()) out += SentenceText(id, cleaned)
            currentId = null
            spanDepth = 0
            skipDepth = 0
            text.setLength(0)
        }

        while (i < n) {
            val lt = xhtml.indexOf('<', i)
            if (lt < 0) {
                if (currentId != null && skipDepth == 0) text.append(xhtml, i, n)
                break
            }
            if (currentId != null && skipDepth == 0 && lt > i) text.append(xhtml, i, lt)

            when {
                xhtml.startsWith("<!--", lt) -> {
                    val end = xhtml.indexOf("-->", lt + 4)
                    i = if (end < 0) n else end + 3
                    continue
                }
                xhtml.startsWith("<![CDATA[", lt) -> {
                    val end = xhtml.indexOf("]]>", lt + 9)
                    val stop = if (end < 0) n else end
                    if (currentId != null && skipDepth == 0) text.append(xhtml, lt + 9, stop)
                    i = if (end < 0) n else end + 3
                    continue
                }
                xhtml.startsWith("<!", lt) || xhtml.startsWith("<?", lt) -> {
                    val end = xhtml.indexOf('>', lt + 2)
                    i = if (end < 0) n else end + 1
                    continue
                }
            }

            val gt = findTagEnd(xhtml, lt + 1)
            if (gt < 0) break
            val body = xhtml.substring(lt + 1, gt)
            i = gt + 1

            val isClosing = body.startsWith("/")
            val selfClosing = body.endsWith("/")
            val name = tagNameRegex.find(body)?.groupValues?.get(1)?.lowercase() ?: continue
            val isSpan = name == "span" || name.endsWith(":span")

            if (currentId == null) {
                if (!isClosing && isSpan && !selfClosing) {
                    val attrs = attributes(body)
                    val id = attrs["id"]
                    val type = attrs["epub:type"].orEmpty()
                    if (!id.isNullOrBlank() && ("sentence" in type || sentenceIdRegex.matches(id))) {
                        currentId = id
                        spanDepth = 0
                    }
                }
                continue
            }

            // Inside a sentence span.
            if (isSpan) {
                if (isClosing) {
                    if (spanDepth == 0) finish() else spanDepth--
                } else if (!selfClosing) {
                    spanDepth++
                }
            } else if (name in SKIPPED_ELEMENTS) {
                // Matches the reader's text index (readaloud.js), which leaves these out.
                if (isClosing) {
                    if (skipDepth > 0) skipDepth--
                } else if (!selfClosing) {
                    skipDepth++
                }
            } else if (name == "br" || name == "p" || name == "div") {
                text.append(' ')
            }
        }
        finish()
        return out
    }

    /** Index of the '>' closing a tag that starts at [from], skipping quoted attribute values. */
    private fun findTagEnd(s: String, from: Int): Int {
        var quote: Char? = null
        var i = from
        while (i < s.length) {
            val c = s[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i
            }
            i++
        }
        return -1
    }

    private fun attributes(tagBody: String): Map<String, String> =
        attrRegex.findAll(tagBody).associate { m ->
            m.groupValues[1].lowercase() to decodeEntities(m.groups[3]?.value ?: m.groups[4]?.value.orEmpty())
        }

    private val namedEntities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "shy" to "­", "mdash" to "—", "ndash" to "–",
        "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“",
        "rdquo" to "”", "laquo" to "«", "raquo" to "»", "copy" to "©",
        "eacute" to "é", "egrave" to "è", "agrave" to "à", "ccedil" to "ç",
        "thinsp" to " ", "ensp" to " ", "emsp" to " ", "zwnj" to "‌", "zwj" to "‍"
    )
    private val entityRegex = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|[A-Za-z][A-Za-z0-9]*);""")

    internal fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return entityRegex.replace(s) { m ->
            val body = m.groupValues[1]
            when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    body.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
                body.startsWith("#") ->
                    body.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
                else -> namedEntities[body] ?: m.value
            }
        }
    }
}
