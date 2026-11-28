import '../foliate/view.js'

// AudioRead Foliate-js WebView Bridge

function isBenignReaderError(msg) {
    if (!msg) return false
    const lower = String(msg).toLowerCase()
    return lower.includes('resizeobserver loop') ||
        lower.includes('resizeobserver loop limit exceeded')
}

window.addEventListener('error', event => {
    const msg = event?.message || event?.error?.message || 'Unknown reader script error'
    if (isBenignReaderError(msg)) {
        console.debug('Ignored benign ResizeObserver warning:', msg)
        return
    }
    console.error('Unhandled reader error:', msg, event?.error)
    window.AndroidBridge?.onError?.(msg)
})

window.addEventListener('unhandledrejection', event => {
    const reason = event?.reason
    const msg = reason?.message || String(reason || 'Unhandled reader promise rejection')
    if (isBenignReaderError(msg)) {
        console.debug('Ignored benign ResizeObserver rejection:', msg)
        return
    }
    console.error('Unhandled reader rejection:', msg, reason)
    window.AndroidBridge?.onError?.(msg)
})

let activeView = null
let autoScrollRafId = null
let autoScrollLastTs = 0
let autoScrollPxPerSec = 0
let autoScrollCarry = 0
let lastPageFlipAnimTs = 0
let activeFlipAnimation = null

let currentSettings = {
    background: '#F4ECD8',
    foreground: '#3B2F23',
    fontSize: 18,
    lineHeight: 1.55,
    fontFamily: 'inherit',
    flow: 'paginated',
    marginPx: 28,
    isDark: false,
    paragraphSpacingEm: 0.65,
    textAlign: 'initial',
    hyphenation: true,
    pageAnimation: 'page_flip',
}

function buildStylesCss(settings) {
    const linkColor = settings.isDark ? '#8AB4F8' : '#1A629C'
    const fontFamilyRule = settings.fontFamily && settings.fontFamily !== 'inherit'
        ? `font-family: ${settings.fontFamily} !important;`
        : ''
    const alignRule = settings.textAlign && settings.textAlign !== 'initial'
        ? `text-align: ${settings.textAlign} !important;`
        : ''
    const hyphenRule = settings.hyphenation === false
        ? 'hyphens: none !important; -webkit-hyphens: none !important;'
        : 'hyphens: auto !important; -webkit-hyphens: auto !important;'
    const paragraphSpacing = typeof settings.paragraphSpacingEm === 'number'
        ? settings.paragraphSpacingEm
        : 0.65
    const isDark = Boolean(settings.isDark)
    return `
        @namespace epub "http://www.idpf.org/2007/ops";
        html {
            color-scheme: ${isDark ? 'dark' : 'light'};
            background-color: ${settings.background} !important;
            color: ${settings.foreground} !important;
            font-size: ${settings.fontSize}px !important;
            ${fontFamilyRule}
        }
        body {
            background-color: ${settings.background} !important;
            color: ${settings.foreground} !important;
            font-size: ${settings.fontSize}px !important;
            line-height: ${settings.lineHeight} !important;
            ${fontFamilyRule}
            ${alignRule}
        }
        p, li, blockquote, dd {
            color: inherit !important;
            line-height: ${settings.lineHeight} !important;
            ${fontFamilyRule}
            ${alignRule}
            ${hyphenRule}
        }
        p {
            margin-bottom: ${paragraphSpacing}em !important;
        }
        div, span, section, article {
            color: inherit !important;
            line-height: ${settings.lineHeight} !important;
            ${fontFamilyRule}
        }
        h1, h2, h3, h4, h5, h6 {
            color: inherit !important;
            ${fontFamilyRule}
        }
        a:link, a:visited {
            color: ${linkColor} !important;
        }
        img, svg {
            max-width: 100% !important;
            height: auto;
        }
        pre {
            white-space: pre-wrap !important;
        }
        aside[epub|type~="endnote"],
        aside[epub|type~="footnote"],
        aside[epub|type~="note"],
        aside[epub|type~="rearnote"] {
            display: none;
        }
    `
}

