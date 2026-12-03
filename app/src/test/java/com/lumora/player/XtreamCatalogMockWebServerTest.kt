package com.lumora.player

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XtreamCatalogMockWebServerTest {
    @Test
    fun xtreamCatalogUsesProviderResponsesAndMapsCategoryNames() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""[{"category_id":"10","category_name":"Sports"}]"""),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""[{"stream_id":"7","name":"Live One","category_id":"10"}]"""),
            )
            val source = Source(
                id = "benchmark-source",
                name = "Mock provider",
                type = "xtream",
                url = server.url("/").toString(),
                user = "test-user",
                pass = "test-pass",
            )

            val items = Xtream.catalog(source, "live")

            assertEquals(1, items.size)
            assertEquals("Live One", items.single().name)
            assertEquals("Sports", items.single().group)
            assertEquals("benchmark-source", items.single().srcId)
            assertEquals(
                "/player_api.php?username=test-user&password=test-pass&action=get_live_categories",
                server.takeRequest(1, TimeUnit.SECONDS)?.path,
            )
            assertEquals(
                "/player_api.php?username=test-user&password=test-pass&action=get_live_streams",
                server.takeRequest(1, TimeUnit.SECONDS)?.path,
            )
        }
    }
}
