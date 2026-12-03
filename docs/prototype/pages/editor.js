function editorExtras(){
 const box=byId('sing-options');box.replaceChildren();
 const enabled=draft.sing!==false;
 box.append(binaryRow('此闹钟震动',(draft.vibration??settings.vibration)!==false,value=>draft.vibration=value));
 const singingSwitch=binaryRow('跟唱闹钟',enabled,value=>{
   if(value && draft.ring==='静音'){
     editorExtras();
     const message='静音铃声无法跟唱，请先选择铃声';
     if(typeof homeChoiceDialog==='function')homeChoiceDialog(message,[],()=>{});
     else choiceDialog(message,[['知道了',()=>{}]]);
     return;
   }
   draft.sing=value;
   editorExtras();
   box.querySelector('.singingSwitch').focus();
 });
 singingSwitch.classList.add('singingSwitch');
 box.append(singingSwitch);
 if(enabled){const range=document.createElement('input');range.type='range';range.min=1;range.max=60;range.value=draft.target||settings.duration;const label=document.createElement('label');label.textContent='有效跟唱　'+range.value+' 秒';range.oninput=()=>{draft.target=+range.value;label.firstChild.textContent='有效跟唱　'+range.value+' 秒';};label.append(range);box.append(label);}
}
function labels(){
 const body=screenView('标签');
 const names=new Set([...(settings.labels||[]),...alarms.map(a=>a.label),draft.label].filter(Boolean));
 const choose=name=>{draft.label=name;paintProperties();closeScreen();};
 body.previousElementSibling.append(iconAction('新增标签','plus',()=>paint('add')));
 function paint(mode='',target=''){
 body.replaceChildren();
 for(const name of ['',...names,...(mode==='add'?[null]:[])]){
 const row=document.createElement('div');row.className='labelRow';
 if((mode==='add'&&name===null)||(mode&&target===name&&name)){
 const input=document.createElement('input');input.value=name||'';input.maxLength=60;input.placeholder='标签名称';input.setAttribute('aria-label','标签名称');
 if(mode==='delete'){const question=document.createElement('span');question.textContent='删除「'+name+'」？';row.append(question);}else row.append(input);
 const apply=()=>{const value=mode==='delete'?'':input.value.trim();if(!value&&mode!=='delete'){input.focus();return;}
 if(name){names.delete(name);for(const alarm of alarms)if(alarm.label===name)alarm.label=value;if(draft.label===name)draft.label=value;}
 if(value)names.add(value);if(mode==='add')draft.label=value;
 settings.labels=[...names];persist();renderAlarms();paintProperties();paint();};
 row.append(iconAction('确认','check',apply),iconAction('取消','x',()=>paint()));input.onkeydown=e=>{if(e.key==='Enter')apply();};
 }else{row.append(command((name||'无标签')+((draft.label||'')===name?'　✓':''),()=>choose(name)));
 if(name)row.append(iconAction('重命名 '+name,'edit',()=>paint('rename',name)),iconAction('删除 '+name,'trash',()=>paint('delete',name)));}
 body.append(row);}
 body.querySelector('input')?.focus();}
 paint();
}

function durationText(seconds){return seconds%60===0?seconds/60+' 分钟':seconds+' 秒';}
function timingOptions(snooze=false){
 const key=snooze?'snoozeSeconds':'ringSeconds',old=snooze?'snoozeMinutes':'ringMinutes';
 const initial=draft[key]??(draft[old]??5)*60;
 const body=screenView(snooze?'再响':'响铃时长');extra.classList.add('pickerScreen');
 const options=Array.from({length:31},(_,i)=>i+30).concat(Array.from({length:30},(_,i)=>(i+1)*60));
 if(!options.includes(initial))options.push(initial);
 const rail=document.createElement('div');rail.className='pickerRails';body.append(rail);
 const wheel=(...args)=>appendPickerWheel(rail,...args);
 const seconds=wheel(snooze?'间隔':'时长',options,(v,i)=>i<=30?v+' 秒':durationText(v),initial);
 const count=snooze?wheel('重复次数',Array.from({length:Math.max(10,draft.snoozeCount||0)+1},(_,i)=>i),v=>v+' 次',draft.snoozeCount||0):null;
 body.previousElementSibling.append(iconAction('应用','check',()=>{draft[key]=seconds();draft[old]=seconds()/60;if(count)draft.snoozeCount=count();paintProperties();closeScreen();}));
}
function appendPickerWheel(rail,label,values,format,current){
 const col=document.createElement('div'),caption=document.createElement('span'),list=document.createElement('div');caption.textContent=label;list.className='snapWheel';list.tabIndex=0;list.setAttribute('role','spinbutton');list.setAttribute('aria-label',label);
 const position=()=>Math.max(0,Math.min(values.length-1,Math.round(list.scrollTop/44)));
 function paint(){const pos=position();list.setAttribute('aria-valuenow',values[pos]);list.setAttribute('aria-valuetext',format(values[pos],pos));Array.from(list.children).forEach((el,i)=>el.classList.toggle('picked',i===pos));}
 values.forEach((v,i)=>{const el=document.createElement('div');el.textContent=format(v,i);el.onclick=()=>list.scrollTop=i*44;list.append(el);});
 list.onscroll=paint;list.onkeydown=e=>{if(e.key==='ArrowDown'||e.key==='ArrowUp'){e.preventDefault();list.scrollTop=(position()+(e.key==='ArrowDown'?1:-1))*44;}};
 col.append(caption,list);rail.append(col);list.scrollTop=Math.max(0,values.indexOf(current))*44;paint();return ()=>values[position()];}
