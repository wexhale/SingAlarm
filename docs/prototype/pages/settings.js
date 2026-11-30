function extendedSettings(){
 const page=byId('settings-page');
 function group(title){const h=document.createElement('h3');h.textContent=title;page.append(h);const g=document.createElement('div');g.className='editor-group';page.append(g);return g;}
 const sound=group('声音与反馈'), tools=group('体验与系统');
 function row(g,label,value,fn){const b=command('',fn);b.className='property-row setting-row';b.append(document.createTextNode(label));const out=document.createElement('span');out.className='property-value';out.textContent=value;b.append(out);g.append(b);return out;}
 function level(name,key,initial){
 const panel=document.createElement('div');panel.className='setting';panel.hidden=true;
 const out=row(sound,name,(settings[key]??initial)+'%',()=>{panel.hidden=!panel.hidden;out.parentElement.setAttribute('aria-expanded',!panel.hidden);});
 const range=document.createElement('input');range.type='range';range.min=0;range.max=100;range.value=settings[key]??initial;range.setAttribute('aria-label',name);
 range.oninput=()=>{settings[key]=+range.value;out.textContent=range.value+'%';persist();};panel.append(range);sound.append(panel);}
 level('人声灵敏度','sensitivity',60);level('旋律匹配','match',75);level('闹钟音量','loudness',80);
 const vibration=row(sound,'所有闹钟震动','',()=>{const enable=!allVibrate();
 const apply=()=>{alarms.forEach(a=>a.vibration=enable);settings.vibration=enable;persist();};
 if(enable)choiceDialog('开启所有闹钟铃声震动？',[['确认开启',apply],['取消',()=>{}]]);else apply();});
 vibration.id='vibration-state';refreshVibration();
 const lib=command('铃声库',()=>music('library'));lib.className='property-row setting-row';lib.insertAdjacentHTML('beforeend','<span class="endArrow">›</span>');byId('default-choose').after(lib);
 row(tools,'预览','进入 ›',preview);tools.append(byId('check-update'),byId('update-result'));
 row(tools,'权限管理','模拟 ›',()=>{const b=screenView('模拟权限');for(const name of ['麦克风','通知','闹钟调度']){b.append(binaryRow(name,!!settings[name],value=>{settings[name]=value;persist();}, {'麦克风':'mic','通知':'bell','闹钟调度':'clock'}[name]));}});
 row(tools,'关于','SingAlarm ›',()=>{const b=screenView('关于');b.innerHTML='<h2>SingAlarm</h2><p>跟唱闹钟 · 版本 1.1.0</p><p>离线交互原型。音频、权限与响铃调度均为模拟。</p>';});
}
function allVibrate(){return alarms.length>0&&alarms.every(a=>(a.vibration??settings.vibration)!==false);}
function refreshVibration(){const state=byId('vibration-state');if(state){state.textContent=allVibrate()?'开启':'关闭';state.parentElement.disabled=!alarms.length;}}

