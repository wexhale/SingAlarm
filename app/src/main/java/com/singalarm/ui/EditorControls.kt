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
import com.singalarm.data.*
import kotlinx.coroutines.launch

internal fun durationLabel(n:Int)=if(n%60==0)"${n/60} 分钟" else "$n 秒"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrototypeSlider(value:Float,onValueChange:(Float)->Unit,valueRange:ClosedFloatingPointRange<Float>,modifier:Modifier=Modifier){
    val theme = LocalAppTheme.current
    Slider(value=value,onValueChange=onValueChange,valueRange=valueRange,modifier=modifier.fillMaxWidth().height(44.dp),
        thumb={Spacer(Modifier.size(16.dp).background(ProtoAccent,CircleShape))},
        track={state->
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color(theme.border),CircleShape)){
                Spacer(Modifier.fillMaxWidth(((state.value-valueRange.start)/(valueRange.endInclusive-valueRange.start)).coerceIn(0f,1f))
                    .fillMaxHeight().background(ProtoAccent,CircleShape))
            }
        })
}

@Composable
internal fun LabelPage(draft:Alarm,update:(Alarm)->Unit,close:()->Unit){
    val theme = LocalAppTheme.current
    val ctx=LocalContext.current
    val prefs=remember{Prefs.shared(ctx)}
    val repository = remember(ctx) { AlarmRepository(ctx) }
    val dao = remember(ctx) { Store.get(ctx).dao() }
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
                    repository.renameOrDeleteLabel(previous, value.ifEmpty { null })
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
                SmoothIconButton(close){Icon(Icons.Outlined.ChevronLeft,"返回",tint=Color(theme.muted))}
                Text("标签",Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.Bold)
                SmoothIconButton({target="";input="";mode="新增"},accent=true){Icon(Icons.Outlined.Add,"新增标签",tint=Color(theme.muted))}
            }
            HorizontalDivider(color=Color(theme.border))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp,vertical=20.dp)
                .clip(RoundedCornerShape(14.dp)),verticalArrangement=Arrangement.spacedBy(1.dp)){
                val rows:List<String?> = listOf("")+names+if(mode=="新增")listOf(null) else emptyList()
                rows.forEach{ name->
                    val editing=(name==null && mode=="新增") || (name!=null && name.isNotEmpty() && name==target && (mode=="修改" || mode=="删除"))
                    Row(Modifier.fillMaxWidth().background(Color(theme.card)).heightIn(min=58.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                        if(editing){
                            if(mode=="删除")Text("删除「$name」？",Modifier.weight(1f))
                            else OutlinedTextField(input,{input=it.take(60)},Modifier.weight(1f),singleLine=true,placeholder={Text("标签名称")})
                            SmoothIconButton({commit()},enabled=!busy,accent=true){Icon(Icons.Outlined.Check,"确认",tint=Color(theme.muted).copy(alpha=if(busy) .38f else 1f))}
                            SmoothIconButton({mode=""}){Icon(Icons.Outlined.Close,"取消",tint=Color(theme.muted))}
                        } else if(name!=null){
                            Text(name.ifEmpty{"无标签"}+if(draft.label==name)"　✓" else "",Modifier.weight(1f).clickable{update(draft.copy(label=name));close()}.padding(vertical=15.dp))
                            if(name.isNotEmpty()){
                                SmoothIconButton({target=name;input=name;mode="修改"}){Icon(Icons.Outlined.Edit,"重命名 $name",tint=Color(theme.muted))}
                                SmoothIconButton({target=name;mode="删除"}){Icon(Icons.Outlined.Delete,"删除 $name",tint=Color(theme.muted))}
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
    val theme = LocalAppTheme.current
    val initial=if(snooze)draft.snoozeSeconds else draft.durationSeconds
    val times=remember(initial){val base=(30..60).toList()+(1..30).map{it*60};if(initial in base)base else base+initial}
    var seconds by rememberSaveable{mutableIntStateOf(initial)}
    var count by rememberSaveable{mutableIntStateOf(draft.snoozeCount)}
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter){
            Spacer(
                Modifier.matchParentSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = close
                )
            )
            Column(Modifier.fillMaxWidth().background(Color(theme.card),RoundedCornerShape(topStart=20.dp,topEnd=20.dp)).padding(bottom=20.dp)){
                Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically){
                    SmoothIconButton(close){Icon(Icons.Outlined.ChevronLeft,"返回",tint=Color(theme.muted))}
                    Text(if(snooze)"再响" else "响铃时长",Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.Bold)
                    SmoothIconButton({apply(if(snooze)draft.copy(snoozeSeconds=seconds,snoozeCount=count) else draft.copy(durationSeconds=seconds))},accent=true){Icon(Icons.Outlined.Check,"应用",tint=Color(theme.muted))}
                }
                HorizontalDivider(color=Color(theme.border))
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
    val theme = LocalAppTheme.current
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally){
        Text(caption,color=Color(theme.muted))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(220.dp),contentAlignment=Alignment.Center){
            Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(theme.gradientStart),RoundedCornerShape(12.dp)))
            WheelPicker(initial, count, 44.dp, modifier = Modifier.fillMaxWidth(), change = change) { i, selected ->
                Text(label(i), color = if (i == selected) ProtoAccent else Color(theme.muted),
                    fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
