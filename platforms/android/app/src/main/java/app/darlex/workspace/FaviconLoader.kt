package app.darlex.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Solar 3.2.1 — lightweight, safe favicon / article-thumbnail loader for the Sources card,
 * the Sources sheet and the Daily News cards.
 *
 * Pure policy helpers (host sanitisation, SSRF guard, URL builders, magic-byte sniffing,
 * deterministic monogram + colour, cache keys) have NO Android dependencies so the JVM unit
 * tests can exercise them directly. The Android runtime (OkHttp fetch, LruCache bitmap cache,
 * `cacheDir/favicons/<sha256_host>.img` disk cache, BitmapFactory decode) lives in
 * [FaviconRuntime] and is only touched from the UI.
 */
object FaviconLoader {
    const val MEMORY_CACHE_SIZE = 128
    const val MAX_BYTES = 64 * 1024
    const val MAX_THUMB_BYTES = 256 * 1024
    const val TIMEOUT_MS = 5_000L
    const val ICON_SIZE = 64
    const val DISK_DIR = "favicons"
    const val GOOGLE_ENDPOINT = "https://www.google.com/s2/favicons"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 15; SM-A356B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    /** Hostnames only: dot-separated ASCII labels, no scheme/port/path/credentials. */
    private val HOST_RE = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

    /** Soft, readable badge palette for the deterministic monogram fallback (white text). */
    val MONOGRAM_PALETTE: IntArray = intArrayOf(
        0xFF3B6FD4.toInt(), 0xFF2E9E6B.toInt(), 0xFFD9622B.toInt(), 0xFF7B5BD6.toInt(),
        0xFFC2185B.toInt(), 0xFF0E7C86.toInt(), 0xFF5B6470.toInt(), 0xFFB0442A.toInt()
    )

    // ------------------------------------------------------------------ host policy

    /** Lowercases, strips scheme / path / query / port / leading "www.", rejects junk. */
    fun sanitizeHost(input: String?): String {
        var s = (input ?: "").trim().lowercase(Locale.ROOT)
        if (s.isEmpty()) return ""
        if (s.startsWith("https://") || s.startsWith("http://")) {
            s = s.substringAfter("://")
        } else if (s.contains("://")) {
            return ""
        }
        if (s.contains('@') || s.contains(' ') || s.contains('\\') || s.contains('\t')) return ""
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if (s.startsWith("[")) return "" // IPv6 literals are never fetched
        s = s.substringBefore(':')
        s = s.trimEnd('.')
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        if (s.length > 253 || !HOST_RE.matches(s)) return ""
        return s
    }

