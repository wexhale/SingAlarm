package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.singalarm.data.*
import com.singalarm.system.AlarmScheduler
import java.time.*

private val Mint = Color(0xffa2f5da)
private val Panel = Color(0xff1b2021)
private val Edge = Color(0xff303638)
private val Secondary = Color(0xffabb8b4)

@Composable
private fun ClockWheel(name:String, limit:Int, value:Int, change:(Int)->Unit) {
    val list = rememberLazyListState(value)
    val scope = rememberCoroutineScope()
    val callback by rememberUpdatedState(change)
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.roundToPx() }
    val selected by remember(list,step) { derivedStateOf {
        (list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset >= step/2) 1 else 0).coerceIn(0,limit)
    } }
    LaunchedEffect(selected) { if (value != selected) callback(selected) }
    LazyColumn(Modifier.width(132.dp).height(240.dp).semantics { contentDescription=name },
        state=list, contentPadding=PaddingValues(vertical=96.dp),
        horizontalAlignment=Alignment.CenterHorizontally,flingBehavior=rememberSnapFlingBehavior(list)) {
        items(limit+1) { i ->
            val distance=kotlin.math.abs(selected-i)
            Box(Modifier.fillMaxWidth().height(48.dp).clickable { scope.launch {list.animateScrollToItem(i)} },contentAlignment=Alignment.Center) {
                Text("%02d".format(i),color=when(distance){0->Mint;1->Secondary;else->Secondary.copy(alpha=.35f)},
                    fontSize=if(distance==0)32.sp else 27.sp,fontWeight=if(distance==0)FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun Properties(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel),content=content)
}

@Composable
private fun Property(name:String,value:String,click:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).heightIn(min=56.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically){
        Text(name)
        Text(value,Modifier.weight(1f).padding(start=12.dp,end=8.dp),color=Secondary,textAlign=TextAlign.End,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text("›",color=Secondary,fontSize=21.sp)
    }
}

@Composable
internal fun Editor(a:Alarm,update:(Alarm)->Unit,open:(String)->Unit,tracks:List<Track>,delete:()->Unit){
    var panel by rememberSaveable { mutableStateOf("") }
    val title:(Int)->String=::durationLabel
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit){while(true){now=System.currentTimeMillis();kotlinx.coroutines.delay(15000)}}
    val next=AlarmScheduler.next(a.copy(enabled=true),now)
    val minutes=next?.let{(it-now+59999)/60000}
    val wait=minutes?.let{listOf(it/1440 to "天",it%1440/60 to "小时",it%60 to "分钟")
        .filter{part->part.first>0}.joinToString(" "){part->"${part.first} ${part.second}"}}
    Text(wait?.let{"距下次响铃 $it"}?:"请选择响铃时间",Modifier.fillMaxWidth().padding(top=32.dp,bottom=8.dp),textAlign=TextAlign.Center,color=Secondary)
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        Spacer(Modifier.width(264.dp).height(48.dp).background(Panel,RoundedCornerShape(10.dp)))
        Row { ClockWheel("小时",23,a.hour){update(a.copy(hour=it))};ClockWheel("分钟",59,a.minute){update(a.copy(minute=it))} }
    }
    Column(Modifier.padding(top=32.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
        Properties {Property("重复",a.ruleText()){open("重复")}}
        Properties {
            Property("铃声",tracks.find{it.uri==a.ringUri}?.name?:"系统闹钟铃声"){open("闹钟铃声")}
            HorizontalDivider(color=Edge)
            Property("标签",a.label.ifEmpty{"无"}){panel="标签"}
            HorizontalDivider(color=Edge)
            Property("响铃时长",title(a.durationSeconds)){panel="响铃时长"}
            HorizontalDivider(color=Edge)
            Property("再响",if(a.snoozeCount==0)"关闭" else "${title(a.snoozeSeconds)} · ${a.snoozeCount} 次"){panel="小睡"}
        }
        Column(Modifier.fillMaxWidth().background(Color(0xff1c2022),RoundedCornerShape(14.dp)).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Box(Modifier.fillMaxWidth().height(44.dp).background(Color(0xff232a2b),RoundedCornerShape(12.dp))
                .clickable{update(a.copy(singing=!a.singing))},contentAlignment=Alignment.Center){
                Text("跟唱关闭闹钟　"+if(a.singing)"开启" else "关闭")
            }
            if(a.singing){
                Text("有效跟唱　${a.targetSeconds} 秒",fontWeight=FontWeight.SemiBold)
                PrototypeSlider(a.targetSeconds.toFloat(),{update(a.copy(targetSeconds=kotlin.math.round(it).toInt()))},1f..60f)
            }
        }
        if(a.id!=0L) Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
            TextButton(delete){Text("删除闹钟",color=MaterialTheme.colorScheme.error)}
        }
    }
    if(panel=="标签") LabelPage(a,update){panel=""}
    else if(panel.isNotEmpty()) TimingSheet(a,panel=="小睡",{update(it);panel=""},{panel=""})
}

