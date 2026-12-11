package com.qcenaman.nassavergo.core

import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** The parts of talking to NasSaver that need no Android: addresses, paths and file names. */
object Go {
    const val DEFAULT_PORT = 8080

    /** The TV at home first, then over Tailscale (by its full name: phones don't resolve the short one). */
    val DEFAULT_ADDRESSES = listOf("http://192.168.1.108:8080", "http://afonsinho-tv.tail90c428.ts.net:8080")

    private val STAR = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
    private val PLAIN = Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private const val BAD_CHARS = "/\\:*?\"<>|"
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private const val MAX_TRIES = 999

    /** "afonsinho-tv" or " http://192.168.1.108:8080/ " becomes "http://afonsinho-tv:8080"; null when it is not a server address. */
    fun normalize(address: String): String? {
        val a = address.trim().trimEnd('/').let { if (it.contains("://")) it else "http://$it" }
        val uri = runCatching { URI(a) }.getOrNull() ?: return null
        val host = uri.host
        if (uri.scheme !in setOf("http", "https") || host.isNullOrEmpty()) return null
        if (!uri.rawPath.isNullOrEmpty() || uri.rawQuery != null || uri.rawUserInfo != null) return null
        val port = when {
            uri.port != -1 -> ":${uri.port}"
            uri.scheme == "http" -> ":$DEFAULT_PORT"
            else -> ""
        }
        return "${uri.scheme}://$host$port"
    }

    fun basicAuth(user: String, password: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))

    /** A path as the web page shows it ("/USB drive/a b.mp4") as it goes in a URL ("/USB%20drive/a%20b.mp4"). */
    fun encodePath(path: String): String = path.split('/').joinToString("/") { segment ->
        buildString {
            for (b in segment.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                if (c < 128 && c.toChar() in UNRESERVED) append(c.toChar()) else append('%').append("%02X".format(c))
            }
        }
    }

    fun davUrl(base: String, path: String) = base + "/dav" + encodePath(path)

    fun join(dir: String, name: String) = if (dir == "/") "/$name" else "$dir/$name"

    fun parent(path: String) = path.substringBeforeLast('/', "").ifEmpty { "/" }

    /** A name every drive accepts: characters FAT and exFAT refuse become "_". */
    fun safeName(name: String): String =
        name.map { if (it.code < 32 || it in BAD_CHARS) '_' else it }.joinToString("").trim().ifEmpty { "file" }

    /** [name], or "name (2).ext", "name (3).ext" and so on: the first one [taken] says is free, so nothing is replaced. */
    fun freeName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        return (2..MAX_TRIES).asSequence().map { "$base ($it)$ext" }.firstOrNull { !taken(it) }
            ?: "$base (${System.currentTimeMillis()})$ext"
    }

    /** The name a download gets: from Content-Disposition (NasSaver sends filename*=UTF-8''…), else from the URL. */
    fun downloadName(contentDisposition: String?, url: String): String {
        val star = contentDisposition?.let { STAR.find(it)?.groupValues?.get(1) }
        val plain = contentDisposition?.let { PLAIN.find(it)?.groupValues?.get(1) }
        val raw = star?.let(::decode) ?: plain ?: decode(url.substringBefore('?').substringAfterLast('/'))
        return safeName(raw)
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
