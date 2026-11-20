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
