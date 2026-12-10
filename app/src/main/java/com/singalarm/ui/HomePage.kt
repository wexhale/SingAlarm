package com.singalarm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.system.OccurrenceCalculator
import kotlinx.coroutines.delay
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

internal val ProtoBackground: Color @Composable get() = Color(LocalAppTheme.current.background)
internal val ProtoAccent: Color @Composable get() = Color(LocalAppTheme.current.accent)
private val muted: Color @Composable get() = Color(LocalAppTheme.current.muted)
private val foreground: Color @Composable get() = Color(LocalAppTheme.current.foreground)
private val panel: Color @Composable get() = Color(LocalAppTheme.current.card)
private val line: Color @Composable get() = Color(LocalAppTheme.current.border)

@Composable
internal fun AppHeader(page:String,side:Dp,onBack:()->Unit,onAdd:()->Unit,onSave:()->Unit,saveEnabled:Boolean=true,action:@Composable ()->Unit={}){
    val theme = LocalAppTheme.current
    if (page == "预览") {
        Row(Modifier.fillMaxWidth().background(Color(0xff0e1414)).height(60.dp).padding(horizontal=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onBack) { Icon(Icons.Outlined.ChevronLeft,"返回",tint=Color.White) }
            Text(page,color=Color(0xffedf4f1),fontSize=23.sp,fontWeight=FontWeight.Bold)
        }
        HorizontalDivider(color=Color(0xff34403d))
        return
    }
    if (page == "权限管理") {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, top = 24.dp, bottom = 18.dp),
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.ChevronLeft, "返回", tint=muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("SingAlarm", color = muted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Text(page, color = foreground, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            }
        }
        HorizontalDivider(color = Color(theme.border))
        return
    }
    val root=page=="闹钟" || page=="设置"
    val editor=page=="新增闹钟" || page=="编辑闹钟"
    Row(Modifier.padding(start=side,top=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Image(
            painter = painterResource(R.drawable.brand_header_icon),
            contentDescription = null,
            modifier = Modifier.size(28.dp)
        )
        Text("SingAlarm",fontSize=14.sp,lineHeight=21.sp,color=ProtoAccent,fontWeight=FontWeight.Bold)
    }
    if(root) Column(Modifier.fillMaxWidth().padding(start=side,end=side,bottom=16.dp)){
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            Text(page,color=foreground,fontSize=28.sp,lineHeight=35.sp,fontWeight=FontWeight.Medium)
            if(page=="闹钟") Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(ProtoAccent).clickable(onClick=onAdd),contentAlignment=Alignment.Center){
                Icon(Icons.Outlined.Add,"新增闹钟",Modifier.size(20.dp),tint=Color(theme.background))
            }
        }
        if (page == "设置") Text("个性化你的唤醒体验", Modifier.padding(top = 4.dp),
            fontSize = 13.sp, lineHeight = 19.sp, color = Color(theme.muted))
    } else {
        Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=if(editor)side else 20.dp)){
            IconButton(onClick=onBack,Modifier.align(Alignment.CenterStart).size(44.dp)){
                Icon(if(editor)Icons.Outlined.Close else Icons.Outlined.ChevronLeft,"返回",Modifier.size(if(editor)24.dp else 30.dp),tint=muted)
            }
            Text(page,Modifier.align(if(editor)Alignment.Center else Alignment.CenterStart).padding(start=if(editor)0.dp else 58.dp),
                color=foreground,fontWeight=FontWeight.Bold,fontSize=if(editor)18.sp else 23.sp)
            Box(Modifier.align(Alignment.CenterEnd)){action()}
            if(editor || page=="重复") IconButton(onClick=onSave,Modifier.align(Alignment.CenterEnd).size(44.dp),enabled=saveEnabled){
                Icon(Icons.Outlined.Check,if(editor)"保存闹钟" else "保存重复设置",tint=muted.copy(alpha=if(saveEnabled)1f else .38f))
            }
        }
        if(!editor)HorizontalDivider(color=line)
    }
}

@Composable
internal fun AppNav(page: String, select: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(ProtoBackground)
            .padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf("闹钟" to Icons.Outlined.Alarm, "设置" to Icons.Outlined.Tune).forEach { (label, icon) ->
            val selected = page == label
            Box(
                Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(20.dp))
                    .background(if (selected) panel else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { select(label) }),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, label, Modifier.size(24.dp), tint = if (selected) ProtoAccent else muted)
            }
        }
    }
}

@Composable
private fun SmallSwitch(on:Boolean, width:Dp, change:(Boolean)->Unit){
    val theme = LocalAppTheme.current
    val shape=RoundedCornerShape(50)
    Box(Modifier.size(width+4.dp,44.dp).toggleable(on,role=Role.Switch,onValueChange=change),contentAlignment=Alignment.Center){
        Box(Modifier.size(width,if(width==48.dp)28.dp else 26.dp).clip(shape)
            .background(if(on)ProtoAccent else Color(theme.border)).padding(horizontal=4.dp)){
            Spacer(Modifier.align(if(on)Alignment.CenterEnd else Alignment.CenterStart).size(18.dp)
                .background(if(on)Color(theme.background) else muted,CircleShape))
        }
    }
}