function applyRendererSettings(view, settings) {
    if (!view || !view.renderer) return
    const flow = settings.flow === 'scrolled' ? 'scrolled' : 'paginated'
    const pageAnim = settings.pageAnimation || 'page_flip'
    view.renderer.setAttribute('flow', flow)
    if (pageAnim === 'slide' && flow === 'paginated') {
        view.renderer.setAttribute('animated', 'true')
    } else {
        view.renderer.removeAttribute('animated')
    }
    view.renderer.setAttribute('gap', '5%')
    view.renderer.setAttribute('margin', `${settings.marginPx ?? 28}px`)
    view.renderer.setAttribute('max-column-count', '1')
    view.renderer.setStyles?.(buildStylesCss(settings))
    document.body.style.backgroundColor = settings.background
}

function playPageTurnAnimation(direction = 1) {
    if (currentSettings.flow === 'scrolled') return
    const mode = currentSettings.pageAnimation || 'page_flip'
    if (mode === 'none' || mode === 'slide') return

    const now = performance.now()
    if (now - lastPageFlipAnimTs < 140) return
    lastPageFlipAnimTs = now

    const overlay = document.getElementById('page-flip-overlay')
    const leaf = document.getElementById('page-flip-leaf')
    if (!overlay || !leaf || typeof leaf.animate !== 'function') return

    if (activeFlipAnimation) {
        try { activeFlipAnimation.cancel() } catch (_) {}
        activeFlipAnimation = null
    }

    const bg = currentSettings.background || '#FAF8F5'
    overlay.style.opacity = '1'

    if (mode === 'fade') {
        leaf.style.transformOrigin = '50% 50%'
        leaf.style.transform = 'none'
        leaf.style.background = bg
        activeFlipAnimation = leaf.animate(
            [
                { opacity: 0.48 },
                { opacity: 0 },
            ],
            { duration: 190, easing: 'ease-out', fill: 'forwards' }
        )
    } else {
        const isNext = direction >= 0
        leaf.style.transformOrigin = isNext ? '0% 50%' : '100% 50%'
        const shadowDir = isNext ? 'to right' : 'to left'
        leaf.style.background = `linear-gradient(${shadowDir}, rgba(0,0,0,0.22) 0%, ${bg} 18%, ${bg} 92%, rgba(0,0,0,0.12) 100%)`
        const midAngle = isNext ? -64 : 64
        const endAngle = isNext ? -92 : 92
        activeFlipAnimation = leaf.animate(
            [
                { transform: 'rotateY(0deg) scale(1)', opacity: 0.88 },
                { transform: `rotateY(${midAngle}deg) scale(0.985)`, opacity: 0.62, offset: 0.55 },
                { transform: `rotateY(${endAngle}deg) scale(0.97)`, opacity: 0 },
            ],
            { duration: 260, easing: 'cubic-bezier(0.22, 0.85, 0.32, 1)', fill: 'forwards' }
        )
    }

    activeFlipAnimation.onfinish = () => {
        overlay.style.opacity = '0'
        activeFlipAnimation = null
    }
    activeFlipAnimation.oncancel = () => {
        overlay.style.opacity = '0'
        activeFlipAnimation = null
    }
}

function isFootnoteAnchor(a, href) {
    if (!a || !href) return false
    const rawTypes = a.getAttributeNS?.('http://www.idpf.org/2007/ops', 'type') || ''
    const types = new Set(rawTypes.toLowerCase().split(/\s+/).filter(Boolean))
    const roles = new Set((a.getAttribute?.('role') || '').toLowerCase().split(/\s+/).filter(Boolean))

    if (types.has('backlink') || roles.has('doc-backlink')) return false
    if (types.has('noteref') || types.has('biblioref') || types.has('glossref')) return true
    if (roles.has('doc-noteref') || roles.has('doc-biblioref') || roles.has('doc-glossref')) return true

    const label = (a.textContent || '').trim()
    const compactMarker = /^(?:\[\s*\d{1,3}\s*\]|\(\s*\d{1,3}\s*\)|[*†‡§]+|\d{1,3}[.)]?)$/.test(label)
    let isSuper = Boolean(a.matches?.('sup') || a.closest?.('sup') || a.querySelector?.('sup'))
    if (!isSuper) {
        try {
            const va = a.ownerDocument?.defaultView?.getComputedStyle?.(a)?.verticalAlign
            isSuper = va === 'super' || va === 'top' || va === 'text-top'
        } catch (_) {}
    }

    if (isSuper && label.length > 0 && label.length <= 16) return true
    if (compactMarker && href.includes('#')) return true

    const lowerHref = href.toLowerCase()
    const hasNoteFrag = /#(fn|fnref|note|footnote|endnote|bib|gloss|ref)[_-]?\d*/i.test(lowerHref)
    return hasNoteFrag && label.length > 0 && label.length <= 24
}

