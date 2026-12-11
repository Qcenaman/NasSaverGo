package com.qcenaman.nassavergo

import com.qcenaman.nassavergo.core.Go
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoTest {
    @Test fun addressesGetSchemeAndPort() {
        assertEquals("http://afonsinho-tv:8080", Go.normalize("afonsinho-tv"))
        assertEquals("http://192.168.1.108:8080", Go.normalize(" http://192.168.1.108:8080/ "))
        assertEquals("http://100.108.148.21:9000", Go.normalize("100.108.148.21:9000"))
        assertEquals("https://nas.example.org", Go.normalize("https://nas.example.org"))
        assertNull(Go.normalize(""))
        assertNull(Go.normalize("ftp://tv"))
        assertNull(Go.normalize("http://tv:8080/dav"))
        assertNull(Go.normalize("http://user:pw@tv:8080"))
    }

    @Test fun basicAuthHeader() = assertEquals("Basic dHY6c2VjcmV0MQ==", Go.basicAuth("tv", "secret1"))

    @Test fun pathsAreEncodedForWebDav() {
        assertEquals("http://tv:8080/dav/USB%20drive/a%20b%26c%C3%A9.mp4", Go.davUrl("http://tv:8080", "/USB drive/a b&cé.mp4"))
        assertEquals("/a/b", Go.join("/a", "b"))
        assertEquals("/b", Go.join("/", "b"))
        assertEquals("/", Go.parent("/USB"))
        assertEquals("/USB", Go.parent("/USB/x"))
    }

    @Test fun namesStayValidAndNeverReplaceAFile() {
        assertEquals("a_b_.txt", Go.safeName("a:b?.txt"))
        assertEquals("file", Go.safeName("  "))
        val taken = setOf("a.mp4", "a (2).mp4", "noext")
        assertEquals("b.mp4", Go.freeName("b.mp4", taken::contains))
        assertEquals("a (3).mp4", Go.freeName("a.mp4", taken::contains))
        assertEquals("noext (2)", Go.freeName("noext", taken::contains))
        assertEquals(".env (2)", Go.freeName(".env", setOf(".env")::contains))
    }

    @Test fun downloadNamesComeFromTheServer() {
        assertEquals("api chat.exe", Go.downloadName("attachment; filename*=UTF-8''api%20chat.exe", "http://tv/dav/x?download=1"))
        assertEquals("a+b.txt", Go.downloadName("attachment; filename*=UTF-8''a+b.txt", "http://tv/x"))
        assertEquals("plain.zip", Go.downloadName("attachment; filename=\"plain.zip\"", "http://tv/x"))
        assertEquals("a b.mp4", Go.downloadName(null, "http://tv:8080/dav/USB/a%20b.mp4?download=1"))
        assertEquals("x_y.txt", Go.downloadName("attachment; filename*=UTF-8''x%2Fy.txt", "http://tv/x"))
    }
}
