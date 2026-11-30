package com.singalarm.system

import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import com.singalarm.audio.PlaybackAnchor
import android.os.*
import com.singalarm.data.Alarm
import com.singalarm.data.Prefs
import com.singalarm.data.AlarmSoundType
import com.singalarm.data.normalizeForRinging
import com.singalarm.data.soundType

internal interface RingOutput {
    fun startVibration()
    fun stopVibration()
    fun requestFocus(): AudioFocusResult
    fun abandonFocus()
    fun startAudio(type: AlarmSoundType, uri: String)
    fun stopAudio()
}

internal class RingSoundController(private val output: RingOutput) {
    private var requestedFocus = false
    fun start(alarm: Alarm): RingSoundStatus {
        if (alarm.vibration) output.startVibration()
        if (alarm.soundType == AlarmSoundType.SILENT) return RingSoundStatus.SILENT
        requestedFocus = true
        return when (output.requestFocus()) {
            AudioFocusResult.GRANTED -> {
                output.startAudio(alarm.soundType, alarm.ringUri)
                RingSoundStatus.PLAYING
            }
            AudioFocusResult.DELAYED -> RingSoundStatus.WAITING_DELAYED_FOCUS
            AudioFocusResult.FAILED -> RingSoundStatus.FAILED
        }
    }

