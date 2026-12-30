package com.coredj.dl

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import com.coredj.dl.ui.CoreDj

class App : Application() {
    val session by lazy { Session(this, Prefs(this), Vault(this), Storage(this)) }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW))
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val session = (application as App).session
        setContent {
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            val busy = session.items.isNotEmpty()
            LaunchedEffect(busy) {
                if (busy && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            CoreDj(session)
        }
    }
}

/** Keeps the app alive, with a notification, while downloads are unfinished. */
class DownloadService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        startForeground(1, notification(this, intent?.getStringExtra("text") ?: "Downloading"), type)
        if (intent?.getBooleanExtra("stop", false) == true) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "coredj:downloads").apply { acquire(6 * 3_600_000L) }
        return START_NOT_STICKY
    }

    /** Android 15 allows about six hours a day. Downloads carry on when the app is next opened. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        lock?.let { if (it.isHeld) it.release() }
        running = false
        super.onDestroy()
    }

    companion object {
        private var running = false
        private var shown = ""

        private fun notification(c: Context, text: String): Notification = Notification.Builder(c, "downloads")
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("CoreDJ")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()

        /** Starts, updates or stops the service to match the queue. */
        fun sync(c: Context, items: List<Item>) {
            val active = items.count { it.busy || it.status == Status.Saving }
            val waiting = items.count { it.status == Status.Waiting }
            if (active == 0) {
                // It must reach startForeground before stopping, so it is told to stop rather than stopped.
                if (running) try {
                    c.startService(Intent(c, DownloadService::class.java).putExtra("stop", true))
                } catch (e: IllegalStateException) {
                    c.stopService(Intent(c, DownloadService::class.java))
                }
                running = false
                shown = ""
                return
            }
            val text = "$active in progress" + if (waiting > 0) ", $waiting waiting" else ""
            if (running) {
                if (text != shown && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    c.getSystemService(NotificationManager::class.java).notify(1, notification(c, text))
                }
                shown = text
                return
            }
            try {
                ContextCompat.startForegroundService(c, Intent(c, DownloadService::class.java).putExtra("text", text))
                running = true
                shown = text
            } catch (e: IllegalStateException) {
                // Android won't start this from the background. The next download made on screen will.
                running = false
            }
        }
    }
}
