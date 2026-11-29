// Read-aloud support for the AudioRead reader: sentence lists, sentence highlighting and
// page-following for both book narration (Storyteller sync) and text-to-speech.
//
// Kotlin owns the sentence lists (id + text per section). Highlighting maps each sentence's
// text onto the *rendered* section by sequential text matching, so it works on the original
// EPUB (CFIs, highlights and reading position stay valid) and never modifies the DOM:
// the current sentence is painted with the CSS Custom Highlight API.

const HL_NAME = 'ar-sentence'
const STYLE_ID = 'audioread-readaloud-style'

const BLOCK_TAGS = new Set([
    'ADDRESS', 'ARTICLE', 'ASIDE', 'BLOCKQUOTE', 'BODY', 'CAPTION', 'DD', 'DIV', 'DL', 'DT',
    'FIGCAPTION', 'FIGURE', 'FOOTER', 'H1', 'H2', 'H3', 'H4', 'H5', 'H6', 'HEADER', 'HR', 'LI',
    'MAIN', 'NAV', 'OL', 'P', 'PRE', 'SECTION', 'TABLE', 'TD', 'TH', 'TR', 'UL',
])
const SKIP_TAGS = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'RT', 'RP', 'TEMPLATE', 'svg', 'SVG', 'math', 'MATH', 'TITLE', 'HEAD'])
const WORDISH = /[\p{L}\p{N}]/u
// Sentence-final tokens that are almost always abbreviations or initials, not sentence ends.
const ABBREVIATION_END = /(?:^|[\s(\[“"‘'—-])(?:Mr|Mrs|Ms|Mx|Messrs|Mme|Mlle|Dr|Drs|St|Sr|Jr|Prof|Rev|Hon|Capt|Col|Gen|Lt|Sgt|Cpl|Maj|Adm|Gov|Pres|Supt|Mt|No|Nos|Vol|Vols|Ch|Fig|vs|cf|etc\.?\s*al|e\.g|i\.e|viz|approx|Inc|Ltd|Co|Bros|[A-Z])\.$/u

const indexCache = new WeakMap()           // doc -> text index

// ---------- text index ----------

function blockOf(node, root) {
    let el = node.parentElement
    while (el && el !== root) {
        if (BLOCK_TAGS.has(el.tagName.toUpperCase())) return el
        el = el.parentElement
    }
    return root
}

function isSkipped(node, root) {
    let el = node.parentElement
    while (el && el !== root) {
        if (SKIP_TAGS.has(el.tagName) || SKIP_TAGS.has(el.tagName.toUpperCase())) return true
        if (el.hidden || el.getAttribute?.('aria-hidden') === 'true') return true
        el = el.parentElement
    }
    return false
}

// full: text with single spaces and '\n' between blocks; nodes/offs map every full char
// back to its DOM position. compact: full without any whitespace (for matching), c2f maps
// compact indexes to full indexes.
export function buildIndex(doc) {
    const cached = indexCache.get(doc)
    if (cached) return cached
    const root = doc.body || doc.documentElement
    const chars = []
    const nodes = []
    const offs = []
    if (root) {
        const walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT)
        let lastBlock = null
        for (let node = walker.nextNode(); node; node = walker.nextNode()) {
            if (!node.data || isSkipped(node, root)) continue
            const block = blockOf(node, root)
            if (block !== lastBlock) {
                if (chars.length && chars[chars.length - 1] !== '\n') {
                    chars.push('\n'); nodes.push(null); offs.push(0)
                }
                lastBlock = block
            }
            const data = node.data
            for (let i = 0; i < data.length; i++) {
                const c = data[i]
                if (c === '­' || c === '​') continue
                if (/\s/.test(c)) {
                    const prev = chars[chars.length - 1]
                    if (chars.length && prev !== ' ' && prev !== '\n') {
                        chars.push(' '); nodes.push(node); offs.push(i)
                    }
                    continue
                }
                chars.push(c); nodes.push(node); offs.push(i)
            }
        }
    }
    const full = chars.join('')
    let compact = ''
    const c2f = []
    const parts = []
    for (let i = 0; i < chars.length; i++) {
        const c = chars[i]
        if (c === ' ' || c === '\n') continue
        parts.push(c)
        c2f.push(i)
    }
    compact = parts.join('')
    const index = { full, nodes, offs, compact, c2f }
    indexCache.set(doc, index)
    return index
}

function makeRange(doc, index, startFull, endFullInclusive) {
    const sNode = index.nodes[startFull]
    const eNode = index.nodes[endFullInclusive]
    if (!sNode || !eNode) return null
    try {
        const range = doc.createRange()
        range.setStart(sNode, index.offs[startFull])
        range.setEnd(eNode, Math.min(eNode.data.length, index.offs[endFullInclusive] + 1))
        return range
    } catch (_) {
        return null
    }
}

// ---------- sentence <-> range mapping ----------

export function mapSentences(doc, sentences) {
    const index = buildIndex(doc)
    const out = new Map()
    let cursor = 0
    for (const s of sentences) {
        const needle = String(s.text || '').replace(/[\s­​]+/g, '')
        if (!needle) continue
        let pos = index.compact.indexOf(needle, cursor)
        let len = needle.length
        // A short sentence found far ahead is probably a different occurrence.
        if (pos >= 0 && pos - cursor > 3000 && needle.length < 24) pos = -1
        if (pos < 0) {
            const head = needle.slice(0, Math.min(28, needle.length))
            const p = index.compact.indexOf(head, cursor)
            if (p >= 0 && p - cursor <= 3000) {
                pos = p
                len = Math.min(needle.length, index.compact.length - p)
            }
        }
        if (pos < 0 || len <= 0) continue
        const range = makeRange(doc, index, index.c2f[pos], index.c2f[pos + len - 1])
        if (!range) continue
        out.set(s.id, range)
        cursor = pos + len
    }
    return out
}

export function segmentDoc(doc, sectionIndex, lang) {
    const index = buildIndex(doc)
    const full = index.full
    let segmenter = null
    try {
        segmenter = new Intl.Segmenter(lang || undefined, { granularity: 'sentence' })
    } catch (_) {
        segmenter = new Intl.Segmenter(undefined, { granularity: 'sentence' })
    }
    const out = []
    let blockStart = 0
    const pushPiece = (s, e) => {
        while (s < e && full[s] === ' ') s++
        while (e > s && full[e - 1] === ' ') e--
        if (e <= s) return
        const text = full.slice(s, e)
        if (!WORDISH.test(text)) return
        out.push({ id: `t${sectionIndex}-${out.length}`, text })
    }
    for (let i = 0; i <= full.length; i++) {
        if (i < full.length && full[i] !== '\n') continue
        if (i > blockStart) {
            const block = full.slice(blockStart, i)
            // Intl.Segmenter breaks after "Mr." or an initial ("J. R. R."); glue those back so
            // the voice does not pause in the middle of a name.
            const pieces = []
            for (const { index: off, segment } of segmenter.segment(block)) {
                const prev = pieces[pieces.length - 1]
                if (prev && (ABBREVIATION_END.test(prev.text.trimEnd()) || /^\s*[\p{Ll}]/u.test(segment))) {
                    prev.text += segment
                } else {
                    pieces.push({ off, text: segment })
                }
            }
            for (const { off, text: segment } of pieces) {
                const s = blockStart + off
                const e = s + segment.length
                if (segment.length <= 450) {
                    pushPiece(s, e)
                    continue
                }
                // Very long "sentences" (lists, run-ons): split at clause punctuation.
                let cut = s
                for (let j = s; j < e; j++) {
                    const c = full[j]
                    if ((j - cut > 180 && /[,;:—]/.test(c)) || j - cut > 420) {
                        pushPiece(cut, j + 1)
                        cut = j + 1
                    }
                }
                pushPiece(cut, e)
            }
        }
        blockStart = i + 1
    }
    return out
}

export function installReadAloud(getView) {
    const sentencesByHref = new Map()          // href -> [{ id, text }]
    const rangeCache = new WeakMap()           // doc -> Map(href -> Map(id -> Range))
    let highlightColor = 'rgba(255, 213, 79, 0.42)'
    let current = null                         // { href, id, doc, range }
    let forceFollowNext = true
    let following = true                       // the reader is on the page being read
    let highlightSeq = 0

    function rangesFor(doc, href) {
        let perDoc = rangeCache.get(doc)
        if (!perDoc) { perDoc = new Map(); rangeCache.set(doc, perDoc) }
        let map = perDoc.get(href)
        if (!map) {
            map = mapSentences(doc, sentencesByHref.get(href) || [])
            perDoc.set(href, map)
        }
        return map
    }

    function rangeFor(doc, href, id) {
        return rangesFor(doc, href).get(id) || null
    }

    // ---------- section helpers ----------

    function sectionIndexOf(view, href) {
        const sections = view?.book?.sections || []
        let clean = String(href || '').replace(/^\/+/, '')
        try { clean = decodeURI(clean) } catch (_) {}
        let idx = sections.findIndex(s => s.id === clean || s.id === href)
        if (idx < 0) {
            const resolved = view.book?.resolveHref?.(clean)
            if (resolved && typeof resolved.index === 'number') idx = resolved.index
        }
        return idx
    }

    function displayed(view) {
        const contents = view?.renderer?.getContents?.() || []
        return contents.find(c => c && c.doc) || null
    }

    function nextLinearIndex(view, from) {
        const sections = view?.book?.sections || []
        for (let i = from + 1; i < sections.length; i++) {
            if (sections[i].linear !== 'no') return i
        }
        return -1
    }

    // ---------- highlight painting ----------

    function ensureStyle(doc) {
        let style = doc.getElementById(STYLE_ID)
        if (!style) {
            style = doc.createElement('style')
            style.id = STYLE_ID
            ;(doc.head || doc.documentElement).appendChild(style)
        }
        const css = `::highlight(${HL_NAME}) { background-color: ${highlightColor}; color: inherit; }`
        if (style.textContent !== css) style.textContent = css
    }

    function paint(doc, range) {
        const win = doc?.defaultView
        if (!win) return
        try {
            ensureStyle(doc)
            if (win.CSS?.highlights && win.Highlight) {
                if (range) win.CSS.highlights.set(HL_NAME, new win.Highlight(range))
                else win.CSS.highlights.delete(HL_NAME)
            }
        } catch (err) {
            console.warn('read-aloud highlight failed', err)
        }
    }

    function unpaint() {
        if (current?.doc) paint(current.doc, null)
    }

    function isVisible(doc, range) {
        try {
            const rects = Array.from(range.getClientRects()).filter(r => r.width > 0 && r.height > 0)
            const r = rects[0]
            if (!r) return false
            const frame = doc.defaultView?.frameElement?.getBoundingClientRect?.()
            const x = (frame ? frame.left : 0) + r.left + Math.min(4, r.width / 2)
            const y = (frame ? frame.top : 0) + r.top + Math.min(4, r.height / 2)
            const w = window.innerWidth || document.documentElement.clientWidth
            const h = window.innerHeight || document.documentElement.clientHeight
            return x >= 0 && x < w && y >= 0 && y < h
        } catch (_) {
            return false
        }
    }

    // ---------- public API (called from Kotlin) ----------

    function setSentences(href, sentencesJson) {
        try {
            const list = typeof sentencesJson === 'string' ? JSON.parse(sentencesJson) : sentencesJson
            sentencesByHref.set(href, Array.isArray(list) ? list : [])
            const entry = displayed(getView())
            if (entry) rangeCache.get(entry.doc)?.delete(href)
        } catch (err) {
            console.warn('setSentences failed', err)
        }
    }

    function setHighlightColor(color) {
        if (color) highlightColor = String(color)
        if (current?.doc && current.range) paint(current.doc, current.range)
    }

    function followNext() {
        forceFollowNext = true
    }

    // mode: 'follow' (turn pages while the reader is following), 'force' (always go there),
    // 'quiet' (paint only when already on screen)
    async function highlight(href, id, mode = 'follow') {
        const view = getView()
        if (!view || !href || !id) return
        const seq = ++highlightSeq
        const force = mode === 'force' || forceFollowNext
        const follow = mode !== 'quiet'
        // Is the reader still following along? Judged by the last sentence actually painted:
        // if the user paged away from it, stop turning pages until play/"read from here".
        // A sentence that could not be mapped keeps the previous verdict.
        if (current?.doc && current.range) following = isVisible(current.doc, current.range)
        const shouldMove = follow && (force || following)

        const sectionIndex = sectionIndexOf(view, href)
        const entry = displayed(view)

        if (entry && entry.index === sectionIndex) {
            const range = rangeFor(entry.doc, href, id)
            if (current?.doc && current.doc !== entry.doc) paint(current.doc, null)
            current = { href, id, doc: entry.doc, range }
            paint(entry.doc, range)
            if (range && shouldMove && !isVisible(entry.doc, range)) {
                forceFollowNext = false
                try { await view.renderer.scrollToAnchor(range) } catch (err) { console.warn(err) }
            } else if (range && force) {
                forceFollowNext = false
            }
            return
        }

        // The sentence lives in a section that is not on screen.
        if (!shouldMove || sectionIndex < 0) {
            unpaint()
            current = { href, id, doc: null, range: null }
            return
        }
        forceFollowNext = false
        unpaint()
        try {
            await view.renderer.goTo({
                index: sectionIndex,
                anchor: doc => rangeFor(doc, href, id) || 0,
            })
        } catch (err) {
            console.warn('read-aloud navigation failed', err)
        }
        // A newer highlight arrived while the section was loading: it owns the paint.
        if (seq !== highlightSeq) return
        const after = displayed(view)
        if (after && after.index === sectionIndex) {
            const range = rangeFor(after.doc, href, id)
            current = { href, id, doc: after.doc, range }
            paint(after.doc, range)
        }
    }

    function clear() {
        unpaint()
        current = null
        forceFollowNext = true
        following = true
    }

    function reset() {
        clear()
        sentencesByHref.clear()
    }

    // Sentences of a section for text-to-speech. sectionIndex < 0 means "the section on screen".
    async function segment(requestId, sectionIndex, lang) {
        const view = getView()
        const reply = payload => window.AndroidBridge?.onReadAloudSegments?.(JSON.stringify({ requestId, ...payload }))
        try {
            if (!view?.book) return reply({ ok: false, error: 'No book open' })
            const entry = displayed(view)
            let index = sectionIndex
            let doc = null
            let onScreen = false
            if (index < 0) {
                if (!entry) return reply({ ok: false, error: 'Nothing on screen' })
                index = entry.index
            }
            if (entry && entry.index === index) {
                doc = entry.doc
                onScreen = true
            } else {
                const section = view.book.sections[index]
                if (!section) return reply({ ok: true, sectionIndex: index, href: '', sentences: [], nextIndex: -1 })
                doc = await section.createDocument()
            }
            const href = view.book.sections[index]?.id || ''
            const language = lang || doc?.documentElement?.lang || view.language?.canonical || undefined
            const sentences = segmentDoc(doc, index, language)
            let firstVisible = 0
            if (onScreen) {
                // Start reading from the first sentence that is on screen.
                const ranges = mapSentences(doc, sentences)
                const visibleIdx = sentences.findIndex(s => {
                    const r = ranges.get(s.id)
                    return r && isVisible(doc, r)
                })
                firstVisible = Math.max(0, visibleIdx)
            }
            reply({
                ok: true,
                sectionIndex: index,
                href,
                sentences,
                firstVisible,
                nextIndex: nextLinearIndex(view, index),
            })
        } catch (err) {
            console.warn('segment failed', err)
            reply({ ok: false, error: String(err?.message || err) })
        }
    }

    // The narration sentence at the top of the page (or under the selection).
    function locate(requestId, href, useSelection) {
        const view = getView()
        const reply = payload => window.AndroidBridge?.onReadAloudLocated?.(JSON.stringify({ requestId, ...payload }))
        try {
            const entry = displayed(view)
            if (!entry) return reply({ ok: false })
            const sectionHref = view.book.sections[entry.index]?.id || ''
            const list = sentencesByHref.get(href || sectionHref) || []
            const ranges = rangesFor(entry.doc, href || sectionHref)
            let target = null
            if (useSelection) {
                const sel = entry.doc.getSelection?.()
                if (sel && sel.rangeCount > 0) {
                    const selRange = sel.getRangeAt(0)
                    target = list.find(s => {
                        const r = ranges.get(s.id)
                        if (!r) return false
                        try {
                            return r.compareBoundaryPoints(Range.END_TO_START, selRange) <= 0 &&
                                r.compareBoundaryPoints(Range.START_TO_END, selRange) >= 0
                        } catch (_) { return false }
                    }) || null
                }
            }
            if (!target) {
                target = list.find(s => {
                    const r = ranges.get(s.id)
                    return r && isVisible(entry.doc, r)
                }) || null
            }
            reply({ ok: !!target, href: href || sectionHref, sectionHref, id: target?.id || '' })
        } catch (err) {
            reply({ ok: false, error: String(err?.message || err) })
        }
    }

    function currentSection() {
        const view = getView()
        const entry = displayed(view)
        if (!entry) return { index: -1, href: '' }
        return { index: entry.index, href: view.book?.sections?.[entry.index]?.id || '' }
    }

    return {
        raSetSentences: setSentences,
        raHighlight: highlight,
        raClear: clear,
        raReset: reset,
        raFollowNext: followNext,
        raSetHighlightColor: setHighlightColor,
        raSegment: segment,
        raLocate: locate,
        raCurrentSection: currentSection,
    }
}
