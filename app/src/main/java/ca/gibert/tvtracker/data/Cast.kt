package ca.gibert.tvtracker.data

/** Another show the user tracks that an actor also appeared in. */
data class FamiliarShow(
    val title: String,
    val character: String?,
    /** False when the show is only on the watchlist. */
    val watched: Boolean,
)

data class EpisodeActor(
    val personId: Int,
    val name: String,
    val character: String?,
    val familiarFrom: List<FamiliarShow> = emptyList(),
)

data class EpisodeCast(
    val actors: List<EpisodeActor> = emptyList(),
    /** Credited actors left out to keep the list and API use reasonable. */
    val moreCount: Int = 0,
    /** True when some actors couldn't be checked against the user's shows. */
    val incomplete: Boolean = false,
)

private const val MAX_REGULARS = 12
private const val MAX_GUESTS = 18

/** Regulars and guests are capped separately so a big ensemble can't crowd out guests. */
internal fun buildEpisodeCast(people: EpisodePeople): EpisodeCast {
    val regulars = people.cast.distinctBy { it.person.ids.trakt }
    val regularIds = regulars.mapTo(HashSet()) { it.person.ids.trakt }
    val guests = people.guestStars
        .distinctBy { it.person.ids.trakt }
        .filter { it.person.ids.trakt !in regularIds }
    val shown = regulars.take(MAX_REGULARS) + guests.take(MAX_GUESTS)

    return EpisodeCast(
        actors = shown.map { member ->
            EpisodeActor(
                personId = member.person.ids.trakt,
                name = member.person.name,
                character = characterLabel(member.characters),
            )
        },
        moreCount = regulars.size + guests.size - shown.size,
    )
}

/** Shows from [tracked] in [credits]: watched ones first, then biggest role first. */
internal fun familiarShows(
    credits: List<ShowCredit>,
    tracked: Map<Int, TrackedShow>,
    currentShowId: Int,
): List<FamiliarShow> = credits
    .filter { it.showId != currentShowId && it.showId in tracked }
    // Trakt can list one show more than once, with a role per entry.
    .groupBy { it.showId }
    .map { (showId, entries) ->
        val show = tracked.getValue(showId)
        val credit = FamiliarShow(
            title = show.title,
            character = characterLabel(entries.flatMap { it.characters }),
            watched = show.watched,
        )
        credit to entries.sumOf { it.episodeCount }
    }
    .sortedWith(
        compareByDescending<Pair<FamiliarShow, Int>> { it.first.watched }
            .thenByDescending { it.second }
            .thenBy { it.first.title },
    )
    .map { it.first }

private fun characterLabel(characters: List<String>): String? = characters
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .joinToString(" / ")
    .ifEmpty { null }
