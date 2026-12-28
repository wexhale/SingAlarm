package com.singalarm.system

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.net.Uri
import com.singalarm.audio.MelodyTemplate
import com.singalarm.audio.StreamingSingingMatcher
import com.singalarm.audio.PlaybackAnchor
import android.os.*
import com.singalarm.R
import com.singalarm.data.Alarm
import com.singalarm.data.AlarmSoundType
import com.singalarm.data.BuiltinRingtone
import com.singalarm.data.BuiltinRingtones
import com.singalarm.data.SILENT_RING_URI
import com.singalarm.data.normalizeForRinging
import com.singalarm.data.soundType

internal const val RING_CHANNEL_ID = "ring"

internal fun NotificationManager.ensureRingChannel(context: Context): NotificationChannel {
    val name = context.getString(R.string.channel_ring_name)
    val existing = getNotificationChannel(RING_CHANNEL_ID)
    if (existing != null && existing.name == name) return existing
    createNotificationChannel(NotificationChannel(RING_CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
        setBypassDnd(true)
        enableVibration(false)
        setSound(null, null)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    })
    return getNotificationChannel(RING_CHANNEL_ID)
}

internal const val RESUME_QUEUED_RING = "com.singalarm.RESUME_QUEUED_RING"
private const val BLOCKED_RING_NOTIFICATION = 43

