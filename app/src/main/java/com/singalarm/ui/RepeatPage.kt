package com.singalarm.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.singalarm.data.Alarm
import com.singalarm.system.OccurrenceCalculator
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val accent: Color @Composable get() = Color(LocalAppTheme.current.accent)
private val surface: Color @Composable get() = Color(LocalAppTheme.current.card)
private val muted: Color @Composable get() = Color(LocalAppTheme.current.muted)
private val normal: Color @Composable get() = Color(LocalAppTheme.current.foreground)
private val option: Color @Composable get() = Color(LocalAppTheme.current.card)
private val active: Color @Composable get() = Color(LocalAppTheme.current.gradientStart)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun RepeatPage(page:String,a:Alarm,update:(Alarm)->Unit,open:(String)->Unit,back:()->Unit) {
    RepeatPage(a,update)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeatPage(a: Alarm, update: (Alarm) -> Unit) {
    var overlay by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now()
    val anchor = rememberSaveable { if (a.repeat == "每隔N天") a.anchorDay else today.toEpochDay() }
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        listOf("仅一次","每天","工作日","周末","自定义","每隔N天").forEach { rule ->
            val selected = a.repeat == rule
            val interval = rule == "每隔N天"
            val rowBg by animateColorAsState(if (selected) active else option, SmoothMotion.colorSpec(), label = "repeatRowBg")
            val rowText by animateColorAsState(if (selected) accent else normal, SmoothMotion.colorSpec(), label = "repeatRowText")
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(rowBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = selected)
                ) { if(interval) overlay="间隔" else update(a.copy(repeat=rule)) }
                .heightIn(min=44.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(interval) "每隔几天" else rule,Modifier.weight(1f),color=rowText)
                Text(when {selected && interval -> "${a.interval} 天　✓"; selected -> "✓"; interval -> "›"; else -> ""},color=accent)
            }
            if(selected && rule=="自定义") FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                "一二三四五六日".forEachIndexed { i,c ->
                    val bit=1 shl i
                    val on=(a.weekdays and bit)!=0
                    val chipInteraction = remember { MutableInteractionSource() }
                    val chipBg by animateColorAsState(if (on) active else option, SmoothMotion.colorSpec(), label = "dayChipBg$i")
                    val chipText by animateColorAsState(if (on) accent else normal, SmoothMotion.colorSpec(), label = "dayChipText$i")
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(chipBg)
                        .clickable(
                            interactionSource = chipInteraction,
                            indication = rememberSmoothIndication(accent = on)
                        ){update(a.copy(weekdays=a.weekdays xor bit))}
                        .heightIn(min=44.dp).padding(horizontal=15.dp),contentAlignment=Alignment.Center){
                        Text("周$c",color=chipText)
                    }
                }
            }
        }
    }
    when(overlay){
        "间隔" -> IntervalDialog(a.interval,{overlay=""}) { n ->
            update(a.copy(repeat="每隔N天",interval=n,anchorDay=anchor))
            overlay="日历"
        }
        "日历" -> CalendarDialog(a){overlay=""}
    }
}

