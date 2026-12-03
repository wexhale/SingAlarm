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
import com.singalarm.audio.*
import com.singalarm.data.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlin.math.*

class RingActivity : Activity() {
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
    private var capturing = false
    private var started = false
    private var visible = false
    private var completed = false
    private var accumulated = 0L
    @Volatile private var recordTrial = false
    private val tick = object : Runnable {
        override fun run() {
            clock.text=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            val p=runCatching { sound.player?.currentPosition }.getOrNull()
            val ref=template?.reference
            if (music.bars != null) {
                if (!completed && p != null) {
                    val offset = (p.toLong() * 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    music.bars?.reference(ref.takeIf { sound.original }, offset)
                    music.invalidate()
                }
            } else if(ref!=null && p!=null && sound.original) music.show(ref,(p.toLong()*8).coerceAtMost(ref.size.toLong()).toInt())
            handler.postDelayed(this,if (music.bars == null) 120 else 40)
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        refreshTheme()
        window.setBackgroundDrawable(windowBackground)
        @Suppress("DEPRECATION")
        val sample = (if (Build.VERSION.SDK_INT >= 33) intent.getSerializableExtra("preview", Alarm::class.java)
            else intent.getSerializableExtra("preview") as? Alarm)?.normalizeForRinging()
        preview = sample != null
        if (!preview) {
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
            RingSessionBus.activeSession.collect { active ->
                if (preview) {
                    if (active != null) {
                        stopCapture()
                        if (!completed) sound.release()
                        completed = true
                        finish()
                    }
                } else if (active == null) {
                    if (session.isNotEmpty()) finish()
                } else if (active.sessionId != session) {
                    val service = RingService.current?.takeIf { it.session == active.sessionId }
                    val output = service?.sound ?: return@collect
                    stopCapture()
                    dialog?.dismiss()
                    session = active.sessionId
                    sound = output
                    accumulated = active.accumulatedMs
                    completed = active.isCompleted
                    bind(state?.getString("session") == session && state.getBoolean("started"))
                } else if (active.isCompleted || !active.isOriginalAudio) {
                    completed = active.isCompleted
                    if (capturing) stopCapture()
                }
            }
        }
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
        if (preview && intent.getBooleanExtra("settingsBars",false)) {
            music.bars=PreviewBars(mixed=!a.singing)
            voice.bars=PreviewBars(mixed=false,voice=true)
        }
        renderProgress()
        status.text=sound.status
        val boundSound = sound
        if (a.ringUri != SILENT_RING_URI && StorageEnvironment.isUserUnlockedSafe(this)) scope.execute {
            val loaded=runCatching { MelodyTemplate.load(Prefs.template(this,a.ringUri)) }.getOrNull()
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
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            permissionSession = session
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),13); return
        }
        started=true; capture()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if (code != 13 || permissionSession != session) return
        permissionSession = null
        if(code==13 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED) { started=true; capture() }
        else status.text="麦克风未授权，可重试或强制关闭"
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
        val base=accumulated
        val remaining=sound.alarm.targetSeconds*1000L-base
        if(remaining<=0) { end(); return }
        val matcher = StreamingSingingMatcher(ref, settings.volume, settings.pitch, remaining)
        val token=++generation
        capturing=true; ringingLayout.showCapture(true)
        val rate = StreamingSingingMatcher.SAMPLE_RATE
        val playback: PlaybackClock = sound
        val trial = if (preview && recordTrial) TrialCapture(this, rate, ref, settings, remaining) else null
        val timeline = CaptureTimeline(ref.reference.size / 8L)
        var previous: CaptureAnchor? = null
        var previousSize = 0
        loop = CaptureLoop { Microphone(rate) }.also { captureLoop ->
            captureLoop.start({ block ->
                val n = block.size
                val readNs = System.nanoTime()
                val clip = playback.currentPositionMs(readNs - n * 1_000_000_000L / rate) ?: -1
                if (challenge || clip < 0) {
                    timeline.interrupt()
                    previous = null
                    return@start true
                }
                val anchor = timeline.block(clip, n)
                val rows = ArrayList<SingingSlice>()
                if (anchor.endsPrevious) previous?.let {
                    matcher.process(block, 0, 0, it.generation, it.firstSample + previousSize,
                        it.clipMs + previousSize / 16.0, naturalEnd = true, emit = rows::add)
                }
                matcher.process(block, 0, n, anchor.generation, anchor.firstSample, anchor.clipMs, emit = rows::add)
                previous = anchor
                previousSize = n
                trial?.append(block, anchor, rows)
                val unlocked = rows.any { it.unlocked }
                val row = rows.lastOrNull()
                runOnUiThread {
                    if(token==generation && !isFinishing && (preview || RingService.current?.session==session)) {
                        voice.show(block,0)
                        if (row != null) {
                            status.text = when {
                                row.offsetMs == null -> "正在对齐铃声"
                                row.intervals.isNotEmpty() -> "达标时长已累计"
                                row.phrases.any { !it.passed } -> "跟随旋律再试一次"
                                row.valid -> "正在匹配乐句"
                                else -> "请唱得比铃声响一些"
                            }
                            accumulated = base + row.totalMs
                            if(!preview) RingService.current?.progress(session,accumulated)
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
        dialog.setOnDismissListener { if (this.dialog === dialog) { challenge=false; this.dialog=null; recolorDialog=null } }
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
        challenge=true
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels*.88f).toInt(),ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }
    private fun end(message:String="闹钟已关闭") {
        if(completed) return
        completed=true
        stopCapture()
        if(preview) {
            handler.removeCallbacks(tick); sound.release(); ringingLayout.showFinished(message){finish()}
        } else {
            RingService.current?.finishSession(session)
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
        stopCapture()
        AudioCaptureCoordinator.awaitRelease(300L)
        if(preview && !isChangingConfigurations && !isFinishing) finish()
        super.onStop()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putString("session", session)
        out.putBoolean("completed", completed)
        out.putLong("progress",accumulated); out.putBoolean("started",started); super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        ui.cancel(); handler.removeCallbacks(tick); stopCapture(); scope.shutdownNow()
        if(preview && !completed && ::sound.isInitialized) sound.release()
        super.onDestroy()
    }
}

internal class Signal(c:Context,private var colors: AppTheme,private val isVoice: Boolean):View(c) {
    var bars: PreviewBars? = null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isVoice) colors.muted else colors.accent }
    fun applyColors(theme: AppTheme) {
        colors = theme
        paint.color = if (isVoice) theme.muted else theme.accent
        invalidate()
    }
    private val bands=FloatArray(48)
    var moving=false
        set(value){field=value;invalidate()}
    var floor=.4f
    fun show(pcm:ShortArray,start:Int) {
        bars?.let {
            if (pcm.isEmpty()) bars=PreviewBars(it.mixed,it.voice) else it.recording(pcm)
            invalidate()
            return
        }
        for(k in bands.indices){
            var sum=0.0
            for(j in 0 until 5){
                val sample=(pcm.getOrNull(start+5*k+j)?.toDouble()?:0.0)/32768.0
                sum+=sample*sample
            }
            bands[k]=sqrt(sum/5).toFloat().coerceIn(0f,1f)
        }
        invalidate()
    }
    override fun onDraw(canvas:Canvas) {
        bars?.let { it.draw(canvas,width.toFloat(),height.toFloat(),colors.accent,colors.muted); return }
        val t=if(moving) (SystemClock.uptimeMillis()%16000)/1400.0 else 0.0
        val idle=bands.all { it < .01f }
        for(x in 0..95){
            val u=x/95.0
            val envelope=sin(PI*u).pow(.72)
            val band=if(idle)(.16+.22*abs(sin(u*5.4+t*1.3))).toFloat() else bands[x/2]
            val amplitude=height*.32*envelope*(floor+band.coerceAtMost(.6f))
            for(layer in 0..9){
                val phase=u*PI*2.4+t+layer*.16
                val y=height*.5+amplitude*(sin(phase)+.30*sin(u*PI*5.3-t*.63+layer*.23))
                paint.alpha=100+layer*15
                canvas.drawCircle((u*width).toFloat(),y.toFloat(),resources.displayMetrics.density*(.55f+.035f*layer),paint)
            }
        }
        if(moving) postInvalidateDelayed(40)
    }
}
