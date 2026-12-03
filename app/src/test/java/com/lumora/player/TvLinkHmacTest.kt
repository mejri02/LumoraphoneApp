package com.lumora.player

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit test for the signed phone<->TV link protocol (pairing secret +
 * HMAC-SHA256). Reference vectors come from the TV side (link.js, verified
 * against Node crypto on RFC 4231 vectors and realistic ping/sync
 * examples). The secret itself is never sent — only HMACs of it.
 *
 * Runs under Robolectric because touching the TvLink object initializes
 * its Handler/Looper fields.
 */
@RunWith(RobolectricTestRunner::class)
class TvLinkHmacTest {
    private val secret = "0123456789abcdef0123456789abcdef"
    private val tvId = "a3ccdb4408512719"

    @Test
    fun pingHmacMatchesTvVector() {
        val sig = TvLink.hmacSha256Hex(secret, "lumora-ping|$tvId|0011223344556677")
        assertEquals("5402d325a22932df42bcce0c8c090c114137dfb6360a956a596a5e84e14bcfe4", sig)
    }

    @Test
    fun syncHmacMatchesTvVector() {
        val msgsJson =
            "[{\\\"seq\\\":1,\\\"m\\\":{\\\"lumora\\\":1,\\\"op\\\":\\\"hello\\\",\\\"id\\\":\\\"ml3x9z1\\\",\\\"ts\\\":1796314559000,\\\"device\\\":\\\"phone\\\",\\\"name\\\":\\\"Lumora Phone\\\"}},{\\\"seq\\\":2,\\\"m\\\":{\\\"lumora\\\":1,\\\"op\\\":\\\"key\\\",\\\"id\\\":\\\"ml3x9z2\\\",\\\"ts\\\":1796314559100,\\\"key\\\":\\\"up\\\"}}]"
        val sig = TvLink.hmacSha256Hex(secret, "lumora-sync|$tvId|ml3x9abc|$msgsJson")
        assertEquals("9dab362762b97baee201cef25c1d65e1fec941060b7053671f732ab07c5bea00", sig)
    }

    @Test
    fun syncHmacWithSlashInMessageMatchesTvVector() {
        val msgsJson =
            "[{\\\"seq\\\":3,\\\"m\\\":{\\\"lumora\\\":1,\\\"op\\\":\\\"cast\\\",\\\"id\\\":\\\"ml3x9z3\\\",\\\"ts\\\":1796314559200,\\\"url\\\":\\\"http://192.168.1.10:8080/stream.m3u8\\\",\\\"title\\\":\\\"Test / Café\\\"}}]"
        val sig = TvLink.hmacSha256Hex(secret, "lumora-sync|$tvId|ml3x9abc|$msgsJson")
        assertEquals("8d41af273364a27047f9ad139f39ef9e85c01c144508a94af6ff6ab0f8bd5c1e", sig)
    }

    @Test
    fun jsJsonDoesNotEscapeSlashesLikeJsonStringify() {
        // THE trap: org.json escapes '/' as '\/', the TV's JSON.stringify
        // does not — the TV re-serializes the parsed msgs and the sig
        // would fail on any message containing a link (cast/source).
        val msg = JSONObject()
            .put("lumora", 1)
            .put("op", "cast")
            .put("id", "ml3x9z3")
            .put("ts", 1796314559200L)
            .put("url", "http://192.168.1.10:8080/stream.m3u8")
            .put("title", "Test / Café")
        val arr = JSONArray().put(JSONObject().put("seq", 3).put("m", msg))
        val out = TvLink.jsJson(arr)
        assertTrue(
            "jsJson must leave '/' unescaped, got: $out",
            out.contains("\\"http://192.168.1.10:8080/stream.m3u8\\""),
        )
        assertFalse("jsJson must not contain \\/ , got: $out", out.contains("\\/"))
        assertTrue("jsJson must keep non-ASCII as-is, got: $out", out.contains("Café"))
        // The serialized text must parse back to the same structure.
        val back = JSONArray(out)
        assertEquals(1, back.length())
        assertEquals(
            "http://192.168.1.10:8080/stream.m3u8",
            back.getJSONObject(0).getJSONObject("m").getString("url"),
        )
    }

    @Test
    fun jsJsonMatchesJsonStringifyForKnownCases() {
        // Cases where key order is unambiguous (single-key objects,
        // arrays of primitives) — exact text equality with JSON.stringify.
        assertEquals("[1,2.5,true,false,null,\"a/b\"]", TvLink.jsJson(JSONArray("[1,2.5,true,false,null,\"a/b\"]")))
        assertEquals("[]", TvLink.jsJson(JSONArray()))
        assertEquals("{}", TvLink.jsJson(JSONObject()))
        assertEquals("{\"a\":1}", TvLink.jsJson(JSONObject().put("a", 1)))
        assertEquals(
            "\"line\\nbreak\\ttab\\\"q\\\"\\\\slash\"",
            TvLink.jsJson("line\nbreak\ttab\"q\"\\slash"),
        )
        assertEquals("\"é\"", TvLink.jsJson("é"))
        assertEquals("1796314559000", TvLink.jsJson(1796314559000L))
        assertEquals("123.5", TvLink.jsJson(123.5))
    }

    @Test
    fun parseLinkExtractsIdAndSecretFromQr() {
        val (id, sec) = TvLink.parseLink(
            "lumora://pair?t=lumora-a3ccdb4408512719&s=0123456789ABCDEF0123456789ABCDEF",
        )
        assertEquals("a3ccdb4408512719", id)
        assertEquals("0123456789abcdef0123456789abcdef", sec)
    }

    @Test
    fun parseLinkWithoutSecretReturnsEmptySecret() {
        val (id, sec) = TvLink.parseLink("a3cc-db44-0851-2719")
        assertEquals("a3ccdb4408512719", id)
        assertEquals("", sec)
    }

    @Test
    fun missingSecretMeansNoSignature() {
        // Fail-closed: a TV with no stored secret gets no sig, so the TV
        // rejects the reply. Unknown id has no secret at all.
        assertEquals("", TvLink.pingSig("0000000000000000", "0011223344556677"))
        assertEquals("", TvLink.syncSig("0000000000000000", "ml3x9abc", "[]"))
    }
}
