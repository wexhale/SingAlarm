package com.singalarm.system

import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import com.singalarm.data.Alarm
import com.singalarm.data.Prefs
import com.singalarm.data.SILENT_RING_URI

internal class RingSound(val c: Context, val alarm: Alarm) {
    @Volatile var player: MediaPlayer? = null
    @Volatile var original = true
    var status = ""
    private val vibrator = c.getSystemService(VibratorManager::class.java).defaultVibrator
    private val audio = c.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { event ->
            runCatching { if(event == AudioManager.AUDIOFOCUS_GAIN) player?.start() else player?.pause() }
        }.build()
    fun start() {
        if(alarm.vibration) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0,450,850),0),attributes)
        if(alarm.ringUri==SILENT_RING_URI) return
        val volume = runCatching { Prefs.shared(c).getInt("volume",80) }.getOrDefault(80).coerceIn(0,100)/100f
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        fun play(uri: Uri) {
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(attributes); p.setDataSource(c,uri); p.isLooping=true
                p.setVolume(volume,volume); p.prepare()
                if(audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) p.start()
                else status="音频焦点暂不可用"
                player=p
            } catch(e:Exception) { p.release(); throw e }
        }
        try { play(if(alarm.ringUri.isBlank()) fallback else Uri.parse(alarm.ringUri)) }
        catch (_:Exception) {
            original=false; status="原铃声不可读，使用系统铃声"
            runCatching { play(fallback) }.onFailure { status="播放失败" }
        }
    }
    fun release() {
        val p=player; player=null; p?.release()
        vibrator.cancel(); audio.abandonAudioFocusRequest(focus)
    }
}

class RingService : Service() {
    companion object { internal var current: RingService? = null }
    internal var sound: RingSound? = null
    internal var session = ""
    internal var totalMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finishSession(session,true) }
    private var snoozes = 0
    override fun onBind(i:Intent?) = null
    override fun onCreate() { super.onCreate(); current=this }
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
    override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int {
        val a=i?.getSerializableExtra("alarm") as? Alarm
        if(a!=null) {
            val at=i.getLongExtra("at",0)
            val key="ring:$at:${a.id}"
            if(key!=session) index().edit().putString(key,a.pack()).putInt("tries$key",i.getIntExtra("count",0)).apply()
        }
        if(sound==null) advance()
        return START_STICKY
    }
    private fun advance() {
        val prefs=index()
        val key=prefs.all.keys.filter { it.startsWith("ring:") }.minWithOrNull(compareBy<String>(
            {it.split(':')[1].toLong()},{it.split(':')[2].toLong()}))
        val a=key?.let { prefs.getString(it,null)?.unpack() }?.let {
            if(it.ringUri==SILENT_RING_URI) it.copy(singing=false) else it
        }
        if(key==null || a==null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        session=key; snoozes=prefs.getInt("tries$key",0); totalMs=prefs.getLong("progress$key",0)
        startForeground(42,notification(a))
        sound=RingSound(this,a).also { it.start() }
        val due=prefs.getLong("end$key",System.currentTimeMillis()+a.durationSeconds*1000L)
        prefs.edit().putLong("end$key",due).apply()
        if(a.durationSeconds>0) handler.postDelayed(timeout,(due-System.currentTimeMillis()).coerceAtLeast(0))
    }
    internal fun progress(key:String, ms:Long) {
        if(key!=session || ms<=totalMs) return
        totalMs=ms; index().edit().putLong("progress$key",ms).apply()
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
        handler.removeCallbacks(timeout)
        val idx=index()
        idx.edit().remove(key).remove("progress$key").remove("end$key").remove("tries$key").apply()
        sound?.release(); sound=null; session=""; advance()
    }
    override fun onDestroy() {
        handler.removeCallbacks(timeout); sound?.release(); sound=null
        current=null; super.onDestroy()
    }
}
