package bot.dusk.nativeapp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class DuskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_BOTS, "Bot activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A bot finished, asked you something or needs approval"
            })
        }
    }

    companion object {
        const val CHANNEL_BOTS = "bots"
    }
}
