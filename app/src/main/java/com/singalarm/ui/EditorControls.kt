package com.singalarm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.room.withTransaction
import com.singalarm.data.*
import com.singalarm.system.AlarmScheduler
import kotlinx.coroutines.launch

internal fun durationLabel(n:Int)=if(n%60==0)"${n/60} 分钟" else "$n 秒"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrototypeSlider(value:Float,onValueChange:(Float)->Unit,valueRange:ClosedFloatingPointRange<Float>,modifier:Modifier=Modifier){
    Slider(value=value,onValueChange=onValueChange,valueRange=valueRange,modifier=modifier.fillMaxWidth().height(44.dp),
        thumb={Spacer(Modifier.size(16.dp).background(ProtoAccent,CircleShape))},
        track={state->
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0xff59625f),CircleShape)){
                Spacer(Modifier.fillMaxWidth(((state.value-valueRange.start)/(valueRange.endInclusive-valueRange.start)).coerceIn(0f,1f))
                    .fillMaxHeight().background(ProtoAccent,CircleShape))
            }
        })
}

@Composable
internal fun LabelPage(draft:Alarm,update:(Alarm)->Unit,close:()->Unit){
    val ctx=LocalContext.current
    val prefs=remember{Prefs.shared(ctx)}
    val database=remember{Store.get(ctx)}
    val dao=database.dao()
    val alarms by dao.observeAlarms().collectAsState(emptyList())
    var saved by remember{mutableStateOf(prefs.getStringSet("labels",emptySet()).orEmpty().toSet())}
    val names=(saved+alarms.map{it.label}+draft.label).filter{it.isNotBlank()}.distinct()
    var mode by rememberSaveable{mutableStateOf("")}
    var target by rememberSaveable{mutableStateOf("")}
    var input by rememberSaveable{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    fun commit(){
        val value=if(mode=="删除") "" else input.trim()
        if(busy || mode!="删除" && value.isEmpty())return
        val previous=target
        val adding=mode=="新增"
        busy=true
        scope.launch{
            try{
                if(previous.isNotBlank()){
                    val changed=database.withTransaction{
                        dao.alarms().filter{it.label==previous}.map{it.copy(label=value)}.also{rows->rows.forEach{dao.putAlarm(it)}}
                    }
                    changed.forEach{AlarmScheduler.sync(ctx,it)}
                }
                saved=(names.toSet()-previous+value).filter{it.isNotBlank()}.toSet()
                prefs.edit().putStringSet("labels",saved).apply()
                if(adding || previous==draft.label)update(draft.copy(label=value))
                mode=""
            }finally{busy=false}
        }
    }
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false)){
        Column(Modifier.fillMaxSize().background(ProtoBackground)){
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(close){Icon(Icons.Outlined.ChevronLeft,"返回")}
                Text("标签",Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.Bold)
                IconButton({target="";input="";mode="新增"}){Icon(Icons.Outlined.Add,"新增标签")}
            }
            HorizontalDivider(color=Color(0xff303638))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp,vertical=20.dp)
                .clip(RoundedCornerShape(14.dp)),verticalArrangement=Arrangement.spacedBy(1.dp)){
                val rows:List<String?> = listOf("")+names+if(mode=="新增")listOf(null) else emptyList()
                rows.forEach{ name->
                    val editing=(name==null && mode=="新增") || (name!=null && name.isNotEmpty() && name==target && (mode=="修改" || mode=="删除"))
                    Row(Modifier.fillMaxWidth().background(Color(0xff1c2022)).heightIn(min=58.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                        if(editing){
                            if(mode=="删除")Text("删除「$name」？",Modifier.weight(1f))
                            else OutlinedTextField(input,{input=it.take(60)},Modifier.weight(1f),singleLine=true,placeholder={Text("标签名称")})
                            IconButton({commit()},enabled=!busy){Icon(Icons.Outlined.Check,"确认")}
                            IconButton({mode=""}){Icon(Icons.Outlined.Close,"取消")}
                        } else if(name!=null){
                            Text(name.ifEmpty{"无标签"}+if(draft.label==name)"　✓" else "",Modifier.weight(1f).clickable{update(draft.copy(label=name));close()}.padding(vertical=15.dp))
                            if(name.isNotEmpty()){
                                IconButton({target=name;input=name;mode="修改"}){Icon(Icons.Outlined.Edit,"重命名 $name")}
                                IconButton({target=name;mode="删除"}){Icon(Icons.Outlined.Delete,"删除 $name")}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TimingSheet(draft:Alarm,snooze:Boolean,apply:(Alarm)->Unit,close:()->Unit){
    val initial=if(snooze)draft.snoozeSeconds else draft.durationSeconds
    val times=remember(initial){val base=(30..60).toList()+(1..30).map{it*60};if(initial in base)base else base+initial}
    var seconds by rememberSaveable{mutableIntStateOf(initial)}
    var count by rememberSaveable{mutableIntStateOf(draft.snoozeCount)}
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter){
            Spacer(Modifier.matchParentSize().clickable(onClick=close))
            Column(Modifier.fillMaxWidth().background(Color(0xff1c2022),RoundedCornerShape(topStart=20.dp,topEnd=20.dp)).padding(bottom=20.dp)){
                Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(close){Icon(Icons.Outlined.ChevronLeft,"返回")}
                    Text(if(snooze)"再响" else "响铃时长",Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.Bold)
                    IconButton({apply(if(snooze)draft.copy(snoozeSeconds=seconds,snoozeCount=count) else draft.copy(durationSeconds=seconds))}){Icon(Icons.Outlined.Check,"应用")}
                }
                HorizontalDivider(color=Color(0xff303638))
                Row(Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=20.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
                    TimingWheel(if(snooze)"间隔" else "时长",times.indexOf(initial),times.size,Modifier.weight(1f),
                        {i->if(i<=30)"${times[i]} 秒" else durationLabel(times[i])},{seconds=times[it]})
                    if(snooze) TimingWheel("重复次数",draft.snoozeCount,maxOf(10,draft.snoozeCount)+1,Modifier.weight(1f),{"$it 次"},{count=it})
                }
            }
        }
    }
}

@Composable
private fun TimingWheel(caption:String,initial:Int,count:Int,modifier:Modifier,label:(Int)->String,change:(Int)->Unit){
    val list=rememberLazyListState(initial)
    val rowPx=with(LocalDensity.current){44.dp.roundToPx()}
    val selected by remember{derivedStateOf{(list.firstVisibleItemIndex+if(list.firstVisibleItemScrollOffset>=rowPx/2)1 else 0).coerceIn(0,count-1)}}
    val notify by rememberUpdatedState(change)
    LaunchedEffect(selected){notify(selected)}
    val scope=rememberCoroutineScope()
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally){
        Text(caption,color=Color(0xffaab5ae))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(220.dp),contentAlignment=Alignment.Center){
            Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(0xff30463f),RoundedCornerShape(12.dp)))
            LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(vertical=88.dp),
                flingBehavior=rememberSnapFlingBehavior(list)){
                items(count){i-> Box(Modifier.fillMaxWidth().height(44.dp).clickable{scope.launch{list.animateScrollToItem(i)}},contentAlignment=Alignment.Center){
                    Text(label(i),color=if(i==selected)ProtoAccent else Color(0xffa3aaa7),fontWeight=if(i==selected)FontWeight.Bold else FontWeight.Normal)
                }}
            }
        }
    }
}
