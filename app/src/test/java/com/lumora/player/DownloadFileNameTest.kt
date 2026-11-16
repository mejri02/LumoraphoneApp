package com.lumora.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFileNameTest {
    @Test fun providerMetadataCannotEscapeDownloadDirectory() {
        val name = downloadFileName(
            Item(
                id = "../../private/video",
                name = "../movie\\title",
                group = "Movies",
                logo = "",
                kind = "vod/../../",
                ext = "../../outside",
                srcId = "provider"
            )
        )

        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
        assertTrue(name.endsWith(".mp4"))
        assertTrue(name.startsWith("movie_title_vod_"))
    }

    @Test fun validExtensionsAreNormalized() {
        val name = downloadFileName(
            Item("42", "Film", "Movies", "", "vod", ext = ".MKV", srcId = "provider")
        )

        assertTrue(name.endsWith(".mkv"))
    }
}