internal fun Alarm.nextOccurrence(after: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
    OccurrenceCalculator(hour, minute, repeat, weekdays, interval, anchorDay, zone, skipAt).next(after)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomePage(alarms:List<Alarm>,tracks:List<Track>,edit:(Alarm)->Unit,toggle:(Alarm)->Unit,delete:(Alarm)->Unit){
    val theme = LocalAppTheme.current
    val haptic=LocalHapticFeedback.current
    val now by produceState(System.currentTimeMillis()){while(true){value=System.currentTimeMillis();delay(15000)}}
    val next=alarms.filter{it.enabled}.mapNotNull{it.nextOccurrence(now)}.minOrNull()
    val date=next?.let{Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())}
    val minutes=next?.let{ceil((it-now)/60000.0).toLong()}?:0
    val heroShape=RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().clip(heroShape).background(Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientMiddle),Color(theme.gradientEnd))))
        .border(1.dp,Color(theme.border),heroShape)){
        Canvas(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.29f).height(70.dp)){
            val heights=intArrayOf(12,19,29,22,16,31,44,58,47,34,25,33,48,39,27,18,23,34,28,17,10)
            val count=heights.size
            val gap=3.dp.toPx(); val w=((size.width-gap*(count-1))/count).coerceAtLeast(1f)
            for(i in 0 until count){
                val h=heights[i].dp.toPx()
                drawRoundRect(Brush.verticalGradient(listOf(Color(theme.accent),Color(theme.muted))),Offset(i*(w+gap),(size.height-h)/2),
                    Size(w,h),CornerRadius(w/2),alpha=.4f)
            }
        }
        Column(Modifier.padding(24.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Spacer(Modifier.size(7.dp).background(ProtoAccent,CircleShape));Text("下一次响铃",fontSize=13.sp,color=Color(theme.accent))
            }
            Text(date?.format(DateTimeFormatter.ofPattern("HH:mm"))?:"—",Modifier.padding(vertical=4.dp),fontSize=64.sp,lineHeight=74.sp,fontWeight=FontWeight.Medium,color=foreground)
            Text(if(next==null)"暂无已开启的闹钟" else "距下次响铃 "+(if(minutes>=60)"${minutes/60} 小时 " else "")+"${minutes%60} 分钟",
                Modifier.padding(top=8.dp),fontSize=13.sp,color=ProtoAccent)
        }
    }
    Row(Modifier.padding(top=23.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Text("我的闹钟",fontWeight=FontWeight.SemiBold,color=foreground);Text("%02d".format(alarms.size),fontFamily=FontFamily.Monospace,fontSize=12.sp,color=muted)
    }
    var deleting by remember{mutableStateOf(false)}
    androidx.activity.compose.BackHandler(deleting){deleting=false}
    val groups=alarms.groupBy{it.label}
    val named=groups.keys.filter{it.isNotBlank()}
    Spacer(Modifier.height(16.dp))
    (named+"").forEach{label->
        val items=groups[label].orEmpty()
        if(named.isNotEmpty() && items.isNotEmpty())Text(label.ifEmpty{"其他"},Modifier.padding(bottom=8.dp),color=muted,fontSize=14.sp)
        items.forEach{a->
            val shape=RoundedCornerShape(16.dp)
            Box{
                Row(Modifier.fillMaxWidth().heightIn(min=83.dp).clip(shape)
                    .background(Brush.horizontalGradient(listOf(Color(theme.gradientStart),Color(theme.card))))
                    .border(1.dp,Color(theme.border),shape)
                    .combinedClickable(onClick={if(deleting) deleting=false else edit(a)},onLongClick={
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        deleting=true
                    })
                    .padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(a.timeText(),fontSize=37.sp,lineHeight=41.sp,fontWeight=FontWeight.Medium,color=if(a.enabled)foreground else Color(theme.muted))
                        Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(if (a.pendingPermission) "待授权" else a.ruleText(),fontSize=14.sp,lineHeight=19.sp,color=if(a.pendingPermission) Color(theme.pending) else muted)
                            Icon(Icons.Outlined.MusicNote,null,Modifier.size(15.dp),tint=muted)
                            Text(ringtoneDisplayName(a.ringUri, tracks),color=muted,fontSize=14.sp,lineHeight=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    SmallSwitch(a.enabled,48.dp){toggle(a)}
                }
                if(deleting) Box(Modifier.align(Alignment.TopStart).offset((-6).dp,(-7).dp).size(26.dp)
                    .background(Color(theme.pending),CircleShape).clickable{delete(a);if(alarms.size==1)deleting=false},contentAlignment=Alignment.Center){
                    Icon(Icons.Outlined.Remove,"删除 ${a.timeText()} 闹钟",Modifier.size(17.dp),tint=Color(theme.background))
                }
            }
            Spacer(Modifier.height(9.dp))
        }
    }
    if(alarms.isEmpty())Text("暂无闹钟。点「新增」设置第一个闹钟。",Modifier.padding(vertical=32.dp),color=muted)
}

@Composable
internal fun RingtoneVibration(enabled:Boolean,change:(Boolean)->Unit){
    val theme = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).background(Color(theme.card),RoundedCornerShape(8.dp)).padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Icon(Icons.Outlined.Vibration,null,Modifier.size(22.dp),tint=muted)
        Text("此闹钟震动",Modifier.weight(1f),color=foreground)
        SmallSwitch(enabled,44.dp,change)
    }
}

