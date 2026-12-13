package ca.gibert.tvtracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionsTest {

    private fun show(
        id: Int,
        rating: Double? = null,
        votes: Int? = null,
        runtime: Int? = null,
        title: String = "Show $id",
        aired: Int? = null,
    ) = Show(
        title = title,
        ids = TraktIds(trakt = id),
        rating = rating,
        votes = votes,
        runtime = runtime,
        airedEpisodes = aired,
    )

    @Test
    fun `runtime filters are inclusive and skip unknown runtimes`() {
        val half = show(1, runtime = 30)
        val hour = show(2, runtime = 60)
        val long = show(3, runtime = 61)
        val unknown = show(4, runtime = null)
        val zero = show(5, runtime = 0)

        assertTrue(RuntimeFilter.UNDER_30.matches(half))
        assertFalse(RuntimeFilter.UNDER_30.matches(hour))
        assertTrue(RuntimeFilter.UNDER_60.matches(half))
        assertTrue(RuntimeFilter.UNDER_60.matches(hour))
        assertFalse(RuntimeFilter.UNDER_60.matches(long))
        assertFalse(RuntimeFilter.UNDER_60.matches(unknown))
        assertFalse(RuntimeFilter.UNDER_30.matches(zero))
        listOf(half, hour, long, unknown, zero).forEach {
            assertTrue(RuntimeFilter.ALL.matches(it))
        }
    }

    @Test
    fun `few votes pull a rating towards the prior`() {
        val niche = weightedRating(show(1, rating = 9.8, votes = 10))!!
        val popular = weightedRating(show(2, rating = 8.7, votes = 50_000))!!

        assertTrue(niche < popular)
        assertTrue(popular > 8.6)
        assertNull(weightedRating(show(3, rating = null)))
        assertNull(weightedRating(show(4, rating = 0.0, votes = 0)))
    }

    @Test
    fun `ranks best rated first and unrated last by title`() {
        val shows = listOf(
            show(1, title = "Zeta"),
            show(2, rating = 7.5, votes = 2_000),
            show(3, rating = 8.9, votes = 40_000),
            show(4, title = "Alpha"),
            show(5, rating = 9.9, votes = 3),
        )

        val ranked = rankSuggestions(shows, RuntimeFilter.ALL)

        assertEquals(listOf(3, 2, 5, 4, 1), ranked.map { it.ids.trakt })
    }

    @Test
    fun `applies the runtime filter and drops hidden and duplicate shows`() {
        val shows = listOf(
            show(1, rating = 8.0, votes = 1_000, runtime = 25),
            show(2, rating = 9.0, votes = 1_000, runtime = 55),
            show(3, rating = 8.5, votes = 1_000, runtime = 30),
            show(1, rating = 8.0, votes = 1_000, runtime = 25),
            show(4, rating = 9.5, votes = 1_000, runtime = 22),
        )

        assertEquals(
            listOf(3, 1),
            rankSuggestions(shows, RuntimeFilter.UNDER_30, hiddenIds = setOf(4)).map { it.ids.trakt },
        )
        assertEquals(
            listOf(4, 2, 3, 1),
            rankSuggestions(shows, RuntimeFilter.UNDER_60).map { it.ids.trakt },
        )
    }

    @Test
    fun `keeps watchlist entries that carry a show`() {
        val items = listOf(
            WatchlistItem(rank = 1, show = show(7)),
            WatchlistItem(rank = 2, show = null),
        )

        assertEquals(listOf(7), watchlistShows(items).map { it.ids.trakt })
    }

    @Test
    fun `only shows with unwatched aired episodes are worth suggesting`() {
        assertTrue(hasEpisodesToWatch(show(1, aired = 10), completed = null))
        assertTrue(hasEpisodesToWatch(show(2, aired = 10), completed = 9))
        assertFalse(hasEpisodesToWatch(show(3, aired = 10), completed = 10))
        // Watched episodes Trakt no longer counts as aired.
        assertFalse(hasEpisodesToWatch(show(4, aired = 10), completed = 12))
        // Nothing has aired yet.
        assertFalse(hasEpisodesToWatch(show(5, aired = 0), completed = null))
        // Unknown aired count: keep it rather than hide it.
        assertTrue(hasEpisodesToWatch(show(6, aired = null), completed = 3))
    }
}
