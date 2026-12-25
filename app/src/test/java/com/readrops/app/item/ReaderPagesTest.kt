package com.readrops.app.item

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ReaderPagesTest {
    @Test
    fun keepsOrderAndResolvesSelectedIdEvenAfterNewerArticlesArrive() {
        val ids = (61000 downTo 1).toList()
        val pages = readerPages(ids, 60951)
        assertSame(ids, pages.ids)
        assertEquals(49, pages.initialPage)
        assertEquals(60950, pages.ids[pages.initialPage + 1])
        assertEquals(1, pages.ids.last())
    }

    @Test
    fun missingSelectionDoesNotOpenOrMarkItsNeighbourRead() {
        assertEquals(ReaderPages(listOf(8), 0), readerPages(listOf(9, 7), 8))
    }

    @Test
    fun directLinkUsesOnePage() {
        assertEquals(ReaderPages(listOf(8), 0), readerPages(emptyList(), 8))
    }
}