async function resolveAndSendFootnote(view, a, href) {
    try {
        const resolved = await view.resolveNavigation(href)
        if (!resolved || typeof resolved.index !== 'number') {
            await view.goTo(href)
            return
        }
        const section = view.book?.sections?.[resolved.index]
        const doc = await section?.createDocument?.()
        if (!doc) {
            await view.goTo(href)
            return
        }

        let el = typeof resolved.anchor === 'function' ? resolved.anchor(doc) : null
        if (el && el.nodeType === 3) el = el.parentElement
        if (el) {
            const inlineSel = 'a, span, sup, sub, em, strong, i, b, small, big'
            const orig = el
            while (el.matches?.(inlineSel)) {
                const p = el.parentElement
                if (!p) break
                el = p
            }
            if (el === doc.body && orig.nextElementSibling && !orig.nextElementSibling.matches?.(inlineSel)) {
                el = orig.nextElementSibling
            }
        }

        let text = ''
        if (el && el !== doc.body) {
            const clone = el.cloneNode(true)
            clone.querySelectorAll?.(
                'a[role="doc-backlink"], a[epub\\:type~="backlink"], a.footnote-backref, a.backlink, a.nounderline'
            ).forEach(b => b.remove())
            text = (clone.innerText || clone.textContent || '')
                .replace(/[↩↑]+/g, '')
                .replace(/\s+/g, ' ')
                .trim()
        }

        const rawLabel = (a.textContent || '').trim().replace(/^[\[\(]|[\]\)]$/g, '')
        if (text.length > 0 && window.AndroidBridge?.onFootnoteClicked) {
            window.AndroidBridge.onFootnoteClicked(JSON.stringify({
                label: rawLabel || 'Note',
                text: text.slice(0, 2400),
                href,
            }))
        } else {
            await view.goTo(href)
        }
    } catch (fnErr) {
        console.warn('Inline footnote fallback to goTo:', fnErr)
        try { await view.goTo(href) } catch (_) {}
    }
}

function extractLocalizedText(val) {
    if (!val) return ''
    if (typeof val === 'string') return val.trim()
    if (Array.isArray(val)) {
        return val.map(v => extractLocalizedText(v)).filter(Boolean).join(', ')
    }
    if (typeof val === 'object') {
        if (val.name) return extractLocalizedText(val.name)
        const first = Object.values(val).find(v => typeof v === 'string' && v.trim())
        if (first) return String(first).trim()
    }
    return String(val).trim()
}

function flattenToc(view, tocItems, depth = 0, parentContext = '', sectionFractions = [], out = []) {
    if (!Array.isArray(tocItems)) return out
    for (const item of tocItems) {
        const label = (item.label ?? '').trim()
        const href = item.href ?? ''
        if (href) {
            let sectionFraction = -1
            try {
                const resolved = view?.resolveNavigation?.(href)
                if (resolved && typeof resolved.index === 'number' && Array.isArray(sectionFractions)) {
                    const frac = sectionFractions[resolved.index]
                    if (typeof frac === 'number' && Number.isFinite(frac)) {
                        sectionFraction = Math.max(0, Math.min(1, frac))
                    }
                }
            } catch (_) {}
            out.push({
                label: label || 'Section',
                href,
                depth,
                parentContext,
                sectionFraction,
            })
        }
        if (Array.isArray(item.subitems) && item.subitems.length > 0) {
            const nextContext = label || parentContext
            flattenToc(view, item.subitems, depth + 1, nextContext, sectionFractions, out)
        }
    }
    return out
}

