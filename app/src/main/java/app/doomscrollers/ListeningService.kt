package app.doomscrollers

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val RUN = "run"
private const val START = "start"
private const val STOP = "stop"
private const val MUTE = "mute"
private const val RESUME = "resume"
private const val CHANNEL = "listening"
internal fun Context.notificationControlsEnabled(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

private const val NOTIFICATION = 1
private const val RESTART = "Listening stopped. Open the app and start again."

internal fun MainActivity.startListening() {
    if (!unlocked() || !hasMic() || app.gestures.value == null || isFinishing) return
    if (app.session.mode != Mode.STOPPED) return
    app.session.start()
    try {
        startForegroundService(Intent(this, ListeningService::class.java).setAction(START)
            .putExtra(RUN, app.session.state.value.run))
    } catch (_: RuntimeException) {
        app.session.fail(RESTART)
    }
}

class ListeningService : Service() {
    private val scope = CoroutineScope(Job() + Dispatchers.Main.immediate)
    private val session get() = app.session
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private var owner = -1L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF || !unlocked()) session.suspendForLock()
            else session.unlock()
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Listening controls", NotificationManager.IMPORTANCE_LOW),
        )
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val run = intent?.getLongExtra(RUN, -1) ?: -1
        if (run != session.state.value.run || session.mode == Mode.STOPPED) {
            if (owner < 0 || session.mode == Mode.STOPPED) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == START) {
            scope.coroutineContext.cancelChildren()
            owner = run
            try {
                val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                ServiceCompat.startForeground(this, NOTIFICATION, notification(Mode.STARTING), type)
            } catch (_: RuntimeException) {
                session.fail(RESTART)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            if (!unlocked()) session.suspendForLock()
            scope.launch { watchSession(run) }
        } else if (run != owner) {
            if (owner < 0) stopSelf(startId)
        } else when (intent?.action) {
            MUTE -> if (session.mode == Mode.LISTENING) session.toggleMute()
            RESUME -> if (session.mode == Mode.MUTED && unlocked()) session.toggleMute()
            STOP -> session.stop()
        }
        return START_NOT_STICKY
    }

    private suspend fun watchSession(run: Long): Unit = coroutineScope {
        var recording: Job? = null
        var input: Long? = null
        launch {
            app.preferences.settings.map { it?.getOrNull()?.speech }.distinctUntilChanged().drop(1).collect {
                if (session.state.value.run == run) session.restartInput()
            }
        }
        launch {
            app.preferences.settings.map { value ->
                value?.getOrNull()?.let { it.commands to it.jev }
            }.distinctUntilChanged().drop(1).collect {
                if (session.state.value.run == run) session.interrupt()
            }
        }
        session.state.collect { state ->
            if (state.run != run) return@collect
            if (input != state.input) {
                recording?.cancel()
                input = state.input
                recording = state.input?.let { id -> launch { capture(id) } }
            }
            if (state.mode == Mode.STOPPED) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                notifications.notify(NOTIFICATION, notification(state.mode))
            }
        }
    }

    private suspend fun capture(input: Long) {
        var problem = "Couldn’t open the speech model. Check available storage and try again."
        try {
            withContext(Dispatchers.IO) {
                // A fast stop/start may overlap the previous service's cleanup.
                inputLock.withLock {
                    val options = checkNotNull(app.preferences.settings.value?.getOrNull()).speech
                    app.models.open(options).use { stream ->
                        ensureActive()
                        problem = "Microphone unavailable. Check access, close other recorders and start again."
                        listen(input, stream, options)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (session.state.value.input == input) session.fail(problem)
        } catch (_: LinkageError) {
            if (session.state.value.input == input) session.fail("This device can’t load the speech engine.")
        }
    }

    private suspend fun listen(input: Long, stream: VoiceStream, options: SpeechOptions) {
        val commands = VoiceCommands(app, input)
        val readings = PlaybackReadings()
        var previous: MicStatus? = null
        record(options) { audio, status, captured ->
            if (session.state.value.input != input) throw CancellationException()
            if (!unlocked()) {
                withContext(Dispatchers.Main) {
                    if (session.state.value.input == input) session.suspendForLock()
                }
                return@record
            }
            val line = stream.accept(audio)
            readings.observe(status.speakerPlayback, stream.speaking, status.level, audio.size)
            // The recorder creates a fresh snapshot twice a second.
            val updates = stream.debugUpdates
            if (line == null && previous === status && updates.isEmpty()) return@record
            withContext(Dispatchers.Main) {
                if (session.state.value.input != input) return@withContext
                session.voiceLog?.let { log ->
                    updates.forEachIndexed { index, update ->
                        log.observe(update.text, update.isComplete, index == updates.lastIndex)
                    }
                }
                if (previous !== status) {
                    previous = status
                    session.audio.value = status.copy(
                        playbackSeconds = readings.samples / SAMPLE_RATE,
                        speechPercent = readings.speechPercent,
                        playbackPeak = readings.peak,
                    )
                }
                session.listening(input)
                if (line != null) commands.receive(line, captured)
            }
        }
    }

    private fun notification(mode: Mode): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val home = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        fun action(key: String, title: String): Notification.Action {
            val intent = Intent(this, ListeningService::class.java).setAction(key).putExtra(RUN, owner)
            return Notification.Action.Builder(null, title, PendingIntent.getService(this, owner.toInt(), intent, flags)).build()
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (mode == Mode.LISTENING) R.drawable.ic_mic else R.drawable.ic_mic_off)
            .setContentTitle("Doomscrollers")
            .setContentText(mode.label)
            .setContentIntent(home)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                if (mode == Mode.LISTENING) addAction(action(MUTE, "Mute"))
                if (mode == Mode.MUTED) addAction(action(RESUME, "Resume"))
                addAction(action(STOP, "Stop"))
            }.build()
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(screen)
        if (session.state.value.run == owner) session.stop()
        super.onDestroy()
    }

    private companion object {
        val inputLock = Mutex()
    }
}
