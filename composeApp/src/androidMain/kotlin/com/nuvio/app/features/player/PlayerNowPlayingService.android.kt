package com.nuvio.app.features.player

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.IntentCompat
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.concurrent.ConflatedTaskDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal const val NOW_PLAYING_TAG = "NuvioNowPlaying"
internal const val NOW_PLAYING_CHANNEL_ID = "nuvio_playback"
internal const val NOW_PLAYING_NOTIFICATION_ID = 0x4E55
private const val ACTION_START_FOREGROUND = "com.nuvio.app.nowplaying.START_FOREGROUND"
private const val EXTRA_START_NOTIFICATION = "com.nuvio.app.nowplaying.START_NOTIFICATION"

class PlayerNowPlayingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START_FOREGROUND) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        // A delayed start must promote promptly, preferably with the live owner.
        // The parcel remains the fallback after all playback has been retired.
        val startNotification = PlayerNowPlayingServiceState.notification
            ?: IntentCompat.getParcelableExtra(intent, EXTRA_START_NOTIFICATION, Notification::class.java)
        if (startNotification == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val started = runCatching {
            startForeground(NOW_PLAYING_NOTIFICATION_ID, startNotification)
        }.onFailure { error ->
            Log.w(NOW_PLAYING_TAG, "Unable to promote playback service", error)
        }.isSuccess
        if (!started) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val currentNotification = PlayerNowPlayingServiceState.notification
        if (currentNotification == null) {
            stopSelf(startId)
        } else if (currentNotification !== startNotification) {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOW_PLAYING_NOTIFICATION_ID, currentNotification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        PlayerNowPlayingServiceController.onServiceDestroyed(applicationContext)
        super.onDestroy()
    }

    companion object {
        internal fun publish(context: Context, owner: Any, notification: Notification) {
            if (!AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled) return
            PlayerNowPlayingServiceController.publish(context.applicationContext, owner, notification)
        }

        internal fun hide(context: Context, owner: Any) {
            if (!AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled) return
            PlayerNowPlayingServiceController.hide(context.applicationContext, owner)
        }
    }
}

private sealed interface PlayerNowPlayingServiceCommand {
    data class Publish(
        val context: Context,
        val publication: OwnerBoundNowPlayingPublication.Entry<Notification>,
    ) : PlayerNowPlayingServiceCommand

    data class Hide(val context: Context) : PlayerNowPlayingServiceCommand
}

private object PlayerNowPlayingServiceController {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "NuvioNowPlayingService").apply { isDaemon = true }
    }
    private val startRequested = AtomicBoolean(false)
    private val commands = ConflatedTaskDispatcher<PlayerNowPlayingServiceCommand>(
        schedule = { task -> executor.execute(task) },
        consume = ::execute,
    )

    fun publish(context: Context, owner: Any, notification: Notification) {
        val publication = PlayerNowPlayingServiceState.publications.publish(owner, notification)
        commands.dispatch(PlayerNowPlayingServiceCommand.Publish(context, publication))
    }

    fun hide(context: Context, owner: Any) {
        if (!PlayerNowPlayingServiceState.publications.clear(owner)) return
        commands.dispatch(PlayerNowPlayingServiceCommand.Hide(context))
    }

    fun onServiceDestroyed(context: Context) {
        startRequested.set(false)
        val publication = PlayerNowPlayingServiceState.publications.current() ?: return
        commands.dispatch(PlayerNowPlayingServiceCommand.Publish(context, publication))
    }

    private fun execute(command: PlayerNowPlayingServiceCommand) {
        when (command) {
            is PlayerNowPlayingServiceCommand.Publish -> publishNow(command)
            is PlayerNowPlayingServiceCommand.Hide -> hideNow(command)
        }
    }

    private fun publishNow(command: PlayerNowPlayingServiceCommand.Publish) {
        val publication = command.publication
        if (PlayerNowPlayingServiceState.publications.current() !== publication) return
        if (startRequested.compareAndSet(false, true)) {
            val intent = Intent(command.context, PlayerNowPlayingService::class.java)
                .setAction(ACTION_START_FOREGROUND)
                .putExtra(EXTRA_START_NOTIFICATION, publication.value)
            val started = runCatching {
                startPlaybackService(command.context, intent)
            }.onFailure { error ->
                Log.w(NOW_PLAYING_TAG, "Unable to start playback service", error)
            }.isSuccess
            if (!started) {
                startRequested.set(false)
                return
            }
        }
        if (PlayerNowPlayingServiceState.publications.current() !== publication) return
        runCatching {
            command.context.getSystemService(NotificationManager::class.java)
                ?.notify(NOW_PLAYING_NOTIFICATION_ID, publication.value)
        }.onFailure { error ->
            Log.w(NOW_PLAYING_TAG, "Unable to publish playback notification", error)
        }
    }

    private fun startPlaybackService(context: Context, intent: Intent) {
        try {
            context.startService(intent)
        } catch (error: IllegalStateException) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) throw error
            context.startForegroundService(intent)
        }
    }

    private fun hideNow(command: PlayerNowPlayingServiceCommand.Hide) {
        if (PlayerNowPlayingServiceState.notification != null) return
        startRequested.set(false)
        runCatching {
            command.context.stopService(Intent(command.context, PlayerNowPlayingService::class.java))
        }.onFailure { error ->
            Log.w(NOW_PLAYING_TAG, "Unable to stop playback service", error)
        }
        runCatching {
            command.context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOW_PLAYING_NOTIFICATION_ID)
        }.onFailure { error ->
            Log.w(NOW_PLAYING_TAG, "Unable to hide playback notification", error)
        }
    }
}

/** One exact publication; a retired owner cannot clear its replacement. */
internal class OwnerBoundNowPlayingPublication<T : Any> {
    class Entry<T : Any>(val owner: Any, val value: T)

    private val latest = AtomicReference<Entry<T>?>(null)

    fun publish(owner: Any, value: T): Entry<T> = Entry(owner, value).also(latest::set)

    fun current(): Entry<T>? = latest.get()

    fun clear(owner: Any): Boolean {
        while (true) {
            // An empty state still permits the existing service cleanup path.
            val publication = latest.get() ?: return true
            if (publication.owner !== owner) return false
            if (latest.compareAndSet(publication, null)) return true
        }
    }
}

private object PlayerNowPlayingServiceState {
    val publications = OwnerBoundNowPlayingPublication<Notification>()
    val notification: Notification? get() = publications.current()?.value
}