    /** True for an IPv4 literal such as 127.0.0.1 or 10.0.0.5 (never a valid public host). */
    fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } && p.toInt() in 0..255 }
    }

    /**
     * Public-internet host check (SSRF guard): rejects IP literals, localhost, LAN-only
     * suffixes and single-label names. Only real dotted domain names pass.
     */
    fun isSafeHost(host: String?): Boolean {
        val h = (host ?: "").trim().lowercase(Locale.ROOT)
        if (h.isEmpty() || h.length > 253) return false
        if (h.contains(':') || isIpv4Literal(h)) return false
        if (!HOST_RE.matches(h)) return false
        val labels = h.split('.')
        val tld = labels.last()
        if (tld.length < 2 || tld.all { it.isDigit() }) return false
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
            h.endsWith(".internal") || h.endsWith(".lan") || h.endsWith(".home.arpa") ||
            h.endsWith(".test") || h.endsWith(".example") || h.endsWith(".invalid")
        ) return false
        return true
    }

    // ------------------------------------------------------------------ URL builders

    /** https://www.google.com/s2/favicons?domain=<host>&sz=64 — null when the host is unsafe. */
    fun buildGoogleUrl(hostInput: String?): String? {
        val h = sanitizeHost(hostInput)
        if (!isSafeHost(h)) return null
        return "$GOOGLE_ENDPOINT?domain=$h&sz=$ICON_SIZE"
    }

    /** https://<host>/favicon.ico fallback — null when the host is unsafe. */
    fun buildDirectUrl(hostInput: String?): String? {
        val h = sanitizeHost(hostInput)
        if (!isSafeHost(h)) return null
        return "https://$h/favicon.ico"
    }

    /** Ordered candidates: Google S2 first, then the site's own /favicon.ico. */
    fun candidates(hostInput: String?): List<String> {
        val out = ArrayList<String>(2)
        buildGoogleUrl(hostInput)?.let { out.add(it) }
        buildDirectUrl(hostInput)?.let { if (!out.contains(it)) out.add(it) }
        return out
    }

    /** Strict https-only URL guard: no credentials, no odd ports, public host only. */
    fun isSafeUrl(url: String?): Boolean {
        val u = (url ?: "").trim()
        if (!u.startsWith("https://", ignoreCase = true)) return false
        if (u.any { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) return false
        val rest = u.substringAfter("://")
        if (rest.isEmpty() || rest.contains('@') || rest.contains('\\')) return false
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty()) return false
        val host: String
        val port: String
        if (authority.contains(':')) {
            host = authority.substringBefore(':')
            port = authority.substringAfter(':')
            if (port != "443") return false
        } else {
            host = authority
            port = ""
        }
        if (host.startsWith("[") || port.startsWith("[")) return false
        return isSafeHost(host.lowercase(Locale.ROOT))
    }

    // ------------------------------------------------------------------ image sniffing

    /** Real raster magic-byte check: PNG / ICO / JPEG / WebP / GIF only (no HTML, no SVG). */
    fun isAllowedImage(bytes: ByteArray?): Boolean {
        if (bytes == null) return false
        val b = bytes
        if (b.size < 8) return false
        fun at(i: Int) = b[i].toInt() and 0xFF
        // PNG
        if (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 && at(4) == 0x0D && at(5) == 0x0A && at(6) == 0x1A && at(7) == 0x0A) return true
        // JPEG
        if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return true
        // GIF
        if (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x38 && (at(4) == 0x37 || at(4) == 0x39) && at(5) == 0x61) return true
        // WebP: RIFF....WEBP
        if (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 && at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50) return true
        // ICO: 00 00 01 00 + at least one image
        if (at(0) == 0x00 && at(1) == 0x00 && at(2) == 0x01 && at(3) == 0x00 && b.size >= 6) return true
        return false
    }

    // ------------------------------------------------------------------ monogram fallback

    private fun labelHost(domain: String?): String {
        val h = sanitizeHost(domain)
        if (h.isNotEmpty()) return h
        return (domain ?: "").trim().lowercase(Locale.ROOT).removePrefix("www.")
    }

    /** Deterministic single-letter badge text, e.g. google.com -> G, bbc.com -> B. */
    fun monogram(domain: String?): String {
        val key = labelHost(domain)
        val ch = key.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        return (ch?.uppercaseChar()?.toString()) ?: "W"
    }

    /** Deterministic palette index from the domain (stable across processes). */
    fun monogramColor(domain: String?): Int {
        val key = labelHost(domain).ifEmpty { "web" }
        val idx = ((key.hashCode() and 0x7FFFFFFF) % MONOGRAM_PALETTE.size)
        return MONOGRAM_PALETTE[idx]
    }

    // ------------------------------------------------------------------ cache keys

    private fun sha256Hex(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val out = md.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(out.size * 2)
        for (b in out) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    /** 64-char lowercase hex SHA-256 of the sanitized host — the memory + disk cache key. */
    fun cacheKey(hostInput: String?): String = sha256Hex(sanitizeHost(hostInput))

    /** Disk cache file name for a favicon: `<sha256_host>.img`. */
    fun cacheFileName(hostInput: String?): String = cacheKey(hostInput) + ".img"

    /** Separate 64-char key for a remote article thumbnail URL. */
    fun thumbKey(url: String?): String = sha256Hex("thumb:" + (url ?: "").trim())

    /** Disk cache file name for an article thumbnail: `t_<sha256_url>.img`. */
    fun thumbFileName(url: String?): String = "t_" + thumbKey(url) + ".img"

    // ------------------------------------------------------------------ Android runtime

    /** Decodes a cached favicon for [domain] (memory -> disk -> network), or null for the monogram. */
    fun load(ctx: Context, domain: String?): Bitmap? = try {
        FaviconRuntime.loadFavicon(ctx.applicationContext, domain)
    } catch (_: Throwable) { null }

    /** Decodes a cached article thumbnail for [url] (https only), or null when unavailable. */
    fun loadThumb(ctx: Context, url: String?): Bitmap? = try {
        FaviconRuntime.loadThumb(ctx.applicationContext, url)
    } catch (_: Throwable) { null }

    private object FaviconRuntime {
        private val mem: LruCache<String, Bitmap> by lazy { LruCache<String, Bitmap>(MEMORY_CACHE_SIZE) }
        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
        private val misses: MutableSet<String> = Collections.synchronizedSet(HashSet())

        private fun dir(ctx: Context): File = File(ctx.cacheDir, DISK_DIR).apply { try { mkdirs() } catch (_: Throwable) {} }

        fun loadFavicon(ctx: Context, domain: String?): Bitmap? {
            val host = sanitizeHost(domain)
            if (!isSafeHost(host)) return null
            val key = cacheKey(host)
            mem.get(key)?.let { return it }
            val file = File(dir(ctx), cacheFileName(host))
            readCached(file, MAX_BYTES)?.let { bmp -> mem.put(key, bmp); return bmp }
            if (misses.contains(key)) return null
            for (url in candidates(host)) {
                val bytes = fetchBytes(url, MAX_BYTES) ?: continue
                val bmp = decode(bytes) ?: continue
                writeCached(file, bytes)
                mem.put(key, bmp)
                return bmp
            }
            misses.add(key)
            return null
        }

        fun loadThumb(ctx: Context, url: String?): Bitmap? {
            val u = (url ?: "").trim()
            if (!isSafeUrl(u)) return null
            val key = thumbKey(u)
            mem.get(key)?.let { return it }
            val file = File(dir(ctx), thumbFileName(u))
            readCached(file, MAX_THUMB_BYTES)?.let { bmp -> mem.put(key, bmp); return bmp }
            if (misses.contains(key)) return null
            val bytes = fetchBytes(u, MAX_THUMB_BYTES)
            if (bytes != null) {
                val bmp = decode(bytes)
                if (bmp != null) {
                    writeCached(file, bytes)
                    mem.put(key, bmp)
                    return bmp
                }
            }
            misses.add(key)
            return null
        }

        private fun decode(bytes: ByteArray): Bitmap? = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) { null }

        private fun readCached(file: File, max: Int): Bitmap? {
            if (!file.isFile) return null
            try {
                if (file.length() > max) { file.delete(); return null }
                val bytes = file.readBytes()
                if (bytes.size <= max && isAllowedImage(bytes)) return decode(bytes)
            } catch (_: Throwable) {}
            try { file.delete() } catch (_: Throwable) {}
            return null
        }

        private fun writeCached(file: File, bytes: ByteArray) {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            } catch (_: Throwable) {
                try { file.writeBytes(bytes) } catch (_: Throwable) {}
            }
        }

        private fun fetchBytes(url: String, maxBytes: Int): ByteArray? {
            if (!isSafeUrl(url)) return null
            try {
                val host = URI(url).host?.lowercase(Locale.ROOT) ?: return null
                val addrs = InetAddress.getAllByName(host)
                if (addrs.isEmpty() || addrs.any { !isPublicAddress(it) }) return null
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept", "image/png,image/*;q=0.9,*/*;q=0.5")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    val body = resp.body ?: return null
                    val declared = body.contentLength()
                    if (declared > maxBytes) return null
                    val src = body.byteStream()
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buf, 0, n)
                    }
                    val bytes = out.toByteArray()
                    return if (isAllowedImage(bytes)) bytes else null
                }
            } catch (_: Throwable) {
                return null
            }
        }

        /** Runtime SSRF re-check after DNS: loopback / link-local / private / CGNAT / ULA rejected. */
        private fun isPublicAddress(a: InetAddress): Boolean {
            try {
                if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress ||
                    a.isSiteLocalAddress || a.isMulticastAddress) return false
                val b = a.address
                if (b.size == 4) {
                    val u0 = b[0].toInt() and 0xFF
                    val u1 = b[1].toInt() and 0xFF
                    if (u0 == 0 || u0 == 10 || u0 == 127) return false
                    if (u0 == 192 && u1 == 168) return false
                    if (u0 == 169 && u1 == 254) return false
                    if (u0 == 172 && u1 in 16..31) return false
                    if (u0 == 100 && u1 in 64..127) return false
                    if (u0 >= 224) return false
                } else if (b.size == 16) {
                    val u0 = b[0].toInt() and 0xFF
                    if ((u0 and 0xFE) == 0xFC) return false
                }
                return true
            } catch (_: Throwable) {
                return false
            }
        }
    }
}