@Composable
internal fun RingtoneRow(track:Track,selected:Boolean,choose:()->Unit){
    val theme = LocalAppTheme.current
    val shape=RoundedCornerShape(14.dp)
    val color=if(selected)ProtoAccent else foreground
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).clip(shape).background(if(selected)Color(theme.gradientStart) else panel)
        .border(1.dp,Color(if(selected) theme.accent else theme.border),shape)
        .clickable(onClick=choose).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Icon(Icons.Outlined.GraphicEq,null,Modifier.size(22.dp),tint=(if(selected) ProtoAccent else muted).copy(alpha=.56f))
        Text(track.name,Modifier.weight(1f),color=color)
        Text(if(track.durationMs>0)"%02d:%02d".format(track.durationMs/60000,track.durationMs/1000%60) else "—:—",color=Color(theme.muted),fontSize=13.sp)
        Box(Modifier.size(20.dp)){if(selected)Icon(Icons.Outlined.Check,"已选",tint=ProtoAccent)}
    }
}

@Composable
internal fun PreviewCards(viewportHeight:Dp,track:String,uri:String,open:(Boolean)->Unit){
    val context = androidx.compose.ui.platform.LocalContext.current
    val title by produceState(track,uri,track) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { lockSongTitle(context, uri, track) }
    }
    val now by produceState(LocalDateTime.now()){while(true){value=LocalDateTime.now();delay(1000)}}
    val waveProgress by produceState(0f) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            value = ((now - start) % 5_000_000_000L) / 5_000_000_000f
        }
    }
    val pager= rememberPagerState(pageCount={2})
    BoxWithConstraints(Modifier.fillMaxWidth().height(viewportHeight).background(Color(0xff0e1414)).padding(vertical=16.dp),contentAlignment=Alignment.Center){
        val side=maxWidth*.076f
        val cardWidth=maxWidth*.705f
        val h=minOf(cardWidth * (923f / 465f), maxHeight)
        HorizontalPager(pager,modifier=Modifier.fillMaxWidth(),pageSize=PageSize.Fixed(cardWidth),contentPadding=PaddingValues(start=side,end=maxWidth-side-cardWidth),pageSpacing=12.dp){index->
            val singing=index==1
            val active=pager.currentPage==index
            val shape=RoundedCornerShape(24.dp)
            val colors=com.singalarm.system.lockGradient(singing).map { Color(it) }
            Column(Modifier.fillMaxWidth().height(h).scale(if(active)1f else .87f).alpha(if(active)1f else .52f)
                .clip(shape).drawWithCache {
                    // CSS linear-gradient(165deg) from the reference cards.
                    val direction = Offset(.258819f, .965926f)
                    val extent = (size.width * direction.x + size.height * direction.y) / 2f
                    val gradient = Brush.linearGradient(
                        0f to colors[0], .45f to colors[1], 1f to colors[2],
                        start = size.center - direction * extent, end = size.center + direction * extent
                    )
                    onDrawBehind { drawRect(gradient) }
                }.border(1.dp,Color(0xff46554f),shape)
                .clickable{open(singing)}.padding(horizontal=16.dp,vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(now.format(DateTimeFormatter.ofPattern("M月d日EEEE",Locale.CHINA)),color=Color(0xffabc0b9),fontSize=13.sp)
                Text(now.format(DateTimeFormatter.ofPattern("HH:mm")),fontSize=64.sp,lineHeight=77.sp,fontWeight=FontWeight.Medium,color=Color(0xffebf3f0))
                Spacer(Modifier.height(24.dp));Text(if(singing)"跟唱闹钟" else "普通闹钟",fontSize=20.sp,color=Color(0xffebf3f0))
                Text(title,color=Color(0xffacb7b4),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.Center){
                    Text("铃声",color=Color(0xffabc0b9),fontSize=13.sp)
                    val bars = remember(singing) {
                        com.singalarm.system.PreviewBars(mixed=!singing).apply { overview() }
                    }
                    Canvas(Modifier.fillMaxWidth().heightIn(max=76.dp).aspectRatio(360f/106f).padding(vertical=2.dp)){
                        bars.draw(drawContext.canvas.nativeCanvas, size.width, size.height, waveProgress)
                    }
                }
                val theme = LocalAppTheme.current
                Row(
                    Modifier.fillMaxWidth().background(Color(theme.card), CircleShape)
                        .border(1.dp, Color(theme.border), CircleShape).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(36.dp).background(Color(theme.gradientStart), CircleShape)
                            .border(1.5.dp, Color(theme.accent), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = Color(theme.accent))
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(if (singing) "滑动开始跟唱" else "滑动关闭闹钟", color = Color(theme.muted), fontSize = 12.sp)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = Color(theme.muted))
                }
            }
        }
    }
}
