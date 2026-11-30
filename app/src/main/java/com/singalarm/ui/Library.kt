package com.singalarm.ui

import android.content.*
import android.media.MediaPlayer
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import com.singalarm.analysis.TrackAnalysis
import com.singalarm.system.RingSessionBus
import com.singalarm.data.*
import kotlinx.coroutines.*
internal val AnalysisJobs get() = TrackAnalysis

private val imports=kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity=1)

@Composable
internal fun LibraryImportButton(dao:AlarmDao){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        if(uri!=null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO){
                    ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val name=ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst())it.getString(0) else null
                    } ?: uri.lastPathSegment ?: "音频"
                    dao.addTrack(Track(uri.toString(),name,"未分析"))
                    imports.tryEmit(uri.toString())
                }
            }.onFailure{Toast.makeText(ctx,"无法读取所选音频",Toast.LENGTH_LONG).show()}
        }
    }
    IconButton({picker.launch(arrayOf("audio/*"))}) {Icon(Icons.Default.FileUpload,"导入音频")}
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Library(dao:AlarmDao,tracks:List<Track>,alarms:List<Alarm>,defaultUri:String){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var query by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
    LaunchedEffect(Unit){imports.collect { query="" }}
    var player by remember{mutableStateOf<MediaPlayer?>(null)}
    var playing by remember{mutableStateOf("")}
    var elapsed by remember{mutableIntStateOf(0)}
    var options by remember{mutableStateOf<Track?>(null)}
    val progress by AnalysisJobs.progress.collectAsState()
    val audio = remember(ctx) { ctx.getSystemService(AudioManager::class.java) }
    var focus by remember { mutableStateOf<AudioFocusRequest?>(null) }
    fun stop() {
        val previous = player
        player = null
        playing = ""
        elapsed = 0
        previous?.release()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }
    LaunchedEffect(Unit) { RingSessionBus.activeSession.collect { if (it != null) stop() } }
    fun play(track:Track){
        val same=playing==track.uri
        stop()
        if(same || RingSessionBus.activeSession.value != null)return
        runCatching {
            val p=MediaPlayer()
            player=p
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            p.setAudioAttributes(attributes)
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { change -> if (change < 0 && player === p) stop() }
                .build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                stop()
                return
            }
            focus = request
            p.setDataSource(ctx,Uri.parse(track.uri))
            p.setOnCompletionListener{ if(player===it) stop() }
            p.setOnErrorListener{failed,_,_->
                if(player===failed) {stop();Toast.makeText(ctx,"无法播放，请重新导入",Toast.LENGTH_LONG).show()}
                true
            }
            p.setOnPreparedListener{if(player===it) { if (RingSessionBus.activeSession.value == null) it.start() else stop() }}
            playing=track.uri;p.prepareAsync()
        }.onFailure{stop();Toast.makeText(ctx,"无法播放，请重新导入",Toast.LENGTH_LONG).show()}
    }
    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP)stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {owner.lifecycle.removeObserver(observer);stop()}
    }
    LaunchedEffect(playing) {
        while(playing.isNotEmpty()){
            elapsed=runCatching{player?.currentPosition?:0}.getOrDefault(0);delay(500)
        }
    }
    val muted=Color(0xffabc0b9)
    val shape=RoundedCornerShape(10.dp)
    androidx.compose.foundation.text.BasicTextField(query,{query=it},Modifier.fillMaxWidth()
        .background(Color(0x08ffffff),shape).border(1.dp,Color(0xff303638),shape)
        .padding(horizontal=12.dp,vertical=10.dp),singleLine=true,
        textStyle=androidx.compose.ui.text.TextStyle(color=Color(0xffecf4f0),fontSize=16.sp),
        cursorBrush=androidx.compose.ui.graphics.SolidColor(Color(0xffa2f5da)),
        decorationBox={inner->Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){if(query.isEmpty())Text("输入关键词",color=Color(0xff9ba5a1),fontSize=16.sp);inner()}
            Icon(Icons.Default.Search,"搜索歌曲或歌手",Modifier.size(20.dp),tint=muted)
        }})
    val matches=tracks.filter{it.name.contains(query.trim(),true)||it.artist.contains(query.trim(),true)}
    for(ready in listOf(true,false)){
        Text(if(ready)"已分析" else "未分析",Modifier.padding(top=12.dp,bottom=3.dp),color=muted,fontSize=14.sp)
        val section=matches.filter{(it.status=="就绪")==ready}
        if(section.isEmpty())Text(if(ready)"没有匹配的歌曲" else "暂无匹配的待分析音频",color=muted,fontSize=14.sp)
        section.forEach { t->
            val active=playing==t.uri
            val card=RoundedCornerShape(16.dp)
            val busy=t.status=="分析中"||t.status=="等待分析"
            val start={if(!busy)AnalysisJobs.start(ctx.applicationContext,dao,t)}
            Row(Modifier.fillMaxWidth().heightIn(min=74.dp).clip(card)
                .background(Brush.linearGradient(if(active)listOf(Color(0x1981e6c7),Color(0x12979bea)) else listOf(Color(0x0de3fffa),Color(0x098799ce))))
                .border(1.dp,if(active)Color(0x5593efd3) else Color(0x22b5d2cd),card)
                .combinedClickable(onClick={if(ready)play(t) else start()},onLongClick={options=t},onLongClickLabel="歌曲管理")
                .padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                if(ready)LibrarySpectrum(t.name,active)
                Column(Modifier.weight(1f).padding(start=if(ready)8.dp else 0.dp)) {
                    Text(if(ready)t.name else t.name+" · "+when(t.status){"分析失败"->"重试";"分析中","等待分析"->t.status;else->"分析"},
                        fontSize=16.sp,color=Color(0xffecf4f0))
                    val detail=if(ready)(t.artist.ifBlank{"本地音频"}+" · "+if(t.durationMs>0)"%02d:%02d".format(t.durationMs/60000,t.durationMs/1000%60) else "—:—")
                        else progress[t.uri]?.let{"分析进度 $it%"} ?: t.detail
                    if(detail.isNotBlank()) Text(detail,fontSize=12.sp,color=muted)
                }
                IconButton({play(t)}){Icon(if(active)Icons.Default.Pause else Icons.Default.PlayArrow,
                    (if(active)"暂停" else "试听")+t.name,tint=Color(0xffa2f5da))}
            }
        }
    }
    tracks.find{it.uri==playing}?.let { Text("试听 · "+it.name+"　%d:%02d".format(elapsed/60000,elapsed/1000%60),color=muted,fontSize=13.sp) }
    options?.let{t->
        AlertDialog(onDismissRequest={options=null},title={Text(t.name)},text={
            Column {
                TextButton(onClick={AnalysisJobs.start(ctx.applicationContext,dao,t,replace=true);options=null}){Text("重新分析")}
                if (t.status == "分析中" || t.status == "等待分析") {
                    TextButton(onClick={scope.launch { AnalysisJobs.cancel(t.uri) };options=null}){Text("取消分析")}
                }
            }
        },dismissButton={TextButton({options=null}){Text("取消")}},confirmButton={
            TextButton(onClick={
                options=null
                if(alarms.any{it.ringUri==t.uri} || defaultUri==t.uri)
                    Toast.makeText(ctx,"请先替换使用此曲的闹钟和默认铃声",Toast.LENGTH_LONG).show()
                else scope.launch {
                    if(playing==t.uri)stop()
                    AnalysisJobs.delete(ctx,dao,t.uri)
                    runCatching{ctx.contentResolver.releasePersistableUriPermission(Uri.parse(t.uri),Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                }
            }){Text("删除歌曲")}
        })
    }
}

@Composable
private fun LibrarySpectrum(name:String,playing:Boolean){
    val phase=if(playing){
        val animation=rememberInfiniteTransition(label="试听频谱")
        animation.animateFloat(initialValue=0f,targetValue=6.283f,animationSpec=infiniteRepeatable(tween(1400,easing=LinearEasing)),label="频谱幅度").value
    }else 0f
    androidx.compose.foundation.Canvas(Modifier.size(42.dp,32.dp)){
        for(i in 0..8){
            val scale=if(playing).62+.38*kotlin.math.cos(phase+i*.7) else 1.0
            val height=(size.height*(.2+.7*kotlin.math.abs(kotlin.math.sin((i+1)*(name.length+.8))))*scale).toFloat()
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xff9cebd4),Color(0xff8a98c3))),
                androidx.compose.ui.geometry.Offset(i*4.8.dp.toPx(),(size.height-height)/2),
                androidx.compose.ui.geometry.Size(3.dp.toPx(),height),androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        }
    }
}
