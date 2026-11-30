package com.singalarm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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

private val accent = Color(0xffa2f5da)
private val surface = Color(0xff1c2222)
private val muted = Color(0xffa3aaa7)
private val normal = Color(0xffecf4f0)
private val option = Color(0xff232a2b)
private val active = Color(0xff25473e)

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
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if(selected) active else option)
                .clickable { if(interval) overlay="间隔" else update(a.copy(repeat=rule)) }
                .heightIn(min=44.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(interval) "每隔几天" else rule,Modifier.weight(1f),color=if(selected) accent else normal)
                Text(when {selected && interval -> "${a.interval} 天　✓"; selected -> "✓"; interval -> "›"; else -> ""},color=accent)
            }
            if(selected && rule=="自定义") FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                "一二三四五六日".forEachIndexed { i,c ->
                    val bit=1 shl i
                    val on=(a.weekdays and bit)!=0
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if(on)active else option)
                        .clickable{update(a.copy(weekdays=a.weekdays xor bit))}
                        .heightIn(min=44.dp).padding(horizontal=15.dp),contentAlignment=Alignment.Center){
                        Text("周$c",color=if(on)accent else normal)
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
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter){
            Spacer(Modifier.matchParentSize().clickable(onClick=close).clearAndSetSemantics{})
            val shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(surface).border(1.dp,Color(0xff303638),shape)){
                val range = OccurrenceCalculator.intervalRange
                val list=rememberLazyListState(initial.coerceIn(range)-1)
                val scope=rememberCoroutineScope()
                val step=with(LocalDensity.current){44.dp.roundToPx()}
                val selected by remember { derivedStateOf {
                    (list.firstVisibleItemIndex + 1 + if(list.firstVisibleItemScrollOffset>=step/2)1 else 0).coerceIn(range)
                } }
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=6.dp,bottom=14.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(close,Modifier.size(44.dp)){Icon(Icons.Outlined.ChevronLeft,"返回重复页面",tint=normal)}
                    Text("间隔天数",Modifier.weight(1f).padding(start=14.dp),color=normal,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    IconButton({apply(selected)},Modifier.size(44.dp)){Icon(Icons.Outlined.Check,"确认间隔天数",tint=accent)}
                }
                HorizontalDivider(color=Color(0xff303638))
                Column(Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Text("天数",color=muted)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                        Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(0xff30463f)))
                        LazyColumn(Modifier.fillMaxSize().semantics{contentDescription="间隔天数";stateDescription="$selected 天"},
                            state=list,contentPadding=PaddingValues(vertical=88.dp),flingBehavior=rememberSnapFlingBehavior(list)){
                            items(range.last){ index ->
                                val n=index+1
                                Box(Modifier.fillMaxWidth().height(44.dp).clickable{scope.launch{list.scrollToItem(index)}},contentAlignment=Alignment.Center){
                                    Text("$n 天",color=if(n==selected)accent else muted,fontWeight=if(n==selected)FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDialog(alarm: Alarm, close: () -> Unit){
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
            .border(1.dp,Color(0xff303638),shape).padding(20.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("响铃日历",Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold,color=normal)
                IconButton(close,Modifier.size(44.dp)){Icon(Icons.Outlined.Close,"返回重复页面",tint=normal)}
            }
            val maxHeight=(LocalConfiguration.current.screenHeightDp*.48f).dp
            Column(Modifier.fillMaxWidth().padding(vertical=16.dp).heightIn(max=maxHeight)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Spacer(Modifier.width(30.dp))
                    "一二三四五六日".forEach {
                        Text("周$it",Modifier.weight(1f).background(Color(0xff212627)).padding(vertical=6.dp),
                            color=Color(0xffd9e3df),fontSize=12.sp,textAlign=TextAlign.Center,maxLines=1)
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
                                fontSize=12.sp,textAlign=TextAlign.Center,color=Color(0xffc4cac7))
                            for(dow in 1..7){
                                val date=week.firstOrNull{it.dayOfWeek.value==dow}
                                if(date==null)Spacer(Modifier.weight(1f)) else {
                                    val ring=rings(date)
                                    Box(Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(6.dp)).background(if(ring)Color(0xff92dec2) else Color(0xff303537))
                                        .clickable{selectedDay=date.toEpochDay()}.semantics{contentDescription=date.format(format)+if(ring)" · 响铃" else " · 休息"},
                                        contentAlignment=Alignment.Center){
                                        Text(date.dayOfMonth.toString(),fontSize=14.sp,color=if(ring)Color(0xff102b20) else Color(0xffc4cac7),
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
