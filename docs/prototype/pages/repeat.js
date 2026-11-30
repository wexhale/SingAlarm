function weeklyDays(n){return Array.from({length:n},(_,i)=>(1+Math.floor(i*7/n))%7);}
function dayNumber(d){return Date.UTC(d.getFullYear(),d.getMonth(),d.getDate())/86400000;}
function alarmDate(now,a){
 const first=scheduledDate(now,a);
 if(first && +first===a.skipAt)return a.repeat==='仅一次'?null:scheduledDate(first,a);
 return first;
}
function scheduledDate(now,a){
 const n=Number(a.interval)||2;
 if(a.repeat==='每周指定次数')return nextAlarmDate(now,a.time,'自定义',weeklyDays(Number(a.count)||3));
 if(a.repeat!=='每隔N天')return nextAlarmDate(now,a.time,a.repeat,a.repeatDays);
 const [h,m]=a.time.split(':').map(Number),anchor=a.anchor??dayNumber(now);
 for(let i=0;i<=n;i++){const d=new Date(now.getFullYear(),now.getMonth(),now.getDate()+i,h,m);if(d>now&&(dayNumber(d)-anchor)%n===0)return d;}
}
function rules(){
 const body=screenView('重复');let rule=draft.repeat,days=[...(draft.repeatDays||[])],count=draft.count||3,interval=draft.interval||2;
 function layer(title,kind){
   const overlay=document.createElement('div'),dialog=document.createElement('dialog');
   overlay.className='ruleOverlay '+kind;dialog.className='repeatDialog';dialog.setAttribute('aria-label',title);
   overlay.append(dialog);extra.append(overlay);dialog.show();body.inert=true;body.previousElementSibling.inert=true;
   dialog.onclose=()=>{overlay.remove();if(!extra.querySelector('dialog[open]')){body.inert=false;body.previousElementSibling.inert=false;body.querySelector('.repeatOption:last-child')?.focus();}};
   overlay.onclick=e=>{if(e.target===overlay)dialog.close();};
   return dialog;
 }
 function pickInterval(){
   const dialog=layer('间隔天数','wheelOverlay'),head=document.createElement('header'),rail=document.createElement('div');
   head.className='subhead';rail.className='pickerRails';
   const title=document.createElement('h2');title.textContent='间隔天数';
   head.append(command('‹',()=>dialog.close()),title,iconAction('确认间隔天数','check',()=>{
     interval=selected();rule='每隔N天';dialog.close();paint();showDates();
   }));
   dialog.append(head,rail);
   const selected=appendPickerWheel(rail,'天数',Array.from({length:90},(_,i)=>i+1),n=>n+' 天',interval);
   rail.querySelector('.snapWheel').focus();
 }
 function showDates(){
   const dialog=layer('响铃日历','heatOverlay'),today=new Date();
   const origin=dayNumber(today),anchor=draft.repeat==='每隔N天'?draft.anchor??origin:origin;
   const next=((anchor-origin)%interval+interval)%interval||Number(interval);
   const end=Math.max(30,next);
   dialog.innerHTML='<header><h2>响铃日历</h2></header><div class="weekScroll"><div class="weekChart"></div></div><p class="dateDetail"></p>';
   dialog.querySelector('header').append(iconAction('返回重复页面','x',()=>dialog.close()));
   const grid=dialog.querySelector('.weekChart'),detail=dialog.querySelector('p');
   function place(el,column,row){el.style.gridColumn=column;el.style.gridRow=row;grid.append(el);}
   [...'一二三四五六日'].forEach((w,i)=>{const el=document.createElement('small');el.className='weekdayHead';el.textContent='周'+w;place(el,i+2,1);});
   let nextCell;
   let row=2;
   for(let i=0;i<=end;i++){
     const day=new Date(today);day.setDate(today.getDate()+i);
     const col=(day.getDay()+6)%7+2;
     const startsMonth=day.getDate()===1;
     if(i>0&&(col===2||startsMonth))row++;
     if(i===0||startsMonth){
       const month=document.createElement('small');month.dataset.week=row;place(month,1,row);
       const label=document.createElement('span');label.textContent=(day.getMonth()+1)+'月';month.append(label);
     }
     const rings=(origin+i-anchor)%interval===0;
     const label=day.toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long'})+' · '+(rings?'响铃':'休息');
     const cell=command(String(day.getDate()),()=>detail.textContent=label);
     cell.setAttribute('aria-label',label);cell.title=label;cell.className=rings?'ringDay':'restDay';place(cell,col,row);
     if(i===next){nextCell=cell;detail.textContent='下次 · '+label;}
   }
   dialog.querySelector('button').focus();requestAnimationFrame(()=>nextCell?.scrollIntoView({block:'nearest',inline:'nearest'}));
 }
 function paint(){body.replaceChildren();['仅一次','每天','工作日','周末','自定义','每隔N天'].forEach(r=>{
 const isInterval=r==='每隔N天';
 const b=command(isInterval?'每隔几天':r,()=>{
   if(isInterval){pickInterval();return;}
   rule=r;paint();
 });
 b.className='option repeatOption';b.setAttribute('aria-pressed',String(rule===r));
 const tail=document.createElement('span');tail.textContent=rule===r?(isInterval?interval+' 天　✓':'✓'):(isInterval?'›':'');
 b.append(tail);body.append(b);
 if(r===rule && r==='自定义'){const rail=document.createElement('div');rail.className='modes';[1,2,3,4,5,6,0].forEach(d=>{const x=command('周'+weekdayNames[d],()=>{days=days.includes(d)?days.filter(v=>v!==d):[...days,d];paint();});x.setAttribute('aria-pressed',days.includes(d));rail.append(x);});body.append(rail);}
 });const done=command('✓',()=>{Object.assign(draft,{repeat:rule,repeatDays:days,count,interval,anchor:rule==='每隔N天'&&draft.repeat==='每隔N天'?draft.anchor??dayNumber(new Date()):dayNumber(new Date())});paintProperties();updateCountdown();closeScreen();});done.disabled=rule==='自定义'&&!days.length;done.setAttribute('aria-label','应用重复规则');const header=body.previousElementSibling;header.querySelector('.apply')?.remove();done.className='apply';header.append(done);}
 paint();
}
function openRuleDialog(title){
 const d=document.createElement('dialog');d.className='choice-dialog ruleSheet';const h=document.createElement('h2');h.textContent=title;d.append(h);extra.append(d);d.setAttribute('aria-label',title);d.onclose=()=>d.remove();d.showModal();return d;
}
