package io.github.idea90.cordial.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

// Librecord's animations. They follow Android's animation speed, and switch off with it.

private const val ENTER_MS = 220
private const val EXIT_MS = 140

/** Slides and fades between screens: deeper ones come from the right, going back returns them there. */
@Composable
internal fun ScreenTransition(route: String?, depth: Int, content: @Composable (String?) -> Unit) {
    AnimatedContent(
        depth to route,
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        transitionSpec = {
            val way = targetState.first.compareTo(initialState.first)
            val enter = fadeIn(tween(ENTER_MS)) + slideInHorizontally(tween(ENTER_MS, easing = FastOutSlowInEasing)) { it / 8 * way }
            val exit = fadeOut(tween(EXIT_MS)) + slideOutHorizontally(tween(ENTER_MS, easing = FastOutSlowInEasing)) { -it / 8 * way }
            (enter togetherWith exit).using(null)
        },
        contentKey = { it.second },
        label = "screen",
    ) { (_, r) -> content(r) }
}

/** A gentle rise and fade, for a pane whose content is swapped in place. */
internal fun <T> AnimatedContentTransitionScope<T>.riseAndFade(): ContentTransform =
    (fadeIn(tween(ENTER_MS)) + slideInVertically(tween(ENTER_MS, easing = FastOutSlowInEasing)) { it / 24 })
        .togetherWith(fadeOut(tween(EXIT_MS))).using(null)

/** Full-height screens that come up over everything, like a call. */
internal val coverEnter = slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(ENTER_MS))
internal val coverExit = slideOutVertically(tween(ENTER_MS, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(EXIT_MS + 40))

/** Small bars at the bottom. */
internal val barEnter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(ENTER_MS))
internal val barExit = slideOutVertically(tween(ENTER_MS)) { it } + fadeOut(tween(EXIT_MS))

/** The newest value that wasn't null, so something fading out still has content to show. */
@Composable
internal fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

/** Plays once when the item first appears: it rises into place and fades in. */
@Composable
internal fun Modifier.riseIn(play: Boolean): Modifier {
    val at = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(Unit) { if (at.value < 1f) at.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }
    return graphicsLayer {
        alpha = at.value.coerceIn(0f, 1f)
        translationY = (1f - at.value) * 28f * density
    }
}

/** Rings that spread out behind [content], for a call that's ringing. */
@Composable
internal fun RingingPulse(color: Color, content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "ringing")
    Box(contentAlignment = Alignment.Center) {
        for (i in 0..1) {
            val p by t.animateFloat(
                0f, 1f,
                infiniteRepeatable(tween(1800), RepeatMode.Restart, androidx.compose.animation.core.StartOffset(i * 900)),
                label = "ring$i",
            )
            Box(
                Modifier.matchParentSize().graphicsLayer {
                    scaleX = 1f + p * 0.7f; scaleY = scaleX
                    alpha = (1f - p) * 0.35f
                }.background(color, CircleShape)
            )
        }
        content()
    }
}
