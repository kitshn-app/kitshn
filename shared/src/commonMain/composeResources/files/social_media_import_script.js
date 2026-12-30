// Collects the raw data of a social media post page for kitshn (see SocialMediaPageSnapshot.kt).
// Deliberately dumb: all platform-specific parsing happens in Kotlin (SocialMediaExtractor.kt),
// where it can be unit-tested and doesn't need to be kept in sync with this file.
(() => {
    const MAX_SCRIPT_CHARS = 2000000
    const MAX_TOTAL_CHARS = 6000000

    // embedded JSON that holds post data (Instagram, TikTok); everything else is skipped to keep
    // the snapshot small
    const DATA_SCRIPT_IDS = [ "__UNIVERSAL_DATA_FOR_REHYDRATION__", "SIGI_STATE" ]
    const DATA_SCRIPT_KEYWORDS = [ "xig_polaris_media", "xdt_api__v1__media", "comments_connection", "__DEFAULT_SCOPE__", "ItemModule" ]

    const meta = {}
    document.querySelectorAll("meta[content]").forEach((m) => {
        const key = m.getAttribute("property") || m.getAttribute("name")
        if(key && !(key in meta)) meta[key] = m.getAttribute("content")
    })

    const jsonLd = []
    document.querySelectorAll("script[type='application/ld+json']").forEach((s) => {
        const text = s.textContent
        if(text && text.length <= MAX_SCRIPT_CHARS) jsonLd.push(text)
    })

    let totalChars = 0
    const dataScripts = []
    document.querySelectorAll("script[type='application/json']").forEach((s) => {
        const text = s.textContent
        if(!text || text.length > MAX_SCRIPT_CHARS || totalChars + text.length > MAX_TOTAL_CHARS) return
        if(!DATA_SCRIPT_IDS.includes(s.id) && !DATA_SCRIPT_KEYWORDS.some((k) => text.includes(k))) return

        dataScripts.push(text)
        totalChars += text.length
    })

    const globals = {}
    try {
        // YouTube keeps the video details in a global variable instead of a JSON script
        const videoDetails = window.ytInitialPlayerResponse && window.ytInitialPlayerResponse.videoDetails
        if(videoDetails) globals.youtubeVideoDetails = JSON.stringify(videoDetails)
    } catch(e) {
        console.error(e)
    }

    const snapshot = {
        url: window.location.href,
        title: document.title,
        meta: meta,
        jsonLd: jsonLd,
        dataScripts: dataScripts,
        globals: globals
    }

    // WKWebView can't hand objects back as JSON, so it gets a string (see SocialMediaPageSnapshot.kt)
    if(/kitshnWebKit/.test(navigator.userAgent)) return JSON.stringify(snapshot)
    return snapshot
})();
