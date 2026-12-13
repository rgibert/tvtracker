package ca.gibert.tvtracker.ui.suggest

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ca.gibert.tvtracker.data.AppContainer
import ca.gibert.tvtracker.data.RuntimeFilter
import ca.gibert.tvtracker.data.Show
import ca.gibert.tvtracker.ui.components.CachedBanner
import ca.gibert.tvtracker.ui.components.EmptyState
import ca.gibert.tvtracker.ui.components.ErrorState
import ca.gibert.tvtracker.ui.components.PosterImage
import ca.gibert.tvtracker.ui.components.ServiceLine
import ca.gibert.tvtracker.ui.theme.GlassSurface
import ca.gibert.tvtracker.ui.theme.LocalZenColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestScreen(
    container: AppContainer,
    onOpenShow: (Int) -> Unit,
    onAddShow: () -> Unit,
    viewModel: SuggestViewModel = viewModel(factory = SuggestViewModel.factory(container)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    val visible = remember(state.shows, state.filter, state.hiddenIds, state.networkOverrides) {
        state.visible
    }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                state.isLoading && state.shows.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.shows.isEmpty() && state.errorMessage != null -> {
                    ErrorState(
                        message = state.errorMessage.orEmpty(),
                        onRetry = viewModel::refresh,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "header") {
                            SuggestHeader(
                                filter = state.filter,
                                onFilterChange = viewModel::setFilter,
                            )
                        }

                        if (state.showingCached) {
                            item(key = "cached-banner") {
                                CachedBanner(lastUpdated = state.lastUpdated)
                            }
                        }

                        if (visible.isEmpty()) {
                            item(key = "empty") {
                                SuggestEmpty(
                                    filter = state.filter,
                                    onShowAll = { viewModel.setFilter(RuntimeFilter.ALL) },
                                    onAddShow = onAddShow,
                                )
                            }
                        }

                        itemsIndexed(
                            items = visible,
                            key = { _, show -> "suggest_${show.ids.trakt}" },
                        ) { index, show ->
                            SuggestCard(
                                rank = index + 1,
                                show = show,
                                onClick = { onOpenShow(show.ids.trakt) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

@Composable
private fun SuggestHeader(
    filter: RuntimeFilter,
    onFilterChange: (RuntimeFilter) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 8.dp),
    ) {
        Text(
            text = "FROM YOUR WATCHLIST",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.8.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Suggested",
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Ranked by Trakt rating, weighted by number of votes",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        RuntimeFilterToggle(selected = filter, onSelect = onFilterChange)
    }
}

@Composable
private fun RuntimeFilterToggle(
    selected: RuntimeFilter,
    onSelect: (RuntimeFilter) -> Unit,
) {
    val zen = LocalZenColors.current
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(zen.mutedFill)
            .border(1.dp, zen.glassBorder, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RuntimeFilter.entries.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .then(
                        if (isSelected) Modifier.background(zen.iridescentBrush) else Modifier,
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(option) },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) zen.onAccent else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SuggestEmpty(
    filter: RuntimeFilter,
    onShowAll: () -> Unit,
    onAddShow: () -> Unit,
) {
    if (filter == RuntimeFilter.ALL) {
        EmptyState(
            icon = Icons.Outlined.AutoAwesome,
            title = "Your watchlist is empty",
            message = "Add shows to your Trakt watchlist and the best rated ones " +
                "will be suggested here.",
            action = { Button(onClick = onAddShow) { Text("Add a show") } },
        )
    } else {
        EmptyState(
            icon = Icons.Outlined.AutoAwesome,
            title = "Nothing ${filter.label.lowercase(Locale.getDefault())}",
            message = "No watchlist show has episodes this short.",
            action = { Button(onClick = onShowAll) { Text("Show all") } },
        )
    }
}

@Composable
private fun SuggestCard(
    rank: Int,
    show: Show,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PosterImage(
                show = show,
                modifier = Modifier
                    .width(64.dp)
                    .height(96.dp),
                cornerRadius = 14.dp,
            )

            Spacer(Modifier.width(13.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = "#$rank  ${show.title}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                RatingLine(show)
                Spacer(Modifier.height(4.dp))
                ServiceLine(
                    network = show.network,
                    prefix = show.year?.toString(),
                )
                val genres = show.genres.take(3)
                if (genres.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = genres.joinToString(" · ") { genre ->
                            genre.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .size(24.dp),
            )
        }
    }
}

@Composable
private fun RatingLine(show: Show) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Outlined.Star,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = ratingLabel(show),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
        )
    }
}

internal fun ratingLabel(show: Show): String {
    val parts = mutableListOf<String>()
    val rating = show.rating?.takeIf { it > 0.0 }
    parts += if (rating != null) {
        String.format(Locale.getDefault(), "%.1f", rating) +
            (show.votes?.takeIf { it > 0 }?.let { " (${compactCount(it)} votes)" } ?: "")
    } else {
        "Not rated yet"
    }
    show.runtime?.takeIf { it > 0 }?.let { parts += "$it min" }
    return parts.joinToString(" · ")
}

internal fun compactCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", count / 1_000_000.0)
    count >= 10_000 -> "${count / 1_000}k"
    count >= 1_000 -> String.format(Locale.getDefault(), "%.1fk", count / 1_000.0)
    else -> count.toString()
}