@Composable
private fun IntervalDialog(initial:Int,close:()->Unit,apply:(Int)->Unit){
    val theme = LocalAppTheme.current
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter){
            Spacer(
                Modifier.matchParentSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)
                    .clearAndSetSemantics {}
            )
            val shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(surface).border(1.dp,Color(theme.border),shape)){
                val range = OccurrenceCalculator.intervalRange
                var selected by rememberSaveable { mutableIntStateOf(initial.coerceIn(range)) }
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=6.dp,bottom=14.dp),verticalAlignment=Alignment.CenterVertically){
                    SmoothIconButton(close,Modifier.size(44.dp)){Icon(Icons.Outlined.ChevronLeft,"返回重复页面",tint=muted)}
                    Text("间隔天数",Modifier.weight(1f).padding(start=14.dp),color=normal,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    SmoothIconButton({apply(selected)},Modifier.size(44.dp),accent=true){Icon(Icons.Outlined.Check,"确认间隔天数",tint=accent)}
                }
                HorizontalDivider(color=Color(theme.border))
                Column(Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Text("天数",color=muted)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                        Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(theme.gradientStart)))
                        WheelPicker(initial.coerceIn(range) - 1, range.last, 44.dp,
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = "间隔天数"
                                stateDescription = "$selected 天"
                            }, animateTap = false, change = { selected = it + 1 }) { index, current ->
                            Text("${index + 1} 天", color = if (index == current) accent else muted,
                                fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDialog(alarm: Alarm, close: () -> Unit){
    val theme = LocalAppTheme.current
    val now by produceState(initialValue = Instant.now()) {
        while (true) {
            value = Instant.now()
            kotlinx.coroutines.delay(60_000L - value.toEpochMilli() % 60_000L)
        }
    }
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val calculator = remember(alarm, zone) {
        OccurrenceCalculator(alarm.hour, alarm.minute, "每隔N天", alarm.weekdays,
            alarm.interval, alarm.anchorDay, zone, alarm.skipAt)
    }
    val after = now.toEpochMilli()
    val next = Instant.ofEpochMilli(requireNotNull(calculator.next(after))).atZone(zone).toLocalDate()
    val offset = next.toEpochDay() - today.toEpochDay()
    val weeks=remember(today,offset){
        (0L..maxOf(30L,offset)).map(today::plusDays)
            .groupBy{it.withDayOfMonth(1) to it.minusDays(it.dayOfWeek.value-1L)}.values.toList()
    }
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    fun rings(date: LocalDate) = calculator.ringsOn(date, after)
    val selected = selectedDay?.let(LocalDate::ofEpochDay) ?: next
    val format=remember{DateTimeFormatter.ofPattern("yyyy年M月d日EEEE",Locale.CHINA)}
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        val shape=RoundedCornerShape(18.dp)
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).clip(shape).background(surface)
            .border(1.dp,Color(theme.border),shape).padding(20.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("响铃日历",Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold,color=normal)
                SmoothIconButton(close,Modifier.size(44.dp)){Icon(Icons.Outlined.Close,"返回重复页面",tint=muted)}
            }
            val maxHeight=(LocalConfiguration.current.screenHeightDp*.48f).dp
            Column(Modifier.fillMaxWidth().padding(vertical=16.dp).heightIn(max=maxHeight)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Spacer(Modifier.width(30.dp))
                    "一二三四五六日".forEach {
                        Text("周$it",Modifier.weight(1f).background(Color(theme.card)).padding(vertical=6.dp),
                            color=Color(theme.foreground),fontSize=12.sp,textAlign=TextAlign.Center,maxLines=1)
                    }
                }
                val list=rememberLazyListState()
                LaunchedEffect(next,list.layoutInfo.viewportEndOffset){
                    val row=weeks.indexOfFirst{next in it}
                    val visible=list.layoutInfo.visibleItemsInfo
                    if(visible.isNotEmpty() && row>visible.last().index)list.scrollToItem((row-visible.size+2).coerceAtLeast(0))
                }
                LazyColumn(state=list,verticalArrangement=Arrangement.spacedBy(4.dp)){
                    items(weeks.size){ index ->
                        val week=weeks[index]
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                            Text(if(index==0||week.first().dayOfMonth==1)"${week.first().monthValue}月" else "",Modifier.width(30.dp),
                                fontSize=12.sp,textAlign=TextAlign.Center,color=Color(theme.muted))
                            for(dow in 1..7){
                                val date=week.firstOrNull{it.dayOfWeek.value==dow}
                                if(date==null)Spacer(Modifier.weight(1f)) else {
                                    val ring=rings(date)
                                    Box(Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(6.dp)).background(if(ring)Color(theme.accent) else Color(theme.card))
                                        .clickable{selectedDay=date.toEpochDay()}.semantics{contentDescription=date.format(format)+if(ring)" · 响铃" else " · 休息"},
                                        contentAlignment=Alignment.Center){
                                        Text(date.dayOfMonth.toString(),fontSize=14.sp,color=if(ring)Color(theme.background) else Color(theme.muted),
                                            fontWeight=if(ring)FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text((if(selectedDay != null)"" else "下次 · ")+selected.format(format)+(if(rings(selected))" · 响铃" else " · 休息"),color=accent,fontSize=15.sp)
        }
    }
}
