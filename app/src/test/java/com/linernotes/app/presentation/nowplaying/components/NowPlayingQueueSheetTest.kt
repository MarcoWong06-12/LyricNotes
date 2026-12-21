package com.linernotes.app.presentation.nowplaying.components

import com.linernotes.app.core.playback.QueueTrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingQueueSheetTest {

    @Test
    fun filterUpcomingQueueItems_dropsLeadingDuplicateByTitleAndArtist() {
        val queue = listOf(
            QueueTrackItem(id = 10L, title = "闇に降る雨", artist = "Sheena Ringo"),
            QueueTrackItem(id = 11L, title = "能動的三分間", artist = "Tokyo Incidents"),
            QueueTrackItem(id = 12L, title = "孤独のあかつき", artist = "Sheena Ringo"),
            QueueTrackItem(id = 13L, title = "幸福論", artist = "Sheena Ringo")
        )

        val upcoming = filterUpcomingQueueItems(
            queueItems = queue,
            currentTitle = "闇に降る雨",
            currentArtist = "Sheena Ringo"
        )

        assertEquals(listOf("能動的三分間", "孤独のあかつき", "幸福論"), upcoming.map { it.title })
    }

    @Test
    fun filterUpcomingQueueItems_matchesIdAndMediaId_andIgnoresDefaultSentinel() {
        val byMediaId = listOf(
            QueueTrackItem(id = -1L, mediaId = "spotify:track:abc", title = "Different Title", artist = "Other"),
            QueueTrackItem(id = 2L, mediaId = "spotify:track:def", title = "Next Song", artist = "Artist")
        )
        assertEquals(
            listOf("Next Song"),
            filterUpcomingQueueItems(byMediaId, "Current", "Artist", currentTrackId = "spotify:track:abc").map { it.title }
        )

        val byNumericId = listOf(
            QueueTrackItem(id = 42L, title = "Different Title", artist = "Other"),
            QueueTrackItem(id = 43L, title = "Next Song", artist = "Artist")
        )
        assertEquals(
            listOf("Next Song"),
            filterUpcomingQueueItems(byNumericId, "Current", "Artist", currentTrackId = "42").map { it.title }
        )

        // QueueTrackItem 默认 id 为 -1L，不能因为 currentTrackId 恰好为 "-1" 而误删队首不同歌曲
        val sentinelQueue = listOf(
            QueueTrackItem(id = -1L, title = "First Song", artist = "Artist A"),
            QueueTrackItem(id = -1L, title = "Second Song", artist = "Artist B")
        )
        assertEquals(
            listOf("First Song", "Second Song"),
            filterUpcomingQueueItems(sentinelQueue, "Current Song", "Artist C", currentTrackId = "-1").map { it.title }
        )
    }

    @Test
    fun filterUpcomingQueueItems_preservesLaterRepeatAndDifferentHead() {
        val withLaterRepeat = listOf(
            QueueTrackItem(id = 1L, title = "闇に降る雨", artist = "Sheena Ringo"),
            QueueTrackItem(id = 2L, title = "能動的三分間", artist = "Tokyo Incidents"),
            QueueTrackItem(id = 3L, title = "闇に降る雨", artist = "Sheena Ringo")
        )
        assertEquals(
            listOf("能動的三分間", "闇に降る雨"),
            filterUpcomingQueueItems(withLaterRepeat, "闇に降る雨", "Sheena Ringo").map { it.title }
        )

        val differentHead = listOf(
            QueueTrackItem(id = 2L, title = "能動的三分間", artist = "Tokyo Incidents"),
            QueueTrackItem(id = 3L, title = "幸福論", artist = "Sheena Ringo")
        )
        assertEquals(
            differentHead,
            filterUpcomingQueueItems(differentHead, "闇に降る雨", "Sheena Ringo")
        )
    }

    @Test
    fun filterUpcomingQueueItems_handlesCaseWhitespaceAndArtistMismatch() {
        val blankArtistHead = listOf(
            QueueTrackItem(id = 1L, title = "闇に降る雨", artist = ""),
            QueueTrackItem(id = 2L, title = "幸福論", artist = "Sheena Ringo")
        )
        assertEquals(
            listOf("幸福論"),
            filterUpcomingQueueItems(blankArtistHead, "  闇に降る雨 ", "sheena ringo").map { it.title }
        )

        val sameTitleDifferentArtist = listOf(
            QueueTrackItem(id = 1L, title = "闇に降る雨", artist = "Cover Artist"),
            QueueTrackItem(id = 2L, title = "幸福論", artist = "Sheena Ringo")
        )
        assertEquals(
            listOf("闇に降る雨", "幸福論"),
            filterUpcomingQueueItems(sameTitleDifferentArtist, "闇に降る雨", "Sheena Ringo").map { it.title }
        )
    }

    @Test
    fun containsJapaneseOrKoreanScript_detectsKanaAndHangulOnly() {
        assertTrue(containsJapaneseOrKoreanScript("闇に降る雨"))
        assertTrue(containsJapaneseOrKoreanScript("孤独のあかつき"))
        assertTrue(containsJapaneseOrKoreanScript("사랑"))
        assertFalse(containsJapaneseOrKoreanScript("幸福論"))
        assertFalse(containsJapaneseOrKoreanScript("周杰伦"))
        assertFalse(containsJapaneseOrKoreanScript("Sheena Ringo"))
    }

    @Test
    fun formatQueueDisplayText_protectsJaKoAndConvertsSimplifiedChinese() {
        assertEquals("闇に降る雨", formatQueueDisplayText("闇に降る雨", isTraditional = true))
        assertEquals("孤独のあかつき", formatQueueDisplayText("孤独のあかつき", isTraditional = true))
        assertEquals("사랑", formatQueueDisplayText("사랑", isTraditional = true))
        assertEquals("国語", formatQueueDisplayText("国語", isTraditional = true, skipConversion = true))
        assertEquals("周杰倫", formatQueueDisplayText("周杰伦", isTraditional = true, skipConversion = false))
        assertEquals("周杰伦", formatQueueDisplayText("周杰伦", isTraditional = false, skipConversion = false))
    }
}
