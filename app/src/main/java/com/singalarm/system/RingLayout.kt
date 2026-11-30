package com.singalarm.system

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import com.singalarm.data.Alarm
import kotlin.math.roundToInt

internal class RingLayout(
    activity: Activity, alarm: Alarm, preview: Boolean, back: ()->Unit,
    slideAction: ()->Unit, challenge: ()->Unit, trial: (Boolean)->Unit,
    canSnooze:Boolean, snooze:()->Unit
): LinearLayout(activity) {
    private fun dp(n:Int)=(resources.displayMetrics.density*n).roundToInt()
    private fun color(hex:String)=Color.parseColor(hex)
    private val white=color("#ecf4f0")
    private val muted=color("#abc0b9")
    private val mint=color("#a2f5da")
    private fun text(value:String,size:Int,tint:Int=white)=TextView(context).apply {
        text=value; textSize=size.toFloat(); setTextColor(tint); gravity=Gravity.CENTER
        includeFontPadding=false
    }
    private fun column()=LinearLayout(context).apply { orientation=VERTICAL; gravity=Gravity.CENTER_HORIZONTAL }
    private fun surface(vararg colors:String,radius:Int=0,stroke:String?=null)=
        GradientDrawable(GradientDrawable.Orientation.TL_BR,colors.map(::color).toIntArray()).apply {
            cornerRadius=dp(radius).toFloat()
            if(stroke!=null) setStroke(dp(1),color(stroke))
        }
    private val voiceGroup=column()
    private val gesture=column()
    private val footer=column()
    val clock=text("",64)
    val status=text("",18)
    val total=text("",13,muted)
    val music=Signal(context,color("#90eed8"))
    val voice=Signal(context,color("#bda9ff"))
    val progress=ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal)

    init {
        orientation=VERTICAL; setBackgroundColor(color("#101414"))
        setOnApplyWindowInsetsListener { view,insets ->
            val sides=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(sides.left,sides.top,sides.right,sides.bottom)
            insets
        }
        val title=if(alarm.singing) "跟唱闹钟" else "普通闹钟"
        val toolbar=LinearLayout(context).apply {
            gravity=Gravity.CENTER_VERTICAL; setPadding(dp(16),0,dp(20),0)
        }
        toolbar.addView(text("‹",32).apply {
            contentDescription="返回"; isFocusable=true; setOnClickListener { back() }
        },dp(44),dp(48))
        toolbar.addView(text(title,23).apply { typeface=Typeface.DEFAULT_BOLD; setPadding(dp(12),0,0,0) })
        if(preview) addView(toolbar,-1,dp(60))
        val scroll=ScrollView(context).apply {
            isFillViewport=true
            background=surface("#23332e","#151b1a","#1b2027")
        }
        addView(scroll,-1,-1)
        val body=column().apply { setPadding(dp(28),dp(24),dp(28),dp(18)) }
        scroll.addView(body)
        body.addView(text(java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("M月d日 EEEE",java.util.Locale.CHINA)),15,muted))
        clock.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        body.addView(clock,-1,dp(80))
        val uri=Uri.parse(alarm.ringUri)
        val name=when {
            uri.lastPathSegment=="singalarm-practice.wav" -> "跟唱练习曲"
            uri.scheme=="content" -> runCatching {
                activity.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
                    ?.use { if(it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            else -> uri.lastPathSegment
        }
        body.addView(text(alarm.label.ifBlank { "闹钟" },22))
        if(canSnooze) body.addView(text("点击"+(if(alarm.snoozeSeconds%60==0)"${alarm.snoozeSeconds/60}分钟" else "${alarm.snoozeSeconds}秒")+"后再响",15,muted).apply {
            isFocusable=true;setOnClickListener { snooze() }
        },-1,dp(48))
        fun gap() { body.addView(Space(context),LayoutParams(1,dp(20),1f)) }
        gap()
        val monitor=column().apply {
            setPadding(dp(16),dp(20),dp(16),dp(20))
            background=surface("#2d3536","#202427",radius=20,stroke="#454f50")
        }
        fun sourceLabel(value:String)=text(value,13,muted).apply { gravity=Gravity.START }
        monitor.addView(sourceLabel("铃声参考音量"),-1,-2)
        monitor.addView(music,-1,dp(80))
        voiceGroup.addView(sourceLabel("用户声音强度"),-1,-2)
        voiceGroup.addView(voice,-1,dp(80))
        progress.max=alarm.targetSeconds*1000
        progress.progressTintList=ColorStateList.valueOf(mint)
        voiceGroup.addView(progress,-1,dp(14))
        voiceGroup.addView(total,-1,dp(24))
        monitor.addView(voiceGroup,-1,-2); body.addView(monitor,-1,-2)
        val hint=if(alarm.singing) "向右滑动，开始录音" else "向右滑动，关闭闹钟"
        gesture.setPadding(0,dp(20),0,0)
        gesture.addView(text(hint,14,muted),-1,dp(27))
        gesture.addView(RingSlide(context,slideAction).apply { contentDescription=hint },-1,dp(46))
        body.addView(gesture,LayoutParams(minOf(dp(300),resources.displayMetrics.widthPixels-dp(56)),-2))
        gap()
        status.typeface=Typeface.DEFAULT_BOLD; body.addView(status,-1,-2); body.addView(footer,-1,-2)
        if(alarm.singing) footer.addView(text("强制关闭",14,muted).apply {
            isFocusable=true; setOnClickListener { challenge() }
        },-1,dp(48))
        if(preview && alarm.singing && context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE!=0) {
            // Keep the test recorder available through the existing preview without crowding its live controls.
            toolbar.setOnLongClickListener {
                val box=CheckBox(context).apply { text="保存本次采样（录音与播放参考）"; isChecked=recordTrial }
                android.app.AlertDialog.Builder(context).setTitle("试次采样").setView(box)
                    .setPositiveButton("确认"){_,_-> recordTrial=box.isChecked; trial(recordTrial) }
                    .setNegativeButton("取消",null).show()
                true
            }
        }
        showCapture(false)
    }
    private var recordTrial=false
    fun showCapture(active:Boolean) {
        voiceGroup.visibility=if(active) VISIBLE else GONE
        gesture.visibility=if(active) GONE else VISIBLE
    }
    fun showFinished(message:String,back:()->Unit) {
        gesture.visibility=GONE
        music.show(ShortArray(0),0); voice.show(ShortArray(0),0)
        status.text=message; status.setTextColor(mint)
        footer.removeAllViews()
        footer.addView(text("返回预览",14,muted).apply { isFocusable=true; setOnClickListener { back() } },-1,dp(48))
    }
}

private class RingSlide(c:Context, private val activate:()->Unit):View(c) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private var fraction=0f
    private var dragging=false
    init { isClickable=true; isFocusable=true }
    override fun onDraw(canvas:Canvas) {
        val y=height*.5f; val r=17*density
        paint.shader=LinearGradient(0f,0f,width.toFloat(),0f,0xff354a46.toInt(),0xff172526.toInt(),Shader.TileMode.CLAMP)
        canvas.drawRoundRect(1f,1f,width-1f,height-1f,y,y,paint)
        paint.shader=null; paint.style=Paint.Style.STROKE; paint.strokeWidth=density
        paint.color=0x55809d91; canvas.drawRoundRect(1f,1f,width-1f,height-1f,y,y,paint)
        paint.style=Paint.Style.FILL; paint.color=Color.WHITE
        val x=y+(width-height)*fraction
        paint.shader=RadialGradient(x-.3f*r,y-.4f*r,r*1.65f,
            intArrayOf(0xfff1fff6.toInt(),0xff96e6d2.toInt(),0xff4f9297.toInt()),null,Shader.TileMode.CLAMP)
        canvas.drawCircle(x,y,r,paint); paint.shader=null
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        fun update() { fraction=((e.x-height*.5f)/(width-height).coerceAtLeast(1)).coerceIn(0f,1f); invalidate() }
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if(e.x>44*density) return false; dragging=true; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if(dragging) update()
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                if(!dragging) return false
                update(); val complete=e.actionMasked==MotionEvent.ACTION_UP && fraction>=.95f
                dragging=false; fraction=0f; invalidate(); parent.requestDisallowInterceptTouchEvent(false)
                if(complete) performClick()
            }
        }
        return true
    }
    override fun performClick():Boolean { super.performClick(); activate(); return true }
}