    fun release() {
        output.stopVibration()
        if (requestedFocus) {
            requestedFocus = false
            try { output.stopAudio() } finally { output.abandonFocus() }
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
    private var focused = false
    private var prepared = false
    private val vibrator = c.getSystemService(VibratorManager::class.java).defaultVibrator
    private val audio = c.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener { event ->
            if (!released && active()) {
                focused = event == AudioManager.AUDIOFOCUS_GAIN
                if (focused && mediaPlayer == null) startAudio(alarm.soundType, alarm.ringUri)
                else if (prepared) updatePlayback()
                if (!focused) changed(RingSoundStatus.PAUSED_FOCUS_LOSS)
            }
        }.build()

    fun start() {
        val result = controller.start(alarm)
        if (result != RingSoundStatus.PLAYING) changed(result)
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
        AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> AudioFocusResult.GRANTED.also { focused = true }
        AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> AudioFocusResult.DELAYED
        else -> AudioFocusResult.FAILED
    }
    override fun abandonFocus() { audio.abandonAudioFocusRequest(focus) }

    override fun startAudio(type: AlarmSoundType, uri: String) {
        val custom = type == AlarmSoundType.CUSTOM_AUDIO
        val unlocked = c.getSystemService(UserManager::class.java).isUserUnlocked
        original = !custom || unlocked
        if (custom && unlocked) prepare(Uri.parse(uri), true) else prepare(defaultUri(), false)
    }

    private fun defaultUri(): Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    private fun prepare(uri: Uri?, custom: Boolean) {
        fun failed() {
            stopAudio()
            original = false
            if (custom) {
                status = "原铃声不可读，使用系统铃声"
                prepare(defaultUri(), false)
            } else {
                status = "播放失败"
                startVibration()
                changed(RingSoundStatus.FAILED)
            }
        }
        if (uri == null) { failed(); return }
        try {
            val p = MediaPlayer()
            mediaPlayer = p
            p.setAudioAttributes(attributes)
            p.setDataSource(c, uri)
            p.isLooping = true
            val volume = runCatching { Prefs.shared(c).getInt("volume", 80) }.getOrDefault(80).coerceIn(0, 100) / 100f
            p.setVolume(volume, volume)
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
        if (focused) p.start() else if (p.isPlaying) p.pause()
        anchor = PlaybackAnchor(p.currentPosition.toLong(), System.nanoTime(), focused, p.duration.toLong())
        if (focused) changed(if (original) RingSoundStatus.PLAYING else RingSoundStatus.FALLBACK_DEFAULT)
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
    companion object { internal var current: RingService? = null }
    internal var sound: RingSound? = null
    internal var session = ""
    internal var totalMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var timeout: Runnable? = null
    private lateinit var duration: SessionDuration
    private val queue by lazy { RingQueue(index()) }
    private var startedAt = 0L
    private var soundState = RingSoundStatus.SILENT
    private var ringVisible = false
    private val visibility = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(a: Activity) { if (a is RingActivity) ringVisible = true }
        override fun onActivityStopped(a: Activity) { if (a is RingActivity) ringVisible = false }
        override fun onActivityCreated(a: Activity, state: Bundle?) {}
        override fun onActivitySaveInstanceState(a: Activity, state: Bundle) {}
        override fun onActivityResumed(a: Activity) {}
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
    private var snoozes = 0
    override fun onBind(i:Intent?) = null
    override fun onCreate() {
        super.onCreate()
        current = this
        application.registerActivityLifecycleCallbacks(visibility)
    }
    private fun notification(a:Alarm): Notification {
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ring","闹钟响铃",NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null,null); lockscreenVisibility=Notification.VISIBILITY_PUBLIC
        })
        val show=PendingIntent.getActivity(this,0,Intent(this,RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"ring").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(a.label.ifBlank { "跟唱闹钟" }).setContentText(if(a.singing) "滑动开始跟唱" else "滑动关闭闹钟")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(show).setFullScreenIntent(show,true).setOngoing(true).build()
    }
    @Suppress("DEPRECATION")
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startForeground(42, notification(sound?.alarm ?: Alarm()))
        val alarm = if (Build.VERSION.SDK_INT >= 33) i?.getSerializableExtra("alarm", Alarm::class.java)
            else i?.getSerializableExtra("alarm") as? Alarm
        val rows = queue.edit { records ->
            if (alarm != null && i != null) records.add(queueRecord(alarm, i.getLongExtra("at", 0),
                i.getIntExtra("count", 0).coerceAtLeast(0)))
        }
        if (sound == null) advance(rows)
        return START_STICKY
    }

    private fun advance(rows: List<RingQueueRecord>) {
        val row = rows.firstOrNull()
        if (row == null) {
            RingSessionBus.publish(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val key = row.sessionKey
        val a = row.alarmSnapshot.normalizeForRinging()
        session = key
        totalMs = row.accumulatedMs
        snoozes = row.tries
        startedAt = System.currentTimeMillis()
        val remaining = if (row.endEpochFallback > 0)
            minOf(row.remainingDurationMs, (row.endEpochFallback - startedAt).coerceAtLeast(0))
            else row.remainingDurationMs
        duration = SessionDuration(key, remaining)
        val n = notification(a)
        if (ringVisible) startForeground(42, n) else getSystemService(NotificationManager::class.java).notify(42, n)
        sound = RingSound(this, a, { session == key }) { state ->
            if (session == key) {
                soundState = state
                setTimer(key, state != RingSoundStatus.WAITING_DELAYED_FOCUS && state != RingSoundStatus.PAUSED_FOCUS_LOSS)
                publish()
            }
        }
        soundState = RingSoundStatus.SILENT
        publish()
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
            snoozes, canSnooze(), totalMs, soundState, output.original, false, startedAt))
    }

    internal fun progress(key: String, ms: Long) {
        if (key != session || ms <= totalMs || soundState != RingSoundStatus.PLAYING) return
        totalMs = ms
        updateRecord { it.copy(accumulatedMs = ms) }
        publish()
    }
    internal fun canSnooze() = snoozes < (sound?.alarm?.snoozeCount ?: 0)
    internal fun snooze(key:String):Boolean {
        if(key!=session || !canSnooze()) return false
        val a=sound?.alarm ?: return false
        if(index().getString("alarm${a.id}",null)?.unpack()?.revision!=a.revision) return false
        val at=System.currentTimeMillis()+a.snoozeSeconds.coerceAtLeast(1)*1000L
        if(!AlarmScheduler.schedule(this,a,at,true,snoozes+1)) return false
        finishSession(key)
        return true
    }
    internal fun finishSession(key:String,timedOut:Boolean=false) {
        if(key!=session || key.isEmpty()) return
        if(sound==null) return
        if(timedOut && snooze(key)) return
        timeout?.let { handler.removeCallbacks(it) }
        val rows = queue.edit { records -> records.removeAll { it.sessionKey == key } }
        sound?.release()
        sound = null
        session = ""
        advance(rows)
    }

    override fun onDestroy() {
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
