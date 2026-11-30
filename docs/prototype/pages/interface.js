let sessionTimer, screenBack, screenOrigin;
const extra=byId('extra-screen');
const nextSpectrum=document.querySelector('.nextSpectrum');
for(const height of [12,19,29,22,16,31,44,58,47,34,25,33,48,39,27,18,23,34,28,17,10]){
 const bar=document.createElement('i');bar.style.height=height+'px';nextSpectrum.append(bar);
}
function command(label,fn){const b=document.createElement('button');b.type='button';b.textContent=label;b.onclick=fn;return b;}
function screenView(name,back=closeScreen){
 extra.classList.remove('pickerScreen');clearInterval(sessionTimer);
 if(extra.hidden){screenOrigin=document.activeElement;history.pushState({...history.state,extra:true},'');}
 extra.hidden=false;app.inert=true;editor.inert=true;extra.replaceChildren();screenBack=back;
 const head=document.createElement('header');head.className='subhead';const previous=command('‹',back);previous.setAttribute('aria-label','返回');const h=document.createElement('h1');h.textContent=name;head.append(previous,h);
 const body=document.createElement('div');body.className='subbody';extra.append(head,body);previous.focus();return body;
}
function hideExtra(){clearInterval(sessionTimer);extra.hidden=true;app.inert=false;editor.inert=false;screenOrigin?.focus();}
function closeScreen(){if(history.state?.extra)history.back();else hideExtra();}
window.addEventListener('popstate',e=>{if(!extra.hidden){e.stopImmediatePropagation();hideExtra();}},true);
document.addEventListener('keydown',e=>{if(!extra.hidden&&e.key==='Escape'){e.preventDefault();e.stopImmediatePropagation();const dialog=extra.querySelector('dialog[open]');if(dialog)dialog.close();else screenBack();}},true);
function signalArt(voice=false){
 let paths='';for(let j=0;j<24;j++){let d='';for(let x=0;x<=360;x+=2){const env=Math.sin(Math.PI*x/360)**.7;const y=53+env*(Math.sin(x/37+j*.115)*24+Math.sin(x/18+j*.09)*10+(j-12)*1.28);d+=(x?' L':'M')+x+' '+y.toFixed(1);}
 const color=voice?'#b9a4fc':j<12?'#74dce4':'#aaadff';paths+='<path d="'+d+'" fill="none" stroke="'+color+'" stroke-width=".8" opacity=".76"/>';}
 return '<svg class="signal" viewBox="0 0 360 106" aria-hidden="true">'+paths+'</svg>';
}
function homeSummary(){const now=new Date(),items=alarms.filter(a=>a.on).map(a=>({a,d:alarmDate(now,a)})).filter(x=>x.d).sort((a,b)=>a.d-b.d);const first=items[0];byId('next-time').textContent=first?.a.time||'—';const mins=first?Math.ceil((first.d-now)/60000):0;byId('next-day').textContent=first?'距下次响铃 '+(mins>=60?Math.floor(mins/60)+' 小时 ':'')+(mins%60)+' 分钟':'暂无已开启的闹钟';byId('alarm-total').textContent=String(alarms.length).padStart(2,'0');}
function choiceDialog(title,choices){
 const dialog=document.createElement('dialog');dialog.className='choice-dialog';dialog.setAttribute('aria-label',title);const heading=document.createElement('h2');heading.textContent=title;dialog.append(heading);
 choices.forEach(([label,act])=>dialog.append(command(label,()=>{dialog.close();act();})));
 dialog.onclose=()=>dialog.remove();document.querySelector('.phone-content').append(dialog);dialog.showModal();
}
function switchAlarm(a){
 function finish(){persist();renderAlarms();}
 if(!a.on){a.on=true;delete a.skipAt;finish();return;}
 const next=scheduledDate(new Date(),a);
 const actions=[['完全关闭',()=>{a.on=false;delete a.skipAt;finish();}]];
 if(next&&+next!==a.skipAt)actions.push(['仅关闭下一次',()=>{a.skipAt=+next;if(a.repeat==='仅一次')a.on=false;finish();}]);
 else actions.push(['恢复下次响铃',()=>{delete a.skipAt;finish();}]);
 actions.push(['取消',()=>{}]);choiceDialog(a.time+' 闹钟',actions);
}
byId('default-choose').addEventListener('click',e=>{e.stopImmediatePropagation();music('default');},true);
repeatTrigger.addEventListener('click',e=>{e.stopImmediatePropagation();rules();},true);
for(const b of propertyButtons)b.addEventListener('click',e=>{e.stopImmediatePropagation();if(b.dataset.panel==='ring')music('edit');else if(['minutes','snooze'].includes(b.dataset.panel))timingOptions(b.dataset.panel==='snooze');else labels();},true);
for(const a of alarms){
 if(a.repeat==='每周指定次数'){a.repeat='自定义';a.repeatDays=weeklyDays(Number(a.count)||3);}
 a.vibration??=settings.vibration??true;
}
settings.tracks??=[];
for(const name of new Set([settings.defaultRing,...alarms.map(a=>a.ring)].filter(Boolean))){
 if(!library.some(t=>t[0]===name)&&!settings.tracks.some(t=>t.name===name))settings.tracks.push({name,ready:true});
}
extendedSettings();persist();renderAlarms();homeSummary();setInterval(homeSummary,30000);
function glyph(key){
 const paths={upload:'M12 16V3m-5 5 5-5 5 5M4 15v5h16v-5',plus:'M12 4v16M4 12h16',check:'m4 12 5 5 11-12',x:'m6 6 12 12M18 6 6 18',edit:'m4 16 12-12 4 4L8 20H4z',trash:'M3 6h18M8 6V3h8v3M6 7l1 14h10l1-14',play:'m7 4 13 8-13 8z',pause:'M8 5v14M16 5v14',mic:'M9 5a3 3 0 016 0v6a3 3 0 01-6 0zM5 11a7 7 0 0014 0M12 18v4',bell:'M5 16l2-3V9a5 5 0 0110 0v4l2 3H5zm5 3h4',clock:'M21 12a9 9 0 11-18 0 9 9 0 0118 0zM12 6v6l4 3'};
 return '<svg class="toolGlyph" viewBox="0 0 24 24" aria-hidden="true"><path d="'+paths[key]+'"/></svg>';
}
function iconAction(label,key,fn){const b=command('',fn);b.className='iconTool';b.setAttribute('aria-label',label);b.title=label;b.innerHTML=glyph(key);return b;}
function binaryRow(name,value,change,icon){
 const b=command('',()=>{value=!value;b.setAttribute('aria-checked',value);change(value);});b.className='binaryRow';b.setAttribute('role','switch');b.setAttribute('aria-checked',value);if(icon)b.innerHTML=glyph(icon);b.append(name);b.insertAdjacentHTML('beforeend','<span class="switchKnob" aria-hidden="true"></span>');return b;
}