internal fun notifyBlockedRing(context: Context, alarm: Alarm) {
    val localized = AppLanguage.wrapContext(context)
    val manager = localized.getSystemService(NotificationManager::class.java)
    try {
        if (!manager.areNotificationsEnabled() || manager.ensureRingChannel(localized).importance == NotificationManager.IMPORTANCE_NONE) return
        val show = PendingIntent.getActivity(localized, 0,
            Intent(localized, RingActivity::class.java).setAction(RESUME_QUEUED_RING)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(localized, RING_CHANNEL_ID).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(alarm.label.ifBlank { localized.getString(R.string.app_name) })
            .setContentText(localized.getString(R.string.notif_blocked_ring_text))
            .setCategory(Notification.CATEGORY_ALARM).setContentIntent(show).setAutoCancel(true)
        if (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()) notice.setFullScreenIntent(show, true)
        manager.notify(BLOCKED_RING_NOTIFICATION, notice.build())
        DiagnosticLog.record(
            context, DiagnosticLevel.WARN, "ring", "blocked_ring_notified",
            mapOf("id" to alarm.id, "fullScreenCap" to (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()))
        )
    } catch (e: RuntimeException) {
        android.util.Log.w("RingService", "无法显示响铃通知", e)
        DiagnosticLog.recordError(context, "ring", "blocked_ring_notify_failed", e, mapOf("id" to alarm.id))
    }
}

internal interface RingOutput {
    fun startVibration()
    fun stopVibration()
    fun requestFocus(): AudioFocusResult
    fun abandonFocus()
    fun startAudio(type: AlarmSoundType, uri: String)
    fun stopAudio()
}

internal class RingSoundController(private val output: RingOutput) {
    private var registered = false
    private var focused = false
    private var released = false
    private var audioStarted = false
    private var alarm: Alarm? = null
    var playable = false
        private set

    fun start(alarm: Alarm): RingSoundStatus {
        this.alarm = alarm
        if (alarm.vibration) output.startVibration()
        if (alarm.soundType == AlarmSoundType.SILENT) return RingSoundStatus.SILENT
        return requestPlayback()
    }

    private fun requestPlayback(): RingSoundStatus {
        val result = output.requestFocus()
        focused = result == AudioFocusResult.GRANTED
        registered = result != AudioFocusResult.FAILED
        playable = result != AudioFocusResult.DELAYED
        if (!playable) return RingSoundStatus.WAITING_DELAYED_FOCUS
        ensureAudio()
        return RingSoundStatus.PLAYING
    }

    private fun ensureAudio() {
        val current = alarm ?: return
        audioStarted = true
        output.startAudio(current.soundType, current.ringUri)
    }

    fun retryFocusIfNeeded(): RingSoundStatus? =
        if (!released && playable && !focused) requestPlayback() else null

    fun focusChanged(gained: Boolean) {
        if (released) return
        focused = gained
        playable = gained
        if (gained) ensureAudio()
    }

    fun release() {
        if (released) return
        released = true
        output.stopVibration()
        try {
            if (audioStarted) output.stopAudio()
        } finally {
            if (registered) output.abandonFocus()
        }
    }
}

internal class RingSound(
    val c: Context, val alarm: Alarm,
    private val active: () -> Boolean = { true },
    private val changed: (RingSoundStatus) -> Unit = {}
) : RingOutput, com.singalarm.audio.PlaybackClock {
    private val controller = RingSoundController(this)
    private var mediaPlayer: MediaPlayer? = null
    data class Position(val currentPosition: Int, val isPlaying: Boolean = true)
    val player: Position?
        get() = currentPositionMs()?.let { Position(it.toInt()) }
    @Volatile var original = true
        private set
    @Volatile private var anchor = PlaybackAnchor(0, 0, false, 0)
    override fun currentPositionMs(nowMonoNs: Long): Long? {
        val value = anchor
        if (!value.playing) return null
        val position = value.anchorPosMs + (nowMonoNs - value.anchorMonoNs).coerceAtLeast(0) / 1_000_000
        return if (value.durationMs > 0) position % value.durationMs else position
    }

    var status = ""
    private var released = false
    private var prepared = false
    private val vibrator = c.getSystemService(VibratorManager::class.java).defaultVibrator
    private val audio = c.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener { event ->
            if (!released && active()) {
                val gained = event == AudioManager.AUDIOFOCUS_GAIN
                controller.focusChanged(gained)
                if (!gained) {
                    if (prepared) updatePlayback()
                    changed(RingSoundStatus.PAUSED_FOCUS_LOSS)
                }
            }
        }.build()

    fun start() {
        val result = controller.start(alarm)
        if (result != RingSoundStatus.PLAYING) changed(result)
    }
    fun retryFocusIfNeeded() {
        if (controller.retryFocusIfNeeded() == RingSoundStatus.WAITING_DELAYED_FOCUS) {
            if (prepared) updatePlayback()
            changed(RingSoundStatus.WAITING_DELAYED_FOCUS)
        }
    }
    fun release() {
        released = true
        controller.release()
    }

    @Suppress("DEPRECATION")
    override fun startVibration() {
        val effect = VibrationEffect.createWaveform(longArrayOf(0,450,850),0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            vibrator.vibrate(effect, attributes)
        }
    }

    override fun stopVibration() = vibrator.cancel()
    override fun requestFocus(): AudioFocusResult = when (audio.requestAudioFocus(focus)) {
        AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> AudioFocusResult.GRANTED
        AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> AudioFocusResult.DELAYED
        else -> AudioFocusResult.FAILED
    }
    override fun abandonFocus() { audio.abandonAudioFocusRequest(focus) }

    override fun startAudio(type: AlarmSoundType, uri: String) {
        if (mediaPlayer != null) {
            if (prepared && mediaPlayer?.isPlaying == false) updatePlayback()
            return
        }
        val builtin = BuiltinRingtones.resolveOrDefault(uri)
        if (type == AlarmSoundType.SYSTEM_DEFAULT || builtin != null) {
            original = true
            prepareBuiltin(builtin ?: BuiltinRingtones.default, fallback = false)
            return
        }
        val unlocked = c.getSystemService(UserManager::class.java).isUserUnlocked
        if (unlocked) {
            original = true
            prepareCustom(Uri.parse(uri))
        } else {
            original = false
            prepareBuiltin(BuiltinRingtones.default, fallback = true)
        }
    }

    private fun osDefaultUri(): Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    private fun prepareCustom(uri: Uri) {
        preparePlayer(
            configure = { it.setDataSource(c, uri) },
            onFailed = {
                original = false
                status = c.getString(R.string.ring_sound_fallback_builtin, BuiltinRingtones.default.displayName(c))
                prepareBuiltin(BuiltinRingtones.default, fallback = true)
            }
        )
    }

    private fun prepareBuiltin(item: BuiltinRingtone, fallback: Boolean) {
        preparePlayer(
            configure = {
                check(BuiltinRingtones.applyDataSource(c, it, item.uri))
            },
            onFailed = {
                original = false
                if (!fallback) status = c.getString(R.string.ring_sound_fallback_system)
                prepareOsFallback()
            }
        )
    }

    private fun prepareOsFallback() {
        val uri = osDefaultUri()
        if (uri == null) {
            markFailed()
            return
        }
        preparePlayer(configure = { it.setDataSource(c, uri) }, onFailed = ::markFailed)
    }

    private fun markFailed() {
        stopAudio()
        original = false
        status = c.getString(R.string.ring_sound_play_failed)
        startVibration()
        changed(RingSoundStatus.FAILED)
    }

    private fun preparePlayer(configure: (MediaPlayer) -> Unit, onFailed: () -> Unit) {
        fun failed() {
            stopAudio()
            onFailed()
        }
        try {
            val p = MediaPlayer()
            mediaPlayer = p
            p.setAudioAttributes(attributes)
            configure(p)
            p.isLooping = true
            p.setOnErrorListener { source, _, _ ->
                if (active() && !released && source === mediaPlayer) failed()
                true
            }
            p.setOnPreparedListener { source ->
                if (active() && !released && source === mediaPlayer) {
                    prepared = true
                    updatePlayback()
                }
            }
            p.prepareAsync()
        } catch (_: Exception) { failed() }
    }

    private fun updatePlayback() {
        val p = mediaPlayer ?: return
        val playable = controller.playable
        if (playable) p.start() else if (p.isPlaying) p.pause()
        anchor = PlaybackAnchor(p.currentPosition.toLong(), System.nanoTime(), playable, p.duration.toLong())
        if (playable) changed(if (original) RingSoundStatus.PLAYING else RingSoundStatus.FALLBACK_DEFAULT)
    }

    override fun stopAudio() {
        anchor = anchor.copy(playing = false)
        prepared = false
        val p = mediaPlayer
        mediaPlayer = null
        p?.release()
    }
}

class RingService : Service() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrapContext(newBase))
    }
    companion object { internal var current: RingService? = null }
    internal var sound: RingSound? = null
    internal var session = ""
    internal var totalMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var timeout: Runnable? = null
    private lateinit var duration: SessionDuration
    private val queue by lazy { RingQueue(index()) }
    private var startedAt = 0L
    private val capture = SingingCapture<CaptureLoop> { it.requestStop() }
    internal var voiceSamples: Pair<Long, ShortArray>? = null
        private set
    private var singingMessage = ""
    private var emphasizeForceClose = false
    @Volatile private var challenge = false
    @Volatile private var soundState = RingSoundStatus.SILENT
    private var ringVisible = false
    private val visibility = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(a: Activity) {
            if (a is RingActivity) {
                ringVisible = true
                sound?.retryFocusIfNeeded()
            }
        }
        override fun onActivityStopped(a: Activity) { if (a is RingActivity) ringVisible = false }
        override fun onActivityCreated(a: Activity, state: Bundle?) {}
        override fun onActivitySaveInstanceState(a: Activity, state: Bundle) {}
        override fun onActivityResumed(a: Activity) { if (a is RingActivity) sound?.retryFocusIfNeeded() }
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
    private var snoozes = 0
    override fun onBind(i:Intent?) = null
    override fun onCreate() {
        super.onCreate()
        DiagnosticLog.installCrashHandler(applicationContext)
        current = this
        application.registerActivityLifecycleCallbacks(visibility)
        DiagnosticLog.record(this, DiagnosticLevel.INFO, "ring_service", "on_create")
    }
    private fun promoteForeground(notification: Notification, alarm: Alarm?): Boolean = try {
        startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        DiagnosticLog.record(this, DiagnosticLevel.INFO, "ring_service", "promote_fgs_ok", mapOf("id" to (alarm?.id ?: -1L)))
        true
    } catch (e: RuntimeException) {
        android.util.Log.w("RingService", "系统限制前台响铃", e)
        DiagnosticLog.recordError(this, "ring_service", "promote_fgs_blocked", e, mapOf("id" to (alarm?.id ?: -1L)))
        alarm?.let { notifyBlockedRing(this, it) }
        stopSelf()
        false
    }

    private fun notification(a:Alarm, fullScreen: Boolean, singingStarted: Boolean = capture.started): Notification {
        val nm=getSystemService(NotificationManager::class.java)
        nm.ensureRingChannel(this)
        val show=PendingIntent.getActivity(this,0,Intent(this,RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,RING_CHANNEL_ID).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(a.label.ifBlank { getString(R.string.app_name) }).setContentText(when {
                singingStarted -> getString(R.string.notif_ring_singing)
                a.singing -> getString(R.string.notif_ring_slide_sing)
                else -> getString(R.string.notif_ring_slide_dismiss)
            })
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                val canFsi = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
                if (fullScreen && canFsi) setFullScreenIntent(show, true)
                if (fullScreen) {
                    DiagnosticLog.record(
                        this@RingService, DiagnosticLevel.INFO, "ring_service", "notification_fsi",
                        mapOf("id" to a.id, "canFsi" to canFsi, "chImportance" to (nm.getNotificationChannel(RING_CHANNEL_ID)?.importance ?: -1))
                    )
                }
            }
            .setOnlyAlertOnce(!fullScreen).setContentIntent(show).setOngoing(true).build()
    }
    @Suppress("DEPRECATION")
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val alarm = if (Build.VERSION.SDK_INT >= 33) i?.getSerializableExtra("alarm", Alarm::class.java)
            else i?.getSerializableExtra("alarm") as? Alarm
        val rows = queue.edit { records ->
            records.removeAll { it.sessionKey != index().getString("activeRing", null) && !AlarmScheduler.mayRing(this, it.alarmSnapshot) }
            if (alarm != null && i != null && AlarmScheduler.mayRing(this, alarm)) records.add(queueRecord(alarm, i.getLongExtra("at", 0),
                i.getIntExtra("count", 0).coerceAtLeast(0)))
        }
        if (sound == null) {
            if (rows.isEmpty() && !promoteForeground(notification(Alarm(), fullScreen = false), null)) return START_NOT_STICKY
            advance(rows)
        }
        DiagnosticLog.record(
            this, DiagnosticLevel.INFO, "ring_service", "start_cmd",
            mapOf("hasAlarmExtra" to (alarm != null), "queueSize" to rows.size, "hasSound" to (sound != null))
        )
        return START_STICKY
    }

    private fun advance(rows: List<RingQueueRecord>) {
        val row = synchronized(AlarmScheduler) {
            val active = index().getString("activeRing", null)
            rows.firstOrNull { it.sessionKey == active } ?: rows.firstOrNull {
                AlarmScheduler.mayRing(this, it.alarmSnapshot)
            }?.also { next ->
                val alarm = next.alarmSnapshot
                val locked = !com.singalarm.data.StorageEnvironment.isUserUnlockedSafe(this)
                if (!locked && alarm.singing && alarm.ringUri != SILENT_RING_URI) {
                    val dest = sessionTemplate(this, next.sessionKey)
                    if (BuiltinRingtones.isBuiltinOrDefault(alarm.ringUri)) {
                        BuiltinRingtones.copyTemplateTo(this, alarm.ringUri, dest)
                    } else {
                        val source = com.singalarm.data.Prefs.template(this, alarm.ringUri)
                        if (source.isFile) source.copyTo(dest, overwrite = true)
                    }
                }
                check(index().edit().putString("activeRing", next.sessionKey)
                    .putString("activeMedia", alarm.ringUri).putBoolean("lockedRing", locked).commit())
            }
        }
        if (row == null) {
            RingSessionBus.publish(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val key = row.sessionKey
        val a = row.alarmSnapshot.sessionAlarm(index().getBoolean("lockedRing", false))
        session = key
        totalMs = row.accumulatedMs
        snoozes = row.tries
        startedAt = System.currentTimeMillis()
        val remaining = if (row.endEpochFallback > 0)
            minOf(row.remainingDurationMs, (row.endEpochFallback - startedAt).coerceAtLeast(0))
            else row.remainingDurationMs
        duration = SessionDuration(key, remaining)
        sound = RingSound(this, a, { session == key }) { state ->
            if (session == key) {
                soundState = state
                setTimer(key, state != RingSoundStatus.WAITING_DELAYED_FOCUS && state != RingSoundStatus.PAUSED_FOCUS_LOSS)
                publish()
            }
        }
        soundState = RingSoundStatus.SILENT
        publish()
        if (!promoteForeground(notification(a, fullScreen = !ringVisible), a)) return
        getSystemService(NotificationManager::class.java).cancel(BLOCKED_RING_NOTIFICATION)
        setTimer(key, false)
        sound?.start()
    }

    private fun setTimer(key: String, running: Boolean) {
        val remaining = duration.update(key, running, SystemClock.elapsedRealtime()) ?: return
        timeout?.let { handler.removeCallbacks(it) }
        val timed = sound?.alarm?.durationSeconds ?: 0
        val end = if (running && timed > 0) System.currentTimeMillis() + remaining else 0L
        updateRecord { it.copy(remainingDurationMs = remaining, endEpochFallback = end) }
        if (running && timed > 0) {
            timeout = Runnable { finishSession(key, true) }.also { handler.postDelayed(it, remaining) }
        }
    }

    private fun updateRecord(transform: (RingQueueRecord) -> RingQueueRecord) {
        queue.edit { records ->
            val index = records.indexOfFirst { it.sessionKey == session }
            if (index >= 0) records[index] = transform(records[index])
        }
    }

    private fun publish() {
        val output = sound ?: return
        val a = output.alarm
        RingSessionBus.publish(ActiveRingSession(session, a.id, a.revision, a.label, a.ringUri,
            a.singing, a.targetSeconds, a.durationSeconds, a.snoozeSeconds, a.snoozeCount,
            snoozes, canSnooze(), totalMs, soundState, output.original, false, startedAt,
            capture.started, capture.active, singingMessage, emphasizeForceClose))
    }

    internal fun pauseChallenge(key: String, paused: Boolean) {
        if (session == key) challenge = paused
    }

    internal fun startSinging(key: String, template: MelodyTemplate, settings: SingingSettings) {
        val output = sound ?: return
        if (key != session || capture.started || !ringVisible) return
        val alarm = output.alarm
        if (!alarm.singing || !output.original || soundState != RingSoundStatus.PLAYING) {
            singingMessage = getString(R.string.ring_original_not_playing)
            emphasizeForceClose = true
            publish()
            return
        }
        val base = totalMs
        val remaining = alarm.targetSeconds * 1000L - base
        if (remaining <= 0) {
            finishSession(key)
            return
        }
        val loop = CaptureLoop { Microphone(StreamingSingingMatcher.SAMPLE_RATE) }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            DiagnosticLog.record(this, DiagnosticLevel.WARN, "singing", "mic_permission_missing", mapOf("id" to alarm.id))
            singingMessage = getString(R.string.ring_mic_not_granted)
            emphasizeForceClose = true
            publish()
            return
        }
        try {
            capture.begin(loop) {
                startForeground(42, notification(alarm, false, true),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            }
            DiagnosticLog.record(this, DiagnosticLevel.INFO, "singing", "fgs_mic_ok", mapOf("id" to alarm.id))
        } catch (e: RuntimeException) {
            DiagnosticLog.recordError(this, "singing", "fgs_mic_blocked", e, mapOf("id" to alarm.id))
            stopSinging()
            singingMessage = getString(R.string.ring_fgs_mic_restricted)
            emphasizeForceClose = true
            publish()
            return
        }
        val audio = getSystemService(AudioManager::class.java)
        val scorer = RingScorer(output, template, settings, remaining) {
            audio?.getStreamVolume(AudioManager.STREAM_ALARM) ?: -1
        }
        singingMessage = getString(R.string.ring_starting_mic)
        emphasizeForceClose = false
        publish()
        var firstBlock = true
        loop.start({ block ->
            val endNs = System.nanoTime()
            val rows = scorer.score(block, challenge || !output.original || soundState != RingSoundStatus.PLAYING)
            val row = rows.lastOrNull()
            val updateStatus = firstBlock || row != null
            handler.post {
                if (capture.owns(loop)) voiceSamples = endNs to block
                if (!updateStatus) return@post
                capture.onAudio(loop, row?.unlocked == true, {
                    singingMessage = row?.feedback(this@RingService) ?: getString(R.string.ring_singing_in_progress)
                    emphasizeForceClose = false
                    if (row != null) progress(key, base + row.totalMs)
                    publish()
                }, { finishSession(key) })
            }
            firstBlock = false
            row?.unlocked != true
        }, { handler.post {
            if (session == key && capture.owns(loop)) {
                DiagnosticLog.record(this, DiagnosticLevel.WARN, "singing", "recording_interrupted", mapOf("id" to alarm.id))
                stopSinging()
                singingMessage = getString(R.string.ring_recording_interrupted)
                emphasizeForceClose = true
                if (!promoteForeground(notification(alarm, false), alarm)) return@post
                publish()
            }
        } }, {})
    }

    private fun stopSinging() {
        capture.stop()
        voiceSamples = null
        singingMessage = ""
        emphasizeForceClose = false
        challenge = false
    }

    private fun progress(key: String, ms: Long) {
        if (key != session || ms <= totalMs || soundState != RingSoundStatus.PLAYING) return
        totalMs = ms
        updateRecord { it.copy(accumulatedMs = ms) }
        publish()
    }
    internal fun canSnooze() = sound?.alarm?.let {
        snoozes < it.snoozeCount && AlarmScheduler.mayRing(this, it)
    } == true
    internal fun snooze(key:String):Boolean {
        if(key!=session || !canSnooze()) return false
        val a=sound?.alarm ?: return false
        if(index().getString("alarm${a.id}",null)?.unpack()?.revision!=a.revision) return false
        val seconds = a.snoozeSeconds.coerceAtLeast(1)
        val at=System.currentTimeMillis()+seconds*1000L
        if(!AlarmScheduler.schedule(this,a,at,true,snoozes+1)) return false
        SnoozeNotification.show(this, a, at, seconds)
        finishSession(key)
        return true
    }
    internal fun finishSession(key:String,timedOut:Boolean=false) {
        if(key!=session || key.isEmpty()) return
        if(sound==null) return
        if(timedOut && snooze(key)) return
        timeout?.let { handler.removeCallbacks(it) }
        val rows = queue.edit { records -> records.removeAll { it.sessionKey == key } }
        stopSinging()
        sound?.release()
        sound = null
        session = ""
        if (com.singalarm.data.StorageEnvironment.isUserUnlockedSafe(this)) sessionTemplate(this, key).delete()
        sendBroadcast(Intent(this, AlarmReceiver::class.java).setAction("com.singalarm.RECONCILE"))
        advance(rows)
    }

    override fun onDestroy() {
        stopSinging()
        timeout?.let { handler.removeCallbacks(it) }
        sound?.release()
        sound = null
        session = ""
        current = null
        RingSessionBus.publish(null)
        application.unregisterActivityLifecycleCallbacks(visibility)
        super.onDestroy()
    }
}
