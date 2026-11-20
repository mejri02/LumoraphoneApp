package com.lumora.player

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class NetMockWebServerTest {
    @Test
    fun textReadsSuccessfulProviderResponse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"user_info":{"auth":1}}"""))
            val body = Net.textWithClient(server.url("/player_api.php").toString(), OkHttpClient())
            assertEquals("""{"user_info":{"auth":1}}""", body)
            val request = server.takeRequest(1, TimeUnit.SECONDS)
            assertEquals("/player_api.php", request?.path)
            assertEquals(Net.UA, request?.getHeader("User-Agent"))
        }
    }

    @Test
    fun xtreamCatalogUsesProviderResponsesAndMapsCategoryNames() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""[{"category_id":"10","category_name":"Sports"}]""")
            )
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""[{"stream_id":"7","name":"Live One","category_id":"10"}]""")
            )
            val source = Source(
                id = "benchmark-source",
                name = "Mock provider",
                type = "xtream",
                url = server.url("/").toString(),
                user = "test-user",
                pass = "test-pass"
            )

            val items = Xtream.catalog(source, "live")

            assertEquals(1, items.size)
            assertEquals("Live One", items.single().name)
            assertEquals("Sports", items.single().group)
            assertEquals("benchmark-source", items.single().srcId)
            assertEquals("/player_api.php?username=test-user&password=test-pass&action=get_live_categories", server.takeRequest(1, TimeUnit.SECONDS)?.path)
            assertEquals("/player_api.php?username=test-user&password=test-pass&action=get_live_streams", server.takeRequest(1, TimeUnit.SECONDS)?.path)
        }
    }

    @Test
    fun textPreservesProviderHttpErrors() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            val error = assertThrows(IOException::class.java) {
                runBlocking {
                    Net.textWithClient(server.url("/player_api.php").toString(), OkHttpClient())
                }
            }
            assertEquals("Access denied (HTTP 403)", error.message)
        }
    }
}
