package com.singalarm.system

import com.singalarm.ui.AppTheme
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import com.singalarm.audio.*
import com.singalarm.data.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlin.math.*

class RingActivity : ComponentActivity() {
    companion object {
        private val sessionSettings = java.util.WeakHashMap<RingSound, SingingSettings>()
        fun preview(context: Context, alarm: Alarm, settingsBars: Boolean = false) = context.startActivity(Intent(context,RingActivity::class.java).putExtra("preview",alarm).putExtra("settingsBars",settingsBars))
        fun openActive(context: Context): Boolean {
            if(RingSessionBus.activeSession.value == null) return false
            context.startActivity(Intent(context,RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
    }
    private lateinit var settings: SingingSettings
    private lateinit var sound: RingSound
    private var preview = false
    private var session = ""
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var clock: TextView
    private lateinit var status: TextView
    private lateinit var total: TextView
    private lateinit var progress: ProgressBar
    private lateinit var ringingLayout: RingLayout
    private lateinit var music: Signal
    private lateinit var voice: Signal
    private val scope = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var template: MelodyTemplate? = null
    @Volatile private var generation = 0
    @Volatile private var challenge = false
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: CaptureLoop? = null
    private var dialog: Dialog? = null
    private val themePrefs by lazy { Prefs.dpSettings(this) }
    private lateinit var colors: AppTheme
    private val windowBackground = ColorDrawable()
    private var recolorDialog: ((AppTheme) -> Unit)? = null
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == AppTheme.KEY) refreshTheme()
    }

    @Suppress("DEPRECATION")
    private fun refreshTheme() {
        colors = AppTheme.read(themePrefs)
        val decor = window.decorView
        windowBackground.color = colors.background
        window.statusBarColor = colors.background
        window.navigationBarColor = colors.background
        decor.windowInsetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        if (::ringingLayout.isInitialized) ringingLayout.applyColors(colors)
        recolorDialog?.invoke(colors)
    }

    private var permissionSession: String? = null
    private var permissionCode = 13
    private var capturing = false
    private var started = false
    private var visible = false
    private var completed = false
    private var accumulated = 0L
    @Volatile private var recordTrial = false
    private var sweepStart = 0L
    private var lastVoiceEndNs = 0L
    private fun showVoice(block: ShortArray, endNs: Long) {
        val rate = StreamingSingingMatcher.SAMPLE_RATE
        voice.bars.microphone(block, endNs - sweepStart - block.size * 1_000_000_000L / rate, rate)
        voice.invalidate()
    }
    private var lastSlot = -1L
    private val tick = object : Runnable {
        override fun run() {
            clock.text=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            if (!preview) RingService.current?.takeIf { it.session == session }?.voiceSamples?.let { (endNs, block) ->
                if (endNs > lastVoiceEndNs) {
                    showVoice(block, endNs)
                    lastVoiceEndNs = endNs
                }
            }
            if (!preview && AlarmScheduler.invalid(this@RingActivity, sound.alarm))
                ringingLayout.snoozeView?.visibility = android.view.View.GONE
            val p=runCatching { sound.player?.currentPosition }.getOrNull()
            val ref=template?.reference
            val now = System.nanoTime()
            val slot = (now - sweepStart) / SweepBars.COLUMN_NS
            if (!completed && slot > lastSlot) {
                val pcm = ref.takeIf { sound.original }
                for (column in maxOf(lastSlot + 1, slot - SweepBars.COLUMNS + 1)..slot) {
                    val ageMs = (now - sweepStart - column * SweepBars.COLUMN_NS) / 1_000_000L
                    val sample = ((p ?: 0).toLong() - ageMs) * 8
                    val offset = if (p != null && pcm != null && pcm.isNotEmpty())
                        Math.floorMod(sample, pcm.size.toLong()).toInt() else -1
                    music.bars.append(column, pcm, offset, 320)
                }
                lastSlot = slot
                music.advance(sweepStart)
                voice.advance(sweepStart)
            }
            handler.postDelayed(this, 40)
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        permissionSession = state?.getString("permissionSession")
        permissionCode = state?.getInt("permissionCode", 13) ?: 13
        refreshTheme()
        window.setBackgroundDrawable(windowBackground)
        @Suppress("DEPRECATION")
        val sample = (if (Build.VERSION.SDK_INT >= 33) intent.getSerializableExtra("preview", Alarm::class.java)
            else intent.getSerializableExtra("preview") as? Alarm)?.normalizeForRinging()
        preview = sample != null
        if (!preview) {
            onBackPressedDispatcher.addCallback(this) {
                // System Back leaves the active alarm session on screen.
            }
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (sample != null) {
            if (RingSessionBus.activeSession.value != null) { finish(); return }
            sound = RingSound(this, sample)
            accumulated = state?.getLong("progress") ?: 0
            completed = state?.getBoolean("completed") == true
            if (!completed) sound.start()
            bind(state?.getBoolean("started") == true)
        }
        ui.launch {
            RingSessionBus.activityState.collect { ring ->
                val active = ring.active
                if (preview) {
                    if (active != null) {
                        stopCapture()
                        if (!completed) sound.release()
                        completed = true
                        finish()
                    }
                } else if (active == null) {
                    if (ring.shouldFinish { hasQueuedRing(index().all) }) finish()
                } else if (active.sessionId != session) {
                    val service = RingService.current?.takeIf { it.session == active.sessionId }
                    val output = service?.sound ?: return@collect
                    stopCapture()
                    dialog?.dismiss()
                    session = active.sessionId
                    if (permissionSession != session) permissionSession = null
                    sound = output
                    accumulated = active.accumulatedMs
                    completed = active.isCompleted
                    bind(false)
                    renderSession(active)
                } else {
                    renderSession(active)
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        if (intent.action == RESUME_QUEUED_RING) {
            intent.action = null
            try {
                startForegroundService(Intent(this, RingService::class.java))
            } catch (_: RuntimeException) {
                Toast.makeText(this, "系统限制启动响铃，请重试", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun renderSession(active: ActiveRingSession) {
        accumulated = active.accumulatedMs
        ringingLayout.showCapture(active.singingStarted)
        status.text = active.singingMessage.ifEmpty { sound.status }
        renderProgress()
    }

    private fun bind(resumeCapture: Boolean) {
        val service = RingService.current
        settings = sessionSettings.getOrPut(sound) { SingingSettings.read(Prefs.shared(this)::getInt) }
        template = null
        recordTrial = false
        started = resumeCapture
        val a=sound.alarm
        ringingLayout=RingLayout(this,colors,a,preview,{finish()},{if(a.singing) requestCapture() else end()},
            {askQuestion()},{recordTrial=it},if(preview)a.snoozeCount>0 else service?.canSnooze()==true,{
                if(preview) end("再响预览已结束")
                else if(RingService.current?.snooze(session)==true){completed=true;stopCapture()}
                else status.text="再响预约失败，请检查闹钟权限"
            })
        setContentView(ringingLayout)
        clock=ringingLayout.clock; status=ringingLayout.status; total=ringingLayout.total
        progress=ringingLayout.progress; music=ringingLayout.music; voice=ringingLayout.voice
        sweepStart = System.nanoTime()
        lastSlot = -1
        renderProgress()
        status.text=sound.status
        val boundSound = sound
        val fallback = ringtoneDisplayName(a.ringUri, emptyList())
        ringingLayout.song.text = fallback
        scope.execute {
            val title = lockSongTitle(this, a.ringUri, fallback)
            runOnUiThread {
                if (!isDestroyed && sound === boundSound) ringingLayout.song.text = title
            }
        }
        if (a.ringUri != SILENT_RING_URI && StorageEnvironment.isUserUnlockedSafe(this)) scope.execute {
            val loaded = runCatching {
                MelodyTemplate.load(if (preview) Prefs.template(this, a.ringUri) else sessionTemplate(this, session))
            }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && !isFinishing && sound === boundSound) {
                    template = loaded
                    if (started) capture()
                }
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        if (preview && completed) ringingLayout.showFinished("闹钟已关闭"){finish()}
    }
    override fun onNewIntent(i:Intent) { super.onNewIntent(i); setIntent(i); recreate() }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    private fun renderProgress() {
        progress.progress=accumulated.toInt()
        total.text=if(sound.alarm.singing) "有效跟唱 %.1f / %d 秒".format(accumulated/1000.0,sound.alarm.targetSeconds) else ""
    }
    private fun requestCapture() {
        if (completed || capturing || permissionSession != null) return
        if (!preview && RingSessionBus.activeSession.value?.sessionId != session) return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            permissionSession = session
            permissionCode = if (permissionCode >= 65535) 13 else permissionCode + 1
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), permissionCode)
            return
        }
        started=true; capture()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<String>,results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if (code != permissionCode || permissionSession != session) return
        permissionSession = null
        if (completed || (!preview && RingSessionBus.activeSession.value?.sessionId != session)) return
        if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED) { started=true; capture() }
        else status.text = if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
            "麦克风权限已被拒绝，请到系统设置开启或使用强制关闭"
        else "麦克风未授权，可重试或强制关闭"
    }
    private fun capture() {
        if (capturing) return
        val ref = template
        val hasMicPerm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!canCapture(visible, sound.alarm.singing, sound.alarm.ringUri == SILENT_RING_URI,
                started, ref != null && sound.original, completed, hasMicPerm) || ref == null) {
            if (visible && started && !completed) {
                if (!hasMicPerm) status.text = "麦克风未授权，可重试或强制关闭"
                else if (ref == null || !sound.original) status.text = "本曲暂无可用旋律模板，可强制关闭"
            }
            return
        }
        if (!preview) {
            started = false
            RingService.current?.startSinging(session, ref, settings)
            return
        }
        val base=accumulated
        val remaining=sound.alarm.targetSeconds*1000L-base
        if(remaining<=0) { end(); return }
        val token=++generation
        capturing=true; ringingLayout.showCapture(true)
        val rate = StreamingSingingMatcher.SAMPLE_RATE
        val playback: PlaybackClock = sound
        val trial = if (preview && recordTrial) TrialCapture(this, rate, ref, settings, remaining) else null
        val audio = getSystemService(android.media.AudioManager::class.java)
        val scorer = RingScorer(playback, ref, settings, remaining, trial) {
            audio?.getStreamVolume(android.media.AudioManager.STREAM_ALARM) ?: -1
        }
        loop = CaptureLoop { Microphone(rate) }.also { captureLoop ->
            captureLoop.start({ block ->
                val endNs = System.nanoTime()
                val rows = scorer.score(block, challenge)
                val unlocked = rows.any { it.unlocked }
                val row = rows.lastOrNull()
                runOnUiThread {
                    if(token==generation && !isFinishing && (preview || RingService.current?.session==session)) {
                        showVoice(block, endNs)
                        if (row != null) {
                            status.text = row.feedback()
                            accumulated = base + row.totalMs
                            renderProgress()
                        }
                        if(unlocked) end("跟唱完成 · 闹钟已关闭")
                    }
                }
                !unlocked
            }, { runOnUiThread {
                if(token==generation) { capturing=false; ringingLayout.showCapture(false); status.text="录音中断，可重试或强制关闭" }
            } }, { trial?.close() })
        }
    }
    private fun askQuestion() {
        val a=(11..99).random(); val b=(11..99).random()
        fun card(rgb:Int,radius:Int)=android.graphics.drawable.GradientDrawable().apply {
            setColor(rgb);cornerRadius=dp(radius).toFloat()
        }
        val dialog=Dialog(this)
        this.dialog = dialog
        val cardBackground = card(colors.card, 24)
        val fieldBackground = card(colors.background, 10)
        val actions = mutableListOf<TextView>()
        val dividers = mutableListOf<View>()
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=cardBackground
        }
        val title = TextView(this).apply {
            text="强制关闭";textSize=22f;gravity=Gravity.CENTER
            typeface=Typeface.DEFAULT_BOLD;includeFontPadding=false
        }
        root.addView(title,LinearLayout.LayoutParams(-1,dp(78)))
        val equation=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(24),0,dp(24),dp(24))
        }
        val question = TextView(this).apply {
            text="$a × $b =";textSize=30f;includeFontPadding=false
        }
        equation.addView(question)
        val input=EditText(this).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER;isSingleLine=true
            background=fieldBackground
            setPadding(dp(12),dp(10),dp(12),dp(10))
        }
        equation.addView(input,LinearLayout.LayoutParams(dp(146),dp(56)).apply { leftMargin=dp(14) })
        root.addView(equation)
        fun action(label:String, click:()->Unit) {
            root.addView(View(this).also { dividers.add(it) },
                LinearLayout.LayoutParams(-1,maxOf(1,dp(1))))
            root.addView(TextView(this).apply {
                text=label;textSize=18f;actions.add(this);gravity=Gravity.CENTER
                isClickable=true;isFocusable=true;setOnClickListener { click() }
            },LinearLayout.LayoutParams(-1,dp(58)))
        }
        action("确认") {
            if(input.text.toString().toIntOrNull()==a*b) { challenge=false; dialog.dismiss(); end() }
            else input.error="答案有误，闹钟仍在响铃"
        }
        action("取消") { dialog.dismiss() }
        dialog.setOnDismissListener { if (this.dialog === dialog) { if (!preview) RingService.current?.pauseChallenge(session, false); challenge=false; this.dialog=null; recolorDialog=null } }
        recolorDialog = { theme ->
            cardBackground.setColor(theme.card)
            fieldBackground.setColor(theme.background)
            title.setTextColor(theme.foreground)
            question.setTextColor(theme.foreground)
            input.setTextColor(theme.foreground)
            input.setHintTextColor(theme.muted)
            actions.forEach { it.setTextColor(theme.accent) }
            dividers.forEach { it.setBackgroundColor((theme.border and 0xffffff) or 0x33000000) }
        }
        recolorDialog?.invoke(colors)
        dialog.setContentView(root)
        if (!preview) RingService.current?.pauseChallenge(session, true)
        challenge=true
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels*.88f).toInt(),ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }
    private fun end(message:String="闹钟已关闭") {
        if(completed) return
        val endingSession = session
        val service = RingService.current
        if (!preview && (service?.session != endingSession || service.sound == null ||
                RingSessionBus.activeSession.value?.sessionId != endingSession)) return
        val notifyDismissal = !preview && !sound.alarm.singing
        completed=true
        stopCapture()
        if(preview) {
            handler.removeCallbacks(tick); sound.release(); ringingLayout.showFinished(message){finish()}
        } else {
            service?.finishSession(endingSession)
            if (notifyDismissal && service?.session != endingSession &&
                RingSessionBus.activeSession.value?.sessionId != endingSession) {
                Toast.makeText(applicationContext, "闹钟已关闭", Toast.LENGTH_SHORT).show()
            }
            if (RingSessionBus.activeSession.value == null) finish()
        }
    }
    override fun onStart() {
        super.onStart()
        themePrefs.registerOnSharedPreferenceChangeListener(themeListener)
        refreshTheme()
        visible=true
        if(::sound.isInitialized && started) capture()
    }
    private fun stopCapture() {
        generation++
        loop?.requestStop()
        loop = null
        capturing = false
        if (::ringingLayout.isInitialized) ringingLayout.showCapture(false)
    }
    override fun onStop() {
        themePrefs.unregisterOnSharedPreferenceChangeListener(themeListener)
        visible=false
        if (preview) {
            stopCapture()
            AudioCaptureCoordinator.awaitRelease(300L)
        } else started = false
        if(preview && !isChangingConfigurations && !isFinishing) finish()
        super.onStop()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putString("permissionSession", permissionSession)
        out.putInt("permissionCode", permissionCode)
        out.putString("session", session)
        out.putBoolean("completed", completed)
        out.putLong("progress",accumulated); out.putBoolean("started",started); super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        dialog?.dismiss()
        ui.cancel(); handler.removeCallbacks(tick); stopCapture(); scope.shutdownNow()
        if(preview && !completed && ::sound.isInitialized) sound.release()
        super.onDestroy()
    }
}

internal class Signal(c: Context, mixed: Boolean, voice: Boolean) : View(c) {
    val bars = SweepBars(mixed, voice)
    private var originNs = -1L

    fun advance(origin: Long) {
        originNs = origin
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (originNs < 0L) return
        bars.draw(canvas, width.toFloat(), height.toFloat(), System.nanoTime() - originNs)
        postInvalidateOnAnimation()
    }
}
