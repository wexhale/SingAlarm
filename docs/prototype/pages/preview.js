function preview(){
 const body=screenView('预览'),rail=document.createElement('div');rail.className='lockRail';body.append(rail);
 const clock=()=>new Date().toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit'});
 for(const singing of [false,true]){
 const label=singing?'跟唱闹钟':'普通闹钟';
 const card=command("",()=>alarmExperience(singing));
 card.className='lockCard';card.setAttribute('aria-label','体验'+label);
 card.innerHTML='<small>'+new Date().toLocaleDateString('zh-CN',{month:'long',day:'numeric',weekday:'long'})+'</small><strong class="lockTime"></strong><span class="lockMode">'+label+'</span><span class="lockSong"></span><div class="lockSignals"><small>铃声</small>'+signalArt()+'</div><span class="miniGesture"><i></i>'+ (singing?'滑动开始跟唱':'滑动关闭闹钟')+'　›</span>';
 card.querySelector('.lockSong').textContent=settings.defaultRing||'千灯愿';rail.append(card);}
 const highlight=()=>Array.from(rail.children).forEach((c,i)=>c.classList.toggle("current",i===Number(rail.scrollLeft>(rail.scrollWidth-rail.clientWidth)/2)));rail.onscroll=highlight;highlight();
 const update=()=>rail.querySelectorAll('.lockTime').forEach(el=>el.textContent=clock());update();sessionTimer=setInterval(update,1000);
 rail.onkeydown=e=>{if(['ArrowLeft','ArrowRight'].includes(e.key)){e.preventDefault();const c=rail.children[Number(e.key==='ArrowRight')];c.focus();c.scrollIntoView({block:'nearest',inline:'start'});}};
}
function alarmExperience(singing){
 const body=screenView(singing?'跟唱闹钟':'普通闹钟',preview);
 body.classList.add('liveAlarm');
 const target=Number(settings.duration)||10;
 body.innerHTML='<header><small>模拟音频</small><strong class="bigClock"></strong><h2></h2></header><section class="liveMonitor"><small>铃声参考音量 <output></output></small>'+signalArt()+(singing?'<small>用户声音强度 <output></output></small>'+signalArt(true)+'<progress value="0"></progress><small class="total"></small>':'')+'</section><footer><h3 aria-live="polite"></h3><div class="liveControls"></div></footer>';
 body.querySelector('h2').textContent=settings.defaultRing||'千灯愿';
 body.querySelector('header small').textContent=singing?'跟唱模式 · 模拟录音':'普通模式 · 示范旋律';
 const audio=new (window.AudioContext||window.webkitAudioContext)();
 const tone=audio.createOscillator(),gain=audio.createGain(),reference=audio.createAnalyser();
 const patterns={'千灯愿':[60,64,67,69,67,64,62,60],'月光奏鸣曲':[56,61,64,56,61,64,56,61],'梦幻曲':[60,65,69,72,70,69,67,65]};
 const notes=patterns[settings.defaultRing]||patterns['千灯愿'];
 tone.type='sine';tone.connect(gain);gain.connect(reference);reference.connect(audio.destination);gain.gain.value=.08;tone.start();audio.resume().catch(()=>{});
 let disposed=false,noteIndex=-1,frequency=261.63;
 const samples=new Float32Array(2048),musicSamples=new Float32Array(2048);
 function release(){
   if(disposed)return;disposed=true;audio.close().catch(()=>{});observer.disconnect();window.removeEventListener('pagehide',release);
 }
 const observer=new MutationObserver(()=>{if(extra.hidden||!body.isConnected)release();});observer.observe(extra,{attributes:true,childList:true});window.addEventListener('pagehide',release);
 const monitor=body.querySelector('.liveMonitor');
 if(singing)Array.from(monitor.children).slice(2).forEach(el=>el.hidden=true);
 monitor.querySelectorAll('.signal').forEach((svg,i)=>{const bars=document.createElement('div');bars.className='liveBars'+(i?' voiceBars':'');bars.hidden=svg.hidden;bars.setAttribute('aria-hidden','true');for(let j=0;j<32;j++)bars.append(document.createElement('i'));svg.after(bars);});
 const controls=body.querySelector('.liveControls'),phase=body.querySelector('h3'),meter=body.querySelector('progress');
 if(meter)meter.max=target;
 const slide=document.createElement('label');
 slide.className='gestureTrack';slide.textContent=singing?'向右滑动，开始录音':'向右滑动，关闭闹钟';
 const slider=document.createElement('input');slider.type='range';slider.min=0;slider.max=100;slider.value=0;slide.append(slider);controls.append(slide);
 monitor.after(slide);
 let started=false,mode='等待人声',valid=0,last=performance.now(),finished=false,challenge=null,pending=false,micError='';
 function finish(message){
   finished=true;release();clearInterval(sessionTimer);challenge?.close();slide.remove();body.classList.add('success');phase.textContent=message;
   body.querySelectorAll('.signal').forEach(svg=>svg.style.transform='scaleY(.02)');
   body.querySelectorAll('output').forEach(o=>o.textContent='0%');
   controls.replaceChildren(command('返回预览',preview));
 }
 let dragging=false;
 slider.onpointerdown=e=>{e.preventDefault();slider.focus();const rect=slider.getBoundingClientRect();if(e.clientX-rect.left>44)return;dragging=true;slider.setPointerCapture(e.pointerId);};
 slider.onpointermove=e=>{if(dragging){const rect=slider.getBoundingClientRect();slider.value=100*(e.clientX-rect.left-12)/(rect.width-24);}};
 function activate(){
   if(+slider.value<95){slider.value=0;return;}
   if(!singing){finish('闹钟已关闭');return;}
   if(started)return;
   started=true;slide.remove();
   Array.from(monitor.children).forEach(el=>el.hidden=false);
   const modes=document.createElement('div');modes.className='modes';
   for(const [label,state] of [['静音','等待人声'],['轻声','音量低'],['跑调','旋律失配'],['跟唱','有效跟唱']]){
     const button=command(label,()=>{tick();mode=state;for(const b of modes.children)b.setAttribute('aria-pressed',b===button);tick();});
     button.setAttribute('aria-pressed',state===mode);modes.append(button);
   }
   controls.prepend(modes);tick();
 }
 slider.onpointerup=()=>{if(dragging){dragging=false;activate();}};
 slider.onpointercancel=()=>{dragging=false;slider.value=0;};
 slider.onkeydown=e=>{if(e.key==='End'||(e.key==='ArrowRight'&&+slider.value>=90)){e.preventDefault();slider.value=100;activate();}};
 if(singing)controls.append(command('强制关闭',()=>{
   const factor=()=>Math.floor(Math.random()*9+1)*10+Math.floor(Math.random()*9+1);
   const a=factor(),b=factor();const d=openRuleDialog('强制关闭');challenge=d;
   const form=document.createElement('form'),label=document.createElement('label'),answer=document.createElement('input'),error=document.createElement('p');
   label.textContent=a+' × '+b+' = ';answer.inputMode='numeric';answer.autocomplete='off';label.append(answer);error.setAttribute('role','status');
   const submit=document.createElement('button');submit.textContent='确认';form.append(label,error,submit,command('取消',()=>d.close()));d.append(form);answer.focus();
   form.onsubmit=e=>{e.preventDefault();if(!correctProduct(answer.value,a,b)){error.textContent='答案有误，闹钟仍在响铃';answer.select();return;}finish('闹钟已关闭');};
 }));
 function tick(){
   if(finished)return;
   const now=performance.now(),t=now/1000,dt=(now-last)/1000;last=now;
   const index=Math.floor(audio.currentTime/.68)%notes.length;
   if(index!==noteIndex){noteIndex=index;frequency=440*2**((notes[index]-69)/12);tone.frequency.setValueAtTime(frequency,audio.currentTime);}
   reference.getFloatTimeDomainData(musicSamples);
   const amplitude=started?({'等待人声':0,'音量低':.012,'旋律失配':.12,'有效跟唱':.14}[mode]):0;
   for(let j=0;j<samples.length;j++)samples[j]=amplitude*Math.sin(t*9+j*frequency*(mode==='旋律失配'?1.35:1)*2*Math.PI/audio.sampleRate)*(.8+.2*Math.cos(t*3));
   const rms=Math.sqrt(samples.reduce((v,x)=>v+x*x,0)/samples.length);
   const voice=Math.min(100,Math.round(rms*600)),ref=Math.round(Math.max(...musicSamples)*1000);
   if(started&&mode==='有效跟唱'&&!challenge?.open)valid=Math.min(target,valid+Math.min(dt,.15));
   const message=!singing?'正在响铃':pending?'正在开启麦克风':!started?micError||'请跟随音乐一起唱':({等待人声:valid?'跟唱中断，请继续跟唱':'未检测到声音，请开始跟唱',音量低:'声音较轻，请提高音量',旋律失配:'旋律未匹配，请跟随原曲旋律',有效跟唱:'旋律匹配 · 有效跟唱'})[mode];
   if(phase.textContent!==message)phase.textContent=message;
   body.querySelector('.bigClock').textContent=new Date().toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit'});
   body.querySelectorAll('output').forEach((o,i)=>o.textContent=(i?voice:ref)+'%');
   body.querySelectorAll('.signal').forEach((s,i)=>{
     const data=i?samples:musicSamples,points=[];
     for(let x=0;x<=360;x+=3){points.push((x?'L':'M')+x+' '+(53-Math.tanh(data[x*3]*(i?8:12))*40).toFixed(1));}
     if(!s.dataset.live){s.innerHTML='<path fill="none" stroke="'+(i?'#bda9ff':'#90eed8')+'" stroke-width="2"/>';s.dataset.live='1';}
     s.firstChild.setAttribute('d',points.join(' '));
     const bars=s.nextElementSibling?.classList.contains('liveBars')?s.nextElementSibling:null;
     if(bars)Array.from(bars.children).forEach((bar,j)=>{bar.style.transform='scaleY('+Math.max(.04,(i?voice:ref)/100*(.28+.72*Math.abs(Math.sin(j*.57+t*2))))+')';});
   });
   if(meter){meter.value=valid;body.querySelector('.total').textContent='有效跟唱 '+valid.toFixed(1)+' / '+target+' 秒';if(valid>=target)finish('跟唱完成 · 闹钟已关闭');}
 }
 tick();sessionTimer=setInterval(tick,100);
}
function correctProduct(input,a,b){return /^\d+$/.test(input.trim())&&Number(input)===a*b;}
