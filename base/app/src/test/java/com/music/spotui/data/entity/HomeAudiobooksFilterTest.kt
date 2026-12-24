package com.music.spotui.data.entity

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeAudiobooksFilterTest {
    @Test fun freeOnlyFiltersOutPaidAudiobooksOnly() {
        val freeBook = HomeItem.Show("b1", "Free Book", "", "Author", false, uri = "spotify:audiobook:b1", isPaid = false)
        val paidBook = HomeItem.Show("b2", "Paid Book", "", "Author", false, uri = "spotify:audiobook:b2", isPaid = true)
        val podcast = HomeItem.Show("p1", "Show", "", "Host", false, uri = "spotify:show:p1", isPaid = false)
        val sections = listOf(HomeSection("Picks", listOf(freeBook, paidBook, podcast)))

        val freeOnly = sections.filterHomeShows(hidePodcasts = false, hideAudiobooks = false, freeAudiobooksOnly = true)
        assertEquals(listOf(freeBook, podcast), freeOnly.single().items)

        val all = sections.filterHomeShows(hidePodcasts = false, hideAudiobooks = false, freeAudiobooksOnly = false)
        assertEquals(listOf(freeBook, paidBook, podcast), all.single().items)
    }
}
