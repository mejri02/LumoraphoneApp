package com.lumora.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    @Test
    fun cancellingTextCancelsTheUnderlyingHttpCall() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val job = launch(Dispatchers.Default) {
                Net.textWithClient(server.url("/slow").toString(), OkHttpClient())
            }
            assertEquals("/slow", server.takeRequest(2, TimeUnit.SECONDS)?.path)
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
        }
    }

}
