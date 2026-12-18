package com.jmgo.jellylite.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFilterStateTest {

    @Test
    fun defaultFilterMapsCleanQuery() {
        val fs = LibraryFilterState()
        assertTrue(fs.isDefault())
        val query = fs.toItemQuery(parentId = "lib1", includeItemTypes = listOf("Movie"), startIndex = 0)
        assertEquals("lib1", query.parentId)
        assertEquals(listOf("Movie"), query.includeItemTypes)
        assertTrue(query.filters.isEmpty())
        assertTrue(query.genres.isEmpty())
        assertTrue(query.years.isEmpty())
        assertEquals("SortName", query.sortBy)
        assertEquals("Ascending", query.sortOrder)
    }

    @Test
    fun customFiltersMapAllFieldsCorrectly() {
        val fs = LibraryFilterState(
            genre = "Sci-Fi",
            year = 2024,
            minRating = 8.0,
            status = LibraryStatusFilter.FAVORITE,
            sortBy = LibrarySortBy.COMMUNITY_RATING,
            descending = true
        )
        assertFalse(fs.isDefault())
        val query = fs.toItemQuery(
            parentId = "lib1",
            includeItemTypes = listOf("Movie", "Series"),
            startIndex = 40
        )
        assertEquals(listOf("IsFavorite"), query.filters)
        assertEquals(listOf("Sci-Fi"), query.genres)
        assertEquals(listOf(2024), query.years)
        assertEquals(8.0, query.minCommunityRating)
        assertEquals("CommunityRating", query.sortBy)
        assertEquals("Descending", query.sortOrder)
        assertEquals(40, query.startIndex)
    }

    @Test
    fun mapsPlayedAndUnplayedStatusFilters() {
        val played = LibraryFilterState(status = LibraryStatusFilter.PLAYED)
            .toItemQuery("lib1", listOf("Movie"), 0)
        assertEquals(listOf("IsPlayed"), played.filters)

        val unplayed = LibraryFilterState(status = LibraryStatusFilter.UNPLAYED)
            .toItemQuery("lib1", listOf("Movie"), 0)
        assertEquals(listOf("IsUnplayed"), unplayed.filters)
    }
}
