package bot.dusk.nativeapp.ui.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import bot.dusk.nativeapp.R
import bot.dusk.nativeapp.protocol.Bot

/** The pinned bots of the workspace in front, as the launcher's long-press shortcuts, each opening its chat. */
fun publishShortcuts(context: Context, bots: List<Bot>) {
    val room = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceIn(0, 4)
    val shortcuts = bots.filter { it.name.isNotBlank() }.take(room).mapIndexed { rank, bot ->
        ShortcutInfoCompat.Builder(context, "bot-${bot.id}")
            .setShortLabel(bot.name.take(25))
            .setLongLabel("Chat with ${bot.name}".take(45))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("duskbot://open?bot=${Uri.encode(bot.id)}")).setPackage(context.packageName))
            .setRank(rank)
            .build()
    }
    runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
}
