package com.singalarm.system

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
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
        fun preview(context: Context, alarm: Alarm) = context.startActivity(Intent(context,RingActivity::class.java).putExtra("preview",alarm))
        fun openActive(context: Context): Boolean {
            if(RingSessionBus.activeSession.value == null) return false
            context.startActivity(Intent(context,RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
    }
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
    private var dialog: AlertDialog? = null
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
            if(ref!=null && p!=null && sound.original) music.show(ref,(p.toLong()*8).coerceAtMost(ref.size.toLong()).toInt())
            handler.postDelayed(this,120)
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        @Suppress("DEPRECATION")
        val sample = (if (Build.VERSION.SDK_INT >= 33) intent.getSerializableExtra("preview", Alarm::class.java)
            else intent.getSerializableExtra("preview") as? Alarm)?.normalizeForRinging()
        preview = sample != null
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
        template = null
        recordTrial = false
        started = resumeCapture
        val a=sound.alarm
        ringingLayout=RingLayout(this,a,preview,{finish()},{if(a.singing) requestCapture() else end()},
            {askQuestion()},{recordTrial=it},if(preview)a.snoozeCount>0 else service?.canSnooze()==true,{
                if(preview) end("再响预览已结束")
                else if(RingService.current?.snooze(session)==true){completed=true;stopCapture()}
                else status.text="再响预约失败，请检查闹钟权限"
            })
        setContentView(ringingLayout)
        clock=ringingLayout.clock; status=ringingLayout.status; total=ringingLayout.total
        progress=ringingLayout.progress; music=ringingLayout.music; voice=ringingLayout.voice
        renderProgress()
        status.text=sound.status.ifBlank { if(a.singing) "请跟随音乐一起唱" else "正在响铃" }
        val boundSound = sound
        if (a.singing && a.ringUri != SILENT_RING_URI && StorageEnvironment.isUserUnlockedSafe(this)) scope.execute {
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
        val prefs=Prefs.shared(this)
        val gate = volumePercentToMinDbfs(prefs.getInt("minimum", 20))
        val matcher = SingingMatcher(ref, remaining, gate, pitchPercentToTolerance(prefs.getInt("pitch", 10)))
        val token=++generation
        capturing=true; ringingLayout.showCapture(true)
        val rate = 16000
        val playback: PlaybackClock = sound
        val trial = if (preview && recordTrial) TrialCapture(this, rate, ref, sound.alarm.ringUri, gate) else null
        var samples = 0L
        loop = CaptureLoop { Microphone(rate) }.also { captureLoop ->
            captureLoop.start({ block ->
                val n = block.size
                val readNs = System.nanoTime()
                val clip = playback.currentPositionMs(readNs - n * 1_000_000_000L / rate) ?: -1
                val f=matcher.process(block,rate,samples*1000/rate,clip,challenge)
                trial?.append(block,clip,samples,readNs,f)
                samples+=n
                runOnUiThread {
                    if(token==generation && !isFinishing && (preview || RingService.current?.session==session)) {
                        voice.show(block,0); status.text=f.status; accumulated=base+f.totalMs
                        if(!preview) RingService.current?.progress(session,accumulated)
                        renderProgress()
                        if(f.unlocked) end("跟唱完成 · 闹钟已关闭")
                    }
                }
                !f.unlocked
            }, { runOnUiThread {
                if(token==generation) { capturing=false; ringingLayout.showCapture(false); status.text="录音中断，可重试或强制关闭" }
            } }, { trial?.close() })
        }
    }
    private fun askQuestion() {
        val a=(11..99).random(); val b=(11..99).random()
        fun rounded(rgb:Int,radius:Int)=android.graphics.drawable.GradientDrawable().apply {
            setColor(rgb);cornerRadius=dp(radius).toFloat()
        }
        val input=EditText(this).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER; isSingleLine=true;hint="输入答案"
            gravity=Gravity.CENTER;setTextColor(Color.WHITE);setHintTextColor(0xff949a9f.toInt())
            background=rounded(0xff303339.toInt(),12);setPadding(dp(12),dp(10),dp(12),dp(10))
        }
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(12),dp(24),0)
            addView(TextView(context).apply {
                text="$a × $b = ?";textSize=26f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
            },-1,dp(56))
            addView(input,-1,dp(50))
        }
        challenge=true
        val d=AlertDialog.Builder(this).setTitle("强制关闭")
            .setView(panel).setNegativeButton("取消",null).setPositiveButton("确认",null).create()
        dialog = d
        d.setOnDismissListener { challenge=false }
        d.show(); d.window?.setBackgroundDrawable(rounded(0xff212427.toInt(),24))
        d.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xffafbac0.toInt())
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffa2f5da.toInt())
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(input.text.toString().toIntOrNull()==a*b) { d.dismiss(); end() }
            else input.error="答案有误，闹钟仍在响铃"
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
    override fun onStart() { super.onStart(); visible=true; if(::sound.isInitialized && started) capture() }
    private fun stopCapture() {
        generation++
        loop?.requestStop()
        loop = null
        capturing = false
        if (::ringingLayout.isInitialized) ringingLayout.showCapture(false)
    }
    override fun onStop() {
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

internal class Signal(c:Context,color:Int):View(c) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color=color }
    private val bands=FloatArray(48)
    var moving=false
        set(value){field=value;invalidate()}
    fun show(pcm:ShortArray,start:Int) {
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
        val t=if(moving) (SystemClock.uptimeMillis()%16000)/1400.0 else 0.0
        for(x in 0..95){
            val u=x/95.0
            val envelope=sin(PI*u).pow(.72)
            val band=bands[x/2]
            val amplitude=height*.31*envelope*(.40+band.coerceAtMost(.6f))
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
