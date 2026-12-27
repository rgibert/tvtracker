package ca.gibert.tvtracker.data

import ca.gibert.tvtracker.ui.detail.familiarShowsLabel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy

class CastRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private var clock = 1_000_000L
    private lateinit var api: FakeApi
    private lateinit var cache: CacheStore
    private lateinit var repository: CastRepository

    private val episode = Episode(season = 1, number = 2, ids = TraktIds(trakt = 50))

    @Before
    fun setUp() {
        api = FakeApi()
        cache = CacheStore(folder.root, json)
        repository = CastRepository(api, cache, now = { clock })
    }

    private suspend fun load(): EpisodeCast =
        repository.withFamiliarShows(CURRENT, repository.episodeCast(CURRENT, episode))

    @Test
    fun `parses Trakt people and credits`() {
        val people = json.decodeFromString<EpisodePeople>(
            """{"cast":[{"character":"Walt","characters":["Walt"],
                "person":{"name":"Bryan Cranston","ids":{"trakt":1,"slug":"bryan-cranston"}}}],
                "guest_stars":[{"characters":["Tuco"],
                "person":{"name":"Raymond Cruz","ids":{"trakt":2}}}],"crew":{}}""",
        )
        assertEquals("Bryan Cranston", people.cast.single().person.name)
        assertEquals(listOf("Tuco"), people.guestStars.single().characters)

        val credits = json.decodeFromString<PersonShows>(
            """{"cast":[{"characters":["Hal"],"episode_count":151,"series_regular":true,
                "show":{"title":"Malcolm in the Middle","year":2000,"ids":{"trakt":9}}}]}""",
        )
        assertEquals(151, credits.cast.single().episodeCount)
        assertEquals(9, credits.cast.single().show?.ids?.trakt)
    }

    @Test
    fun `highlights watched and watchlisted shows but not the current one`() = runTest {
        val cast = load()

        assertFalse(cast.incomplete)
        assertEquals(listOf("Regular", "Guest"), cast.actors.map { it.name })
        // Watched outranks watchlisted even with fewer episodes; untracked and
        // current shows are dropped. Show 20 is on the second history page.
        assertEquals(
            listOf(
                FamiliarShow("Show 20", "Bob", watched = true),
                FamiliarShow("Show 30", null, watched = false),
            ),
            cast.actors[0].familiarFrom,
        )
        assertTrue(cast.actors[1].familiarFrom.isEmpty())
    }

    @Test
    fun `second load comes from the cache`() = runTest {
        val first = load()
        val requests = api.requests
        assertEquals(first, load())
        assertEquals(requests, api.requests)
    }

    @Test
    fun `expired copies are refetched, and used when Trakt is unreachable`() = runTest {
        val first = load()
        val requests = api.requests
        clock += 40L * 24 * 60 * 60 * 1000

        api.offline = true
        assertEquals(first, load())
        api.offline = false
        api.requests = 0
        assertEquals(first, load())
        assertEquals(requests, api.requests)
    }

    @Test
    fun `a failed actor lookup keeps the rest and is not cached`() = runTest {
        api.failingPerson = 2
        val partial = load()
        assertTrue(partial.incomplete)
        assertEquals(2, partial.actors[0].familiarFrom.size)

        api.failingPerson = null
        assertFalse(load().incomplete)
    }

    @Test
    fun `a failed history page is not cached as a short history`() = runTest {
        api.failingPage = 2
        assertTrue(load().incomplete)

        api.failingPage = null
        assertEquals("Show 20", load().actors[0].familiarFrom.first().title)
    }

    @Test
    fun `an empty cast is asked for again`() = runTest {
        api.people = EpisodePeople()
        assertTrue(load().actors.isEmpty())
        api.people = FakeApi.PEOPLE
        assertEquals(2, load().actors.size)
    }

    @Test
    fun `caps regulars and guests separately and drops duplicates`() {
        val cast = buildEpisodeCast(
            EpisodePeople(
                cast = (1..20).map { member(it) },
                guestStars = (20..50).map { member(it) } + member(50),
            ),
        )
        assertEquals((1..12) + (21..38), cast.actors.map { it.personId })
        assertEquals(20, cast.moreCount)
    }

    @Test
    fun `merges repeated credits and ranks by episode count`() {
        val tracked = listOf(1, 2).associateWith { TrackedShow(it, "Show $it", watched = true) }
        val shows = familiarShows(
            credits = listOf(
                ShowCredit(1, listOf("A"), 5),
                ShowCredit(2, listOf("X"), 3),
                ShowCredit(2, listOf("X", "Y"), 4),
            ),
            tracked = tracked,
            currentShowId = 99,
        )
        assertEquals(listOf("Show 2" to "X / Y", "Show 1" to "A"), shows.map { it.title to it.character })
    }

    @Test
    fun `label names roles and trims long lists`() {
        val shows = listOf("A", "B", "C", "D").map { FamiliarShow(it, null, watched = true) }
        assertEquals("A, B, C +1 more", familiarShowsLabel(shows))
        assertEquals("A (Hal)", familiarShowsLabel(listOf(shows[0].copy(character = "Hal"))))
    }

    /** Only the calls the cast needs; anything else fails the test. */
    private class FakeApi : TraktApi by unsupportedApi() {
        var requests = 0
        var offline = false
        var failingPerson: Int? = null
        var failingPage: Int? = null
        var people = PEOPLE

        private fun request(fail: Boolean = false) {
            requests++
            if (offline || fail) throw IOException("offline")
        }

        override suspend fun episodePeople(
            showId: Int,
            season: Int,
            episode: Int,
            extended: String,
        ): EpisodePeople {
            request()
            return people
        }

        override suspend fun personShows(personId: Int): PersonShows {
            request(fail = personId == failingPerson)
            if (personId != 1) return PersonShows()
            return PersonShows(
                listOf(
                    PersonShowCredit(listOf("Now"), 90, show(CURRENT)),
                    PersonShowCredit(emptyList(), 60, show(30)),
                    PersonShowCredit(listOf("Bob"), 4, show(20)),
                    PersonShowCredit(listOf("Untracked"), 70, show(40)),
                ),
            )
        }

        override suspend fun watchedShows(
            extended: String,
            page: Int,
            limit: Int,
        ): Response<List<WatchedShow>> {
            request(fail = page == failingPage)
            val id = if (page == 1) CURRENT else 20
            return Response.success(
                listOf(WatchedShow(show(id))),
                headersOf("X-Pagination-Page-Count", "2"),
            )
        }

        override suspend fun watchlistShows(extended: String, limit: Int): List<WatchlistItem> {
            request()
            return listOf(WatchlistItem(show = show(20)), WatchlistItem(show = show(30)))
        }

        companion object {
            val PEOPLE = EpisodePeople(
                cast = listOf(member(1, "Regular")),
                guestStars = listOf(member(2, "Guest")),
            )
        }
    }

    private companion object {
        const val CURRENT = 10

        fun show(id: Int) = Show(title = "Show $id", ids = TraktIds(trakt = id))

        fun member(id: Int, name: String = "Person $id") =
            CastMember(person = Person(name, TraktIds(trakt = id)))

        fun unsupportedApi(): TraktApi = Proxy.newProxyInstance(
            TraktApi::class.java.classLoader,
            arrayOf(TraktApi::class.java),
        ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as TraktApi
    }
}