function attachDocumentInteractions(view, doc) {
    if (!doc || doc.__audioReadBound) return
    doc.__audioReadBound = true

    let downX = 0
    let downY = 0
    let downTime = 0

    doc.addEventListener('pointerdown', e => {
        downX = e.screenX
        downY = e.screenY
        downTime = e.timeStamp
    }, { passive: true })

    doc.addEventListener('click', e => {
        if (e.target?.closest?.('a[href]')) return
        const sel = doc.getSelection?.()
        if (sel && !sel.isCollapsed && sel.toString().trim().length > 0) return

        const dist = Math.hypot(e.screenX - downX, e.screenY - downY)
        if (dist > 18 || (e.timeStamp - downTime) > 500) return

        const isScrolled = currentSettings.flow === 'scrolled'
        if (isScrolled) {
            window.AndroidBridge?.onCenterTap?.()
            return
        }

        const frameRect = doc.defaultView?.frameElement?.getBoundingClientRect?.()
        const viewportX = frameRect ? (frameRect.left + e.clientX) : e.clientX
        const width = window.innerWidth || document.documentElement.clientWidth || 1
        const ratio = viewportX / width

        if (ratio < 0.22) {
            view.goLeft().catch(err => console.error(err))
        } else if (ratio > 0.78) {
            view.goRight().catch(err => console.error(err))
        } else {
            window.AndroidBridge?.onCenterTap?.()
        }
    }, false)
}

async function openBook(epubUrl, lastCfi, settingsJson) {
    try {
        stopAutoScroll()
        if (settingsJson) {
            currentSettings = { ...currentSettings, ...JSON.parse(settingsJson) }
        }
        document.body.style.backgroundColor = currentSettings.background

        if (activeView) {
            try { activeView.close() } catch (_) {}
            activeView.remove()
            activeView = null
        }

        if (!customElements.get('foliate-view')) {
            await customElements.whenDefined('foliate-view')
        }
        const view = document.createElement('foliate-view')
        activeView = view
        document.body.append(view)

        view.addEventListener('load', ({ detail }) => {
            if (detail?.doc) {
                attachDocumentInteractions(view, detail.doc)
            }
        })

        view.addEventListener('link', e => {
            const detail = e.detail
            if (!detail || !detail.a || !detail.href) return
            if (isFootnoteAnchor(detail.a, detail.href)) {
                e.preventDefault()
                resolveAndSendFootnote(view, detail.a, detail.href)
            }
        })

        view.addEventListener('external-link', e => {
            const href = e?.detail?.href
            if (href && window.AndroidBridge?.onExternalLink) {
                e.preventDefault?.()
                window.AndroidBridge.onExternalLink(String(href))
            }
        })

        view.addEventListener('relocate', ({ detail }) => {
            if (!detail) return
            const payload = {
                cfi: detail.cfi ?? '',
                fraction: typeof detail.fraction === 'number' ? detail.fraction : 0,
                tocHref: detail.tocItem?.href ?? '',
                tocLabel: detail.tocItem?.label ?? '',
                pageCurrent: detail.location?.current ?? 0,
                pageTotal: detail.location?.total ?? 0,
            }
            window.AndroidBridge?.onRelocate?.(JSON.stringify(payload))
        })

        await view.open(epubUrl)

        view.renderer?.addEventListener?.('page-turn', e => {
            playPageTurnAnimation(e.detail?.direction ?? 1)
        })

        view.book?.transformTarget?.addEventListener('data', ({ detail }) => {
            detail.data = Promise.resolve(detail.data).catch(err => {
                console.warn('Section subresource error', detail.name, err)
                return ''
            })
        })

        try {
            const meta = view.book?.metadata ?? {}
            const metaPayload = {
                title: extractLocalizedText(meta.title),
                author: extractLocalizedText(meta.author),
                publisher: extractLocalizedText(meta.publisher),
                language: Array.isArray(meta.language)
                    ? meta.language.map(l => String(l).trim()).filter(Boolean).join(', ')
                    : extractLocalizedText(meta.language),
                published: extractLocalizedText(meta.published),
                description: extractLocalizedText(meta.description),
            }
            window.AndroidBridge?.onBookMetadata?.(JSON.stringify(metaPayload))
        } catch (metaErr) {
            console.warn('Metadata extraction warning', metaErr)
        }

        applyRendererSettings(view, currentSettings)

        const sectionFractions = typeof view.getSectionFractions === 'function'
            ? view.getSectionFractions()
            : []
        const flatToc = flattenToc(view, view.book?.toc ?? [], 0, '', sectionFractions, [])
        window.AndroidBridge?.onTocLoaded?.(JSON.stringify(flatToc))

        const targetCfi = lastCfi && lastCfi.trim().length > 0 ? lastCfi.trim() : null
        await view.init({
            lastLocation: targetCfi,
            showTextStart: !targetCfi,
        })

        await new Promise(resolve => requestAnimationFrame(resolve))
        if (view.renderer && (!view.renderer.size || !Number.isFinite(view.renderer.pages) || view.renderer.pages <= 0)) {
            console.warn('Triggering post-init renderer layout recovery', view.renderer.size, view.renderer.pages)
            view.renderer.render?.()
        }
        console.log(`Reader ready viewport=${window.innerWidth}x${window.innerHeight} pages=${view.renderer?.pages}`)

        window.AndroidBridge?.onBookReady?.()
    } catch (err) {
        console.error('openBook failed', err)
        const msg = err?.message ?? String(err)
        if (window.AndroidBridge?.onLoadError) {
            window.AndroidBridge.onLoadError(msg)
        } else {
            window.AndroidBridge?.onError?.(msg)
        }
    }
}

