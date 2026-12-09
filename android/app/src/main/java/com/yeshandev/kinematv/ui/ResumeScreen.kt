package com.yeshandev.kinematv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.yeshandev.kinematv.KinemaApp
import com.yeshandev.kinematv.R
import com.yeshandev.kinematv.data.episodeLabel
import com.yeshandev.kinematv.data.resumePoint
import com.yeshandev.kinematv.data.timeLeft
import com.yeshandev.kinematv.model.Kind
import com.yeshandev.kinematv.model.PlayTarget
import com.yeshandev.kinematv.model.TitleDetail
import com.yeshandev.kinematv.model.TitleRef

/**
 * Continue watching: the player's Back panel before playing, so OK on the card and OK
 * again resumes. It needs only the title and the episode's season, not the whole show;
 * Episodes and more opens the title page for the rest.
 */
@Composable
fun ResumeScreen(
    app: KinemaApp,
    ref: TitleRef,
    onPlay: (target: PlayTarget, fromStart: Boolean) -> Unit,
    /** The title page, in place of this screen: Back from there (or from an episode played there) goes home, not here. */
    onTitle: () -> Unit,
) {
    val library by app.library.state.collectAsState()
    // Where to carry on, fixed when the screen opens: back from the player, the same
    // episode stays here (finished or not), with its next episode.
    val start = remember(ref.id) { library.resumePoint(ref.id) }
    if (start == null) {
        // Nothing unfinished any more (finished on another screen): the title page instead.
        LaunchedEffect(ref.id) { onTitle() }
        return
    }
    val target = PlayTarget(ref, start.season, start.episode)
    var detail by remember { mutableStateOf<TitleDetail?>(null) }
    LaunchedEffect(ref.id) {
        detail = runCatching { app.catalog.around(ref, target.season, target.episode) }.getOrNull()
    }
    val d = detail
    val episode = d?.episodes?.firstOrNull { it.season == target.season && it.episode == target.episode }
    val next = if (target.season != null && target.episode != null) d?.episodeAfter(target.season, target.episode) else null
    val nextTarget = next?.let { PlayTarget(ref, it.season, it.episode) }
    val progress = library.entry(ref.id, target.season, target.episode)
    val resumable = progress != null && !progress.watched && progress.positionMs > 0
    val fraction = progress?.takeIf { resumable }?.durationMs?.takeIf { it > 0 }?.let { (progress.positionMs.toFloat() / it).coerceIn(0f, 1f) }
    val left = progress?.takeIf { resumable }?.durationMs?.let { timeLeft((it - progress.positionMs).coerceAtLeast(0)) }
    val facts = listOfNotNull(ref.year, d?.runtime?.takeIf { episode == null }, d?.rating, d?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null })
    val about = episode?.overview ?: d?.description
    val label = episodeLabel(target.season, target.episode)

    val first = remember { FocusRequester() }
    // The first action has focus; it changes once the details say whether there is a next episode.
    LaunchedEffect(resumable, nextTarget != null) { runCatching { first.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Palette.background)) {
        d?.background?.let {
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.94f),
                    0.42f to Color.Black.copy(alpha = 0.82f),
                    0.7f to Color.Transparent,
                ),
            ),
        )
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.46f).padding(start = 48.dp, top = 36.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(ref.name, style = MaterialTheme.typography.displaySmall, color = Palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            episodeLine(target, d)?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = Palette.text) }
            if (about != null) {
                Text(about, style = MaterialTheme.typography.bodyMedium, color = Palette.text.copy(alpha = 0.9f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            if (fraction != null && left != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)) {
                    ProgressLine(fraction, Modifier.width(160.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(left, style = MaterialTheme.typography.bodySmall, color = Palette.muted)
                }
            }
            // Finished here (back from the player): the next episode comes first.
            val nextFirst = !resumable && nextTarget != null
            if (resumable) {
                PanelAction(R.drawable.ic_play, listOfNotNull("Resume", label).joinToString("  ·  "), { onPlay(target, false) }, Modifier.focusRequester(first))
            }
            if (nextFirst) {
                PanelAction(R.drawable.ic_skip_next, "Next episode  ·  ${episodeLabel(nextTarget!!.season, nextTarget.episode)}", { onPlay(nextTarget, false) }, Modifier.focusRequester(first))
            }
            PanelAction(
                R.drawable.ic_restart,
                "Play from beginning",
                { onPlay(target, true) },
                if (!resumable && !nextFirst) Modifier.focusRequester(first) else Modifier,
            )
            PanelAction(R.drawable.ic_info, if (ref.kind == Kind.Series) "Episodes and more" else "More about this film", { onTitle() })
            if (nextTarget != null && !nextFirst) {
                PanelAction(R.drawable.ic_skip_next, "Next episode  ·  ${episodeLabel(nextTarget.season, nextTarget.episode)}", { onPlay(nextTarget, false) })
            }
        }
    }
}
