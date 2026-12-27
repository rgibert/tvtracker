package ca.gibert.tvtracker.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.gibert.tvtracker.data.EpisodeActor
import ca.gibert.tvtracker.data.FamiliarShow

/**
 * An expanded episode's cast. Actors from the user's other shows come first in
 * highlighted rows; everyone else is one compact line of text.
 */
@Composable
internal fun EpisodeCastSection(
    state: EpisodeCastUiState?,
    onLoad: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
) {
    // Runs on expansion, and also when a saved expansion is restored.
    LaunchedEffect(Unit) { onLoad() }

    val typography = MaterialTheme.typography
    val cast = state?.cast
    val isLoading = state == null || state.isLoading

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "CAST",
                style = typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color,
            )
            if (isLoading) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp,
                    color = color,
                )
            }
        }

        if (cast != null) {
            val (familiar, others) = cast.actors.partition { it.familiarFrom.isNotEmpty() }
            familiar.forEach { FamiliarActorRow(it, color, highlightColor) }

            if (others.isNotEmpty()) {
                val names = others.joinToString(" · ", transform = ::actorLabel)
                Text(
                    text = if (cast.moreCount > 0) "$names · +${cast.moreCount} more" else names,
                    style = typography.bodySmall,
                    color = color,
                )
            } else if (cast.actors.isEmpty() && !isLoading) {
                Text(
                    text = "Trakt doesn't list a cast for this episode yet.",
                    style = typography.bodySmall,
                    color = color,
                )
            }
        }

        val problem = when {
            isLoading -> null
            state.errorMessage != null -> state.errorMessage
            cast?.incomplete == true -> "Some actors couldn't be checked against your shows."
            else -> null
        }
        if (problem != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = problem,
                    style = typography.bodySmall,
                    color = color,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onLoad) {
                    Text("Retry", color = highlightColor)
                }
            }
        }
    }
}

@Composable
private fun FamiliarActorRow(
    actor: EpisodeActor,
    color: Color,
    highlightColor: Color,
) {
    val typography = MaterialTheme.typography
    val (watched, watchlisted) = actor.familiarFrom.partition { it.watched }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(highlightColor.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = actorLabel(actor),
            style = typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
        if (watched.isNotEmpty()) {
            Text(
                text = "You've watched: ${familiarShowsLabel(watched)}",
                style = typography.bodySmall,
                color = highlightColor,
            )
        }
        if (watchlisted.isNotEmpty()) {
            Text(
                text = "On your watchlist: ${familiarShowsLabel(watchlisted)}",
                style = typography.bodySmall,
                color = color,
            )
        }
    }
}

private fun actorLabel(actor: EpisodeActor): String =
    actor.character?.let { "${actor.name} as $it" } ?: actor.name

internal fun familiarShowsLabel(shows: List<FamiliarShow>, max: Int = 3): String {
    val names = shows.take(max).joinToString(", ") { show ->
        show.character?.let { "${show.title} ($it)" } ?: show.title
    }
    val hidden = shows.size - max
    return if (hidden > 0) "$names +$hidden more" else names
}
