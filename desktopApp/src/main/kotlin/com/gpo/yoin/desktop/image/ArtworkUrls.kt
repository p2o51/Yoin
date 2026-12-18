package com.gpo.yoin.desktop.image

/**
 * Apple Music hands out artwork as a URL template — `…/885288403442.jpg/{w}x{h}bb.jpg`, sometimes `{w}x{h}{c}.{f}` —
 * that must be filled with a size (and a crop and a format) before it is a URL. YOI-95: a template reached the cover
 * loader unfilled (another account's cover reference, used as is because it starts with `http`) and every fetch failed
 * with `URISyntaxException: Illegal character … {w}x{h}bb.jpg`. [fill] is applied where Apple Music builds its URLs and
 * again wherever a reference is used as a URL, and the cover loader fills anything left as a last resort.
 */
object ArtworkUrls {
    /** [url] with `{w}` / `{h}` set to [px], `{c}` to `bb` (Apple's default crop) and `{f}` to `jpg`; other URLs as they are. */
    fun fill(url: String, px: Int): String {
        if ('{' !in url) return url
        return url.replace("{w}", "$px").replace("{h}", "$px").replace("{c}", "bb").replace("{f}", "jpg")
    }

    /** [ref] used directly as a URL (a cover from an account other than the one in use): only an http(s) one, filled. */
    fun asUrl(ref: String?, px: Int): String? = ref?.takeIf { it.startsWith("http") }?.let { fill(it, px) }
}