async function goTo(target) {
    if (!activeView || !target) return
    try {
        await activeView.goTo(target)
    } catch (err) {
        console.error('goTo failed', target, err)
        window.AndroidBridge?.onError?.(`Could not jump to section: ${err?.message ?? err}`)
    }
}

async function goToFraction(fraction) {
    if (!activeView) return
    try {
        const clamped = Math.max(0, Math.min(1, Number(fraction) || 0))
        await activeView.goToFraction(clamped)
    } catch (err) {
        console.error('goToFraction failed', fraction, err)
    }
}

async function prevSection() {
    if (!activeView?.renderer?.prevSection) return
    try {
        await activeView.renderer.prevSection()
    } catch (err) {
        console.error('prevSection failed', err)
    }
}

async function nextSection() {
    if (!activeView?.renderer?.nextSection) return
    try {
        await activeView.renderer.nextSection()
    } catch (err) {
        console.error('nextSection failed', err)
    }
}

function nextPage() {
    activeView?.next().catch(err => console.error(err))
}

function prevPage() {
    activeView?.prev().catch(err => console.error(err))
}

function autoScrollTick(ts) {
    if (autoScrollRafId == null) return
    if (!activeView?.renderer?.scrollStep) {
        stopAutoScroll(true)
        return
    }
    if (autoScrollLastTs === 0) {
        autoScrollLastTs = ts
    }
    const dt = Math.min(0.1, Math.max(0, (ts - autoScrollLastTs) / 1000))
    autoScrollLastTs = ts
    autoScrollCarry += autoScrollPxPerSec * dt
    const wholePx = Math.floor(autoScrollCarry)
    if (wholePx >= 1) {
        autoScrollCarry -= wholePx
        const continued = activeView.renderer.scrollStep(wholePx)
        if (continued === false) {
            stopAutoScroll(true)
            return
        }
    }
    autoScrollRafId = requestAnimationFrame(autoScrollTick)
}

function startAutoScroll(pxPerSec) {
    autoScrollPxPerSec = Math.max(10, Math.min(200, Number(pxPerSec) || 45))
    autoScrollCarry = 0
    autoScrollLastTs = 0
    if (autoScrollRafId != null) {
        cancelAnimationFrame(autoScrollRafId)
    }
    autoScrollRafId = requestAnimationFrame(autoScrollTick)
}

function stopAutoScroll(notifyHost = false) {
    if (autoScrollRafId != null) {
        cancelAnimationFrame(autoScrollRafId)
        autoScrollRafId = null
    }
    autoScrollLastTs = 0
    autoScrollCarry = 0
    if (notifyHost) {
        window.AndroidBridge?.onAutoScrollStopped?.()
    }
}

function applySettings(settingsJson) {
    try {
        const parsed = JSON.parse(settingsJson)
        currentSettings = { ...currentSettings, ...parsed }
        if (currentSettings.flow !== 'scrolled' && autoScrollRafId != null) {
            stopAutoScroll(true)
        }
        if (activeView) {
            applyRendererSettings(activeView, currentSettings)
        } else {
            document.body.style.backgroundColor = currentSettings.background
        }
    } catch (err) {
        console.error('applySettings failed', err)
    }
}

window.AudioReadHost = {
    openBook,
    goTo,
    goToFraction,
    prevSection,
    nextSection,
    nextPage,
    prevPage,
    startAutoScroll,
    stopAutoScroll,
    applySettings,
}

window.AndroidBridge?.onBridgeInitialized?.()
