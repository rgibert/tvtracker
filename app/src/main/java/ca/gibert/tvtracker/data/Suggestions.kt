package ca.gibert.tvtracker.data

import java.util.Locale

/** Episode-length filter for the Suggested tab. Bounds are inclusive minutes. */
enum class RuntimeFilter(val label: String, val maxMinutes: Int?) {
    ALL("All", null),
    UNDER_30("Under 30m", 30),
    UNDER_60("Under 60m", 60),
    ;

    /**
     * Trakt rounds half-hour shows to 30 and hour-long ones to 60, so the
     * bounds are inclusive. A show with no runtime only appears under [ALL].
     */
    fun matches(show: Show): Boolean {
        val max = maxMinutes ?: return true
        val runtime = show.runtime?.takeIf { it > 0 } ?: return false
        return runtime <= max
    }
}

/**
 * Trakt's rating pulled towards [PRIOR_RATING] by how few votes it has, so a
 * show rated 9.5 by a dozen people doesn't outrank one rated 8.7 by fifty
 * thousand. Returns null for shows nobody has rated.
 */
fun weightedRating(show: Show): Double? {
    val rating = show.rating?.takeIf { it > 0.0 } ?: return null
    val votes = (show.votes ?: 0).coerceAtLeast(0).toDouble()
    return (votes * rating + PRIOR_VOTES * PRIOR_RATING) / (votes + PRIOR_VOTES)
}

/**
 * Watchlist shows that pass [filter], best rated first. Unrated shows go to
 * the end in title order; duplicates and [hiddenIds] are dropped.
 */
fun rankSuggestions(
    shows: List<Show>,
    filter: RuntimeFilter,
    hiddenIds: Set<Int> = emptySet(),
): List<Show> {
    val seen = HashSet<Int>()
    return shows
        .asSequence()
        .filter { it.ids.trakt !in hiddenIds && seen.add(it.ids.trakt) }
        .filter(filter::matches)
        .sortedWith(
            compareByDescending<Show> { weightedRating(it) ?: Double.NEGATIVE_INFINITY }
                .thenByDescending { it.votes ?: 0 }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        .toList()
}

/**
 * Whether [show] has an aired episode left to watch, given how many regular
 * episodes the user has [completed] (null when unknown). Shows with nothing
 * aired yet, and shows watched up to the latest aired episode, have nothing
 * to suggest. An unknown aired count keeps the show rather than hiding it.
 */
fun hasEpisodesToWatch(show: Show, completed: Int?): Boolean {
    val aired = show.airedEpisodes ?: return true
    return aired > (completed ?: 0)
}

/** Shows from a watchlist response, without missing entries. */
fun watchlistShows(items: List<WatchlistItem>): List<Show> = items.mapNotNull { it.show }

// Roughly the vote count of a modestly popular show on Trakt, and a middling
// Trakt rating, so a few votes can't dominate the ranking.
private const val PRIOR_VOTES = 500.0
private const val PRIOR_RATING = 7.0
