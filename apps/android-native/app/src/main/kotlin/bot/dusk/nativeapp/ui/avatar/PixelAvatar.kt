package bot.dusk.nativeapp.ui.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.theme.mix

enum class Mood { Idle, Working, Waiting, Sleeping }

object Avatars {
    val bodies: List<String> get() = AvatarData.names.keys.toList()
    fun name(body: String) = AvatarData.names[body] ?: body

    /** shared/body-migration.ts duskBody: older and costume bodies become today's. */
    fun body(value: String?): String = when {
        value == null -> AvatarData.DEFAULT_BODY
        AvatarData.names.containsKey(value) -> value
        else -> AvatarData.legacy[value] ?: AvatarData.DEFAULT_BODY
    }

    internal fun still(body: String, mood: Mood): Still {
        val set = when (mood) { Mood.Idle -> AvatarData.idle; Mood.Working -> AvatarData.working; Mood.Waiting -> AvatarData.waiting; Mood.Sleeping -> AvatarData.sleeping }
        return set[body(body)] ?: AvatarData.idle.getValue(AvatarData.DEFAULT_BODY)
    }
}

private class Parsed(val grid: Int, val body: Path, val eyes: Path)

@Composable
fun PixelSprite(body: String?, color: Color, modifier: Modifier = Modifier, mood: Mood = Mood.Idle, eyes: Color = Color.White) {
    val parsed = remember(body, mood) {
        val still = Avatars.still(body ?: AvatarData.DEFAULT_BODY, mood)
        Parsed(still.grid, PathParser().parsePathString(still.body).toPath(), PathParser().parsePathString(still.eyes).toPath())
    }
    Canvas(modifier) {
        val unit = size.minDimension / parsed.grid
        val offset = (size.width - unit * parsed.grid) / 2
        translate(offset, (size.height - unit * parsed.grid) / 2) {
            scale(unit, unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(parsed.body, color)
                drawPath(parsed.eyes, eyes)
            }
        }
    }
}

/** A bot's face on its own tinted squircle, as the concepts draw it in lists and tiles. */
@Composable
fun BotAvatar(name: String, body: String?, color: String?, size: Dp, modifier: Modifier = Modifier, mood: Mood = Mood.Idle) {
    val tint = BotColors.of(color)
    val dusk = LocalDusk.current
    val ground = if (dusk.dark) mix(tint, Color(0xFF0B0B0C), 0.26f) else mix(tint, Color.White, 0.18f)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.34f))
            .background(ground)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        PixelSprite(body, tint, Modifier.size(size * 0.66f), mood)
    }
}
