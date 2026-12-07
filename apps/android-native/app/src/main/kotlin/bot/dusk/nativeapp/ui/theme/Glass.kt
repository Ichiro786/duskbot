package bot.dusk.nativeapp.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeEffectScope
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.hazeEffect

/** Blurs a downscaled copy of the backdrop: the same look at a large radius, for a fraction of the work each frame. */
@OptIn(ExperimentalHazeApi::class)
val LowResolution: HazeEffectScope.() -> Unit = { inputScale = HazeInputScale.Auto }

private val FullResolution: HazeEffectScope.() -> Unit = {}

val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** True under a live picture (the bot's browser or computer), whose glass is blurred at full resolution. */
val LocalLiveBackdrop = staticCompositionLocalOf { false }

/** Real backdrop blur of whatever the nearest `hazeSource` draws behind it (RenderEffect on API 31+); older phones get the tint alone. */
@Composable
fun Modifier.glass(shape: Shape, elevated: Boolean = true): Modifier {
    val tokens = LocalDusk.current
    val haze = LocalHaze.current
    val live = LocalLiveBackdrop.current
    val base = if (elevated) this.shadow(18.dp, shape, ambientColor = tokens.glassShadow, spotColor = tokens.glassShadow) else this
    val clipped = base.clip(shape)
    val blurred = if (haze != null) clipped.hazeEffect(
        state = haze,
        style = HazeStyle(
            backgroundColor = tokens.glassTint.copy(alpha = 1f),
            tints = listOf(HazeTint(tokens.glassTint)),
            blurRadius = 22.dp,
            noiseFactor = 0f,
            fallbackTint = HazeTint(tokens.glassTint.copy(alpha = 0.94f)),
        ),
        block = if (live) FullResolution else LowResolution,
    ) else clipped.background(tokens.glassTint.copy(alpha = 0.94f))
    return blurred.border(1.dp, tokens.glassBorder, shape)
}
