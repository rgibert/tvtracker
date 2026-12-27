package ca.gibert.tvtracker.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import retrofit2.HttpException

/**
 * Episode casts, and which of the user's other shows each actor was in.
 *
 * Trakt has no single request for the latter, so it takes one credits request
 * per actor. Those are cached for weeks: a show's regulars are only looked up
 * for the first episode opened. Expired copies are still used when Trakt can't
 * be reached.
 */
class CastRepository(
    private val api: TraktApi,
    private val cache: CacheStore,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val trackedShowsLock = Mutex()
    private val creditRequests = Semaphore(MAX_PARALLEL_REQUESTS)

    suspend fun episodeCast(showId: Int, episode: Episode): EpisodeCast {
        val episodeId = episode.ids.trakt
        val cached = cache.readEpisodePeople(episodeId)
        // Casts are often filled in around the air date, so an empty one is
        // always worth asking for again.
        val isEmpty = cached == null ||
            (cached.people.cast.isEmpty() && cached.people.guestStars.isEmpty())
        val people = if (cached != null && !isEmpty && isFresh(cached.fetchedAt, PEOPLE_TTL)) {
            cached.people
        } else {
            orStale(cached?.people) {
                api.episodePeople(
                    showId = showId,
                    season = episode.season,
                    episode = episode.number,
                    extended = "guest_stars",
                ).also { cache.writeEpisodePeople(episodeId, CachedEpisodePeople(it, now())) }
            }
        }
        return buildEpisodeCast(people)
    }

    /**
     * Fills in [EpisodeActor.familiarFrom]. Never fails: actors that couldn't
     * be checked are left as they are and the result is marked incomplete.
     */
    suspend fun withFamiliarShows(showId: Int, cast: EpisodeCast): EpisodeCast {
        if (cast.actors.isEmpty()) return cast.copy(incomplete = false)

        val tracked = attempt { trackedShows() } ?: return cast.copy(incomplete = true)
        val others = tracked.filter { it.id != showId }.associateBy { it.id }
        if (others.isEmpty()) return cast.copy(incomplete = false)

        val credits = coroutineScope {
            cast.actors
                .map { actor -> async { attempt { personCredits(actor.personId) } } }
                .awaitAll()
        }
        return cast.copy(
            actors = cast.actors.zip(credits) { actor, found ->
                if (found == null) {
                    actor
                } else {
                    actor.copy(familiarFrom = familiarShows(found, others, showId))
                }
            },
            incomplete = credits.any { it == null },
        )
    }

    private suspend fun personCredits(personId: Int): List<ShowCredit> {
        val cached = cache.readPersonCredits(personId)
        if (cached != null && isFresh(cached.fetchedAt, CREDITS_TTL)) return cached.credits

        return orStale(cached?.credits) {
            creditRequests.withPermit { api.personShows(personId) }
                .cast
                .mapNotNull { credit ->
                    val show = credit.show ?: return@mapNotNull null
                    ShowCredit(show.ids.trakt, credit.characters, credit.episodeCount)
                }
                .also { cache.writePersonCredits(personId, CachedPersonCredits(it, now())) }
        }
    }

    // Locked so opening two episodes in a row doesn't page through the
    // history twice.
    private suspend fun trackedShows(): List<TrackedShow> = trackedShowsLock.withLock {
        val cached = cache.readTrackedShows()
        if (cached != null && isFresh(cached.fetchedAt, TRACKED_TTL)) return@withLock cached.shows

        orStale(cached?.shows) {
            fetchTrackedShows().also { cache.writeTrackedShows(CachedTrackedShows(it, now())) }
        }
    }

    private suspend fun fetchTrackedShows(): List<TrackedShow> {
        val shows = LinkedHashMap<Int, TrackedShow>()
        var page = 1
        while (page <= MAX_PAGES) {
            val response = api.watchedShows(extended = "progress", page = page, limit = PAGE_LIMIT)
            if (!response.isSuccessful) throw HttpException(response)

            val before = shows.size
            response.body().orEmpty().forEach { item ->
                val id = item.show.ids.trakt
                shows[id] = TrackedShow(id, item.show.title, watched = true)
            }
            if (shows.size == before) break
            val pageCount = response.headers()["X-Pagination-Page-Count"]?.toIntOrNull()
            if (pageCount != null && page >= pageCount) break
            page++
        }

        watchlistShows(api.watchlistShows(extended = "full", limit = PAGE_LIMIT)).forEach { show ->
            val id = show.ids.trakt
            if (id !in shows) shows[id] = TrackedShow(id, show.title, watched = false)
        }
        return shows.values.toList()
    }

    private fun isFresh(fetchedAt: Long, ttl: Long): Boolean = now() - fetchedAt in 0 until ttl

    private suspend fun <T : Any> orStale(stale: T?, fetch: suspend () -> T): T = try {
        fetch()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        stale ?: throw error
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val TRACKED_TTL = 12 * HOUR
        const val PEOPLE_TTL = 3 * 24 * HOUR
        const val CREDITS_TTL = 30 * 24 * HOUR
        const val MAX_PARALLEL_REQUESTS = 4
        const val PAGE_LIMIT = 100
        const val MAX_PAGES = 50
    }
}
