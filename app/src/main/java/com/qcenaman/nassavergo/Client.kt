package com.qcenaman.nassavergo

import com.qcenaman.nassavergo.core.Go
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Talks to NasSaver over HTTP with a login, at whichever of its [addresses] answers. */
class Client(private val addresses: List<String>, private val auth: String) {
    class Folder(val name: String, val path: String)

    /** The first address that answers now. */
    fun base(): String = addresses.distinct().firstOrNull(::answers)
        ?: throw IOException("NasSaver doesn't answer at " + addresses.distinct().joinToString(" or "))

    /** True when NasSaver itself answers at [base] (it says "ok" on /health). */
    fun answers(base: String): Boolean = runCatching {
        val c = open("$base/health", "GET", HEALTH_TIMEOUT_MS)
        try {
            c.responseCode == HttpURLConnection.HTTP_OK && c.inputStream.bufferedReader().readText().trim() == "ok"
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    /** True when NasSaver takes the login, false when it refuses it. */
    fun loginWorks(base: String): Boolean {
        val c = open("$base/api/list?path=%2F", "GET")
        try {
            return when (c.responseCode) {
                HttpURLConnection.HTTP_OK -> true
                HttpURLConnection.HTTP_UNAUTHORIZED -> false
                else -> throw IOException(error(c))
            }
        } finally {
            c.disconnect()
        }
    }

    /** The folders in [path], or the drives at "/". */
    fun folders(base: String, path: String): List<Folder> {
        val json = JSONObject(text(open("$base/api/list?path=" + URLEncoder.encode(path, "UTF-8"), "GET")))
        val dir = json.optString("path", path)
        val entries = json.getJSONArray("entries")
        return (0 until entries.length()).map { entries.getJSONObject(it) }
            .filter { it.optBoolean("dir") }
            .map { Folder(it.getString("name"), Go.join(dir, it.getString("name"))) }
    }

    /** True when a file or folder is at [path] already. */
    fun exists(base: String, path: String): Boolean {
        val c = open(Go.davUrl(base, path), "HEAD")
        try {
            return when (c.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> false
                in OK_OR_REDIRECT -> true // a folder answers with a redirect to the web page
                else -> throw IOException(error(c))
            }
        } finally {
            c.disconnect()
        }
    }

    /** Sends [input] to [path]; [progress] hears how many bytes went so far. */
    fun upload(base: String, path: String, input: InputStream, progress: (Long) -> Unit) {
        val c = open(Go.davUrl(base, path), "PUT", UPLOAD_TIMEOUT_MS)
        c.doOutput = true
        // Chunked: some apps report a wrong size for what they share.
        c.setChunkedStreamingMode(CHUNK)
        try {
            c.outputStream.use { copy(input, it, progress) }
            if (c.responseCode !in 200..299) throw IOException(error(c))
        } finally {
            c.disconnect()
        }
    }

    /** Wakes the PC NasSaver knows; returns its MAC address. */
    fun wake(base: String): String {
        val c = open("$base/api/wol", "POST")
        c.setRequestProperty("X-NasSaver", "1")
        c.doOutput = true
        c.setFixedLengthStreamingMode(0)
        try {
            c.outputStream.close()
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException(error(c))
            return JSONObject(c.inputStream.bufferedReader().readText()).optString("mac")
        } finally {
            c.disconnect()
        }
    }

    private fun copy(input: InputStream, out: OutputStream, progress: (Long) -> Unit) {
        val buf = ByteArray(CHUNK)
        var sent = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return
            out.write(buf, 0, n)
            sent += n
            progress(sent)
        }
    }

    private fun open(url: String, method: String, timeout: Int = TIMEOUT_MS): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = minOf(timeout, CONNECT_TIMEOUT_MS)
            readTimeout = timeout
            instanceFollowRedirects = false
            setRequestProperty("Authorization", auth)
        }

    private fun text(c: HttpURLConnection): String = try {
        if (c.responseCode !in 200..299) throw IOException(error(c))
        c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }

    private fun error(c: HttpURLConnection): String {
        if (c.responseCode == HttpURLConnection.HTTP_UNAUTHORIZED) return "Wrong username or password"
        val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull()?.trim().orEmpty()
        val said = runCatching { JSONObject(body).optString("error") }.getOrNull()?.ifEmpty { null } ?: body.ifEmpty { null }
        return said ?: "NasSaver answered ${c.responseCode}"
    }

    companion object {
        private const val HEALTH_TIMEOUT_MS = 1500
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val TIMEOUT_MS = 15_000
        private const val UPLOAD_TIMEOUT_MS = 120_000
        private const val CHUNK = 256 * 1024
        private val OK_OR_REDIRECT = 200..399
    }
}
