import '../foliate/view.js'

window.addEventListener('error', event => {
    const msg = event?.message || event?.error?.message || 'Unknown reader script error'
    console.error('Unhandled reader error:', msg, event?.error)
    window.AndroidBridge?.onError?.(msg)
})

window.addEventListener('unhandledrejection', event => {
    const reason = event?.reason
    const msg = reason?.message || String(reason || 'Unhandled reader promise rejection')
    console.error('Unhandled reader rejection:', msg, reason)
    window.AndroidBridge?.onError?.(msg)
})

let activeView = null
let currentSettings = {
    background: '#F4ECD8',
    foreground: '#3B2F23',
    fontSize: 18,
    lineHeight: 1.55,
    fontFamily: 'inherit',
    flow: 'paginated',
    marginPx: 28,
    isDark: false,
}

function buildStylesCss(settings) {
    const linkColor = settings.isDark ? '#8AB4F8' : '#1A629C'
    const fontFamilyRule = settings.fontFamily && settings.fontFamily !== 'inherit'
        ? `font-family: ${settings.fontFamily} !important;`
        : ''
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
        }
        p, li, blockquote, dd, div, span, section, article {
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
    view.renderer.setAttribute('flow', flow)
    view.renderer.setAttribute('animated', 'true')
    view.renderer.setAttribute('gap', '5%')
    view.renderer.setAttribute('margin', `${settings.marginPx ?? 28}px`)
    view.renderer.setAttribute('max-column-count', '1')
    view.renderer.setStyles?.(buildStylesCss(settings))
    document.body.style.backgroundColor = settings.background
}

function flattenToc(tocItems, depth = 0, parentContext = '', out = []) {
    if (!Array.isArray(tocItems)) return out
    for (const item of tocItems) {
        const label = (item.label ?? '').trim()
        const href = item.href ?? ''
        if (href) {
            out.push({
                label: label || 'Section',
                href,
                depth,
                parentContext,
            })
        }
        if (Array.isArray(item.subitems) && item.subitems.length > 0) {
            const nextContext = label || parentContext
            flattenToc(item.subitems, depth + 1, nextContext, out)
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
        if (settingsJson) {
            currentSettings = { ...currentSettings, ...JSON.parse(settingsJson) }
        }
        document.body.style.backgroundColor = currentSettings.background

        if (activeView) {
            try { activeView.close() } catch (_) {}
            activeView.remove()
            activeView = null
        }

        const view = document.createElement('foliate-view')
        activeView = view
        document.body.append(view)

        view.addEventListener('load', ({ detail }) => {
            if (detail?.doc) {
                attachDocumentInteractions(view, detail.doc)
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

        view.book?.transformTarget?.addEventListener('data', ({ detail }) => {
            detail.data = Promise.resolve(detail.data).catch(err => {
                console.warn('Section subresource error', detail.name, err)
                return ''
            })
        })

        applyRendererSettings(view, currentSettings)

        const flatToc = flattenToc(view.book?.toc ?? [])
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
        window.AndroidBridge?.onError?.(err?.message ?? String(err))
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

function nextPage() {
    activeView?.next().catch(err => console.error(err))
}

function prevPage() {
    activeView?.prev().catch(err => console.error(err))
}

function applySettings(settingsJson) {
    try {
        const parsed = JSON.parse(settingsJson)
        currentSettings = { ...currentSettings, ...parsed }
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
    nextPage,
    prevPage,
    applySettings,
}

window.AndroidBridge?.onBridgeInitialized?.()
