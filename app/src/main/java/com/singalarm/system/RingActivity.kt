package com.singalarm.system

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.media.*
import android.os.*
import android.view.*
import android.widget.*
import com.singalarm.audio.*
import com.singalarm.data.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread
import kotlin.math.*

class RingActivity : Activity() {
    companion object {
        fun preview(context: Context, alarm: Alarm) = context.startActivity(Intent(context,RingActivity::class.java).putExtra("preview",alarm))
        fun openActive(context: Context): Boolean {
            if(RingService.current?.sound == null) return false
            context.startActivity(Intent(context,RingActivity::class.java))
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
    private var capturing = false
    private var started = false
    private var visible = false
    private var completed = false
    private var accumulated = 0L
    @Volatile private var recordTrial = false
    private val tick = object : Runnable {
        override fun run() {
            if(!preview && RingService.current?.session != session) { finish(); return }
            clock.text=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            val p=runCatching { sound.player?.currentPosition }.getOrNull()
            val ref=template?.reference
            if(ref!=null && p!=null && sound.original) music.show(ref,(p.toLong()*8).coerceAtMost(ref.size.toLong()).toInt())
            handler.postDelayed(this,120)
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val sample=(intent.getSerializableExtra("preview") as? Alarm)?.let {
            if(it.ringUri==SILENT_RING_URI) it.copy(singing=false) else it
        }
        preview=sample!=null
        val service=RingService.current
        sound=if(sample!=null) RingSound(this,sample).also { it.start() } else service?.sound ?: run { finish(); return }
        session=service?.session.orEmpty()
        accumulated=if(preview) state?.getLong("progress")?:0 else service?.totalMs?:0
        started=sound.alarm.singing && state?.getBoolean("started")==true
        val a=sound.alarm
        ringingLayout=RingLayout(this,a,preview,{finish()},{if(a.singing) requestCapture() else end()},
            {askQuestion()},{recordTrial=it},if(preview)a.snoozeCount>0 else service?.canSnooze()==true,{
                if(preview) end("再响预览已结束")
                else if(RingService.current?.snooze(session)==true){completed=true;generation++;finish()}
                else status.text="再响预约失败，请检查闹钟权限"
            })
        setContentView(ringingLayout)
        clock=ringingLayout.clock; status=ringingLayout.status; total=ringingLayout.total
        progress=ringingLayout.progress; music=ringingLayout.music; voice=ringingLayout.voice
        renderProgress()
        status.text=sound.status.ifBlank { if(a.singing) "请跟随音乐一起唱" else "正在响铃" }
        scope.execute {
            val loaded=runCatching { MelodyTemplate.load(Prefs.template(this,a.ringUri)) }.getOrNull()
            template=loaded
            runOnUiThread { if(!isFinishing && started && visible && !capturing) capture() }
        }
        handler.post(tick)
    }
    override fun onNewIntent(i:Intent) { super.onNewIntent(i); setIntent(i); recreate() }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    private fun renderProgress() {
        progress.progress=accumulated.toInt()
        total.text=if(sound.alarm.singing) "有效跟唱 %.1f / %d 秒".format(accumulated/1000.0,sound.alarm.targetSeconds) else ""
    }
    private fun requestCapture() {
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),13); return
        }
        started=true; capture()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==13 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED) { started=true; capture() }
        else status.text="麦克风未授权，可重试或强制关闭"
    }
    private fun capture() {
        if(!visible || completed || capturing || !started) return
        val ref=template
        if(ref==null || !sound.original) { status.text="本曲暂无可用旋律模板，可强制关闭"; return }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            status.text="麦克风未授权"; return
        }
        val base=accumulated
        val remaining=sound.alarm.targetSeconds*1000L-base
        if(remaining<=0) { end(); return }
        val prefs=Prefs.shared(this)
        val gate=20*log10(prefs.getInt("minimum",20).coerceIn(1,100)/100.0)
        val matcher=SingingMatcher(ref,remaining,gate)
        val token=++generation
        capturing=true; ringingLayout.showCapture(true)
        thread(name="SingAlarmCapture") {
            var record:AudioRecord?=null
            var trial:TrialCapture?=null
            try {
                val rate=16000
                val min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                val r=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,rate,AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,max(4096,min))
                record=r; r.startRecording()
                check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                val pcm=ShortArray(rate/25)
                if(preview && recordTrial) trial=TrialCapture(this,rate,ref,sound.alarm.ringUri,gate)
                var samples=0L
                while(token==generation) {
                    val n=r.read(pcm,0,pcm.size,AudioRecord.READ_BLOCKING)
                    check(n>0)
                    val block=pcm.copyOf(n)
                    val player=sound.player
                    val clip=if(player?.isPlaying==true) player.currentPosition-n*1000L/rate else -1
                    val f=matcher.process(block,rate,samples*1000/rate,clip,challenge)
                    trial?.append(block,clip,samples,System.nanoTime(),f)
                    samples+=n
                    runOnUiThread {
                        if(token==generation && !isFinishing && (preview || RingService.current?.session==session)) {
                            voice.show(block,0); status.text=f.status; accumulated=base+f.totalMs
                            if(!preview) RingService.current?.progress(session,accumulated)
                            renderProgress()
                            if(f.unlocked) end("跟唱完成 · 闹钟已关闭")
                        }
                    }
                    if(f.unlocked) break
                }
            } catch (_:Exception) { runOnUiThread {
                if(token==generation) { capturing=false; ringingLayout.showCapture(false); status.text="录音中断，可重试或强制关闭" }
            } } finally { runCatching { record?.stop() }; record?.release(); runCatching { trial?.close() } }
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
        generation++
        if(preview) {
            handler.removeCallbacks(tick); sound.release(); ringingLayout.showFinished(message){finish()}
        } else {
            RingService.current?.finishSession(session); finish()
        }
    }
    override fun onStart() { super.onStart(); visible=true; if(::sound.isInitialized && started) capture() }
    override fun onStop() {
        visible=false; generation++; capturing=false
        if(preview && !isChangingConfigurations && !isFinishing) finish()
        super.onStop()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putLong("progress",accumulated); out.putBoolean("started",started); super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        handler.removeCallbacks(tick); generation++; scope.shutdownNow()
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
