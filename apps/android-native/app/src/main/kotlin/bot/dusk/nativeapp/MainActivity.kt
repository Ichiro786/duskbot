package bot.dusk.nativeapp

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import bot.dusk.nativeapp.ui.AppRoot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent { AppRoot(model) }
        watchNotices()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let(model::handleLink)
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                if (!model.handleLink(text)) model.share(text)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun watchNotices() {
        val process = ProcessLifecycleOwner.get()
        process.lifecycleScope.launch {
            process.repeatOnLifecycle(Lifecycle.State.CREATED) {
                model.workspace.flatMapLatest { it?.notices ?: emptyFlow() }.collect { notice ->
                    if (process.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@collect
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@collect
                    val target = Uri.Builder().scheme("duskbot").authority("open").apply {
                        notice.botId?.let { appendQueryParameter("bot", it) }
                        notice.threadId?.let { appendQueryParameter("thread", it) }
                    }.build()
                    val open = PendingIntent.getActivity(
                        this@MainActivity, notice.hashCode(),
                        Intent(Intent.ACTION_VIEW, target, this@MainActivity, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    val built = NotificationCompat.Builder(this@MainActivity, DuskApp.CHANNEL_BOTS)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(notice.title)
                        .setContentText(notice.body)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build()
                    runCatching { NotificationManagerCompat.from(this@MainActivity).notify(notice.hashCode(), built) }
                }
            }
        }
    }
}
