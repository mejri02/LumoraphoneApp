package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.runBlocking
import org.junit.rules.TemporaryFolder

class NetAndSourceHelpersTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun onlyImportedPlaylistsMayBeReadFromDisk() {
        val dir = tmp.newFolder("playlists")
        val ok = java.io.File(dir, "abc.m3u").apply { writeText("#EXTM3U") }
        val wrongName = java.io.File(dir, "abc.xml").apply { writeText("x") }
        val wrongDir = tmp.newFile("secret.m3u")
        val nestedPlaylistDir = tmp.newFolder("nested").resolve("playlists").apply { mkdirs() }
        val nested = java.io.File(nestedPlaylistDir, "outside.m3u").apply { writeText("secret") }
        assertTrue(Net.isImportedPlaylist(ok, dir))
        assertFalse(Net.isImportedPlaylist(wrongName, dir))
        assertFalse(Net.isImportedPlaylist(wrongDir, dir))
        assertFalse(Net.isImportedPlaylist(nested, dir))
    }

    @Test fun httpMessages() {
        assertEquals("Access denied (HTTP 403)", Net.httpMsg(403))
        assertEquals("Not found (HTTP 404)", Net.httpMsg(404))
        assertEquals("Server error (HTTP 502)", Net.httpMsg(502))
    }

    @Test fun xtreamBaseStripsEndpointsAndKeepsPrefix() {
        fun base(u: String) = Xtream.base(Source("1", "n", "xtream", u))
        assertEquals("http://host:8080", base("host:8080"))
        assertEquals("http://host:8080", base("http://host:8080/player_api.php?username=a&password=b"))
        assertEquals("https://host/panel", base("https://host/panel/get.php/"))
    }

    @Test fun macNormalisation() {
        assertEquals("00:1A:79:AA:BB:CC", Stalker.normalizeMac("00-1a-79-aa-bb-cc"))
        assertEquals("00:1A:79:AA:BB:CC", Stalker.normalizeMac("001A79AABBCC"))
        assertTrue(Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(Stalker.randomMac()))
    }
    @Test fun streamReadsOnlyFilesInsideTheConfiguredPlaylistDirectory() = runBlocking {
        val dir = tmp.newFolder("owned-playlists")
        val valid = java.io.File(dir, "valid.m3u").apply { writeText("#EXTM3U") }
        val outside = tmp.newFolder("other").resolve("playlists").apply { mkdirs() }
        val invalid = java.io.File(outside, "invalid.m3u").apply { writeText("secret") }

        assertEquals("#EXTM3U", Net.stream(valid.toURI().toString(), allowedPlaylistDir = dir) { it.readText() })
        try {
            Net.stream(invalid.toURI().toString(), allowedPlaylistDir = dir) { it.readText() }
            throw AssertionError("An outside playlist file should be rejected")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("playlist"))
        }
    }

}
