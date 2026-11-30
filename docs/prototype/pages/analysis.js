function analyze(song, origin, fromMusic=false){
 const body=screenView('音频分析',fromMusic?()=>music(origin):closeScreen);
 body.innerHTML='<small>模拟分析</small><h2></h2>'+signalArt()+'<h3 role="status"></h3><progress max="100"></progress><p></p><div class="commands"></div>';
 body.querySelector('h2').textContent=song;
 const spectrum=document.createElement('div');spectrum.className='spectrum';spectrum.setAttribute('aria-label','模拟频谱');
 for(let i=0;i<32;i++){const bar=document.createElement('i');bar.style.height=(15+Math.abs(Math.sin(i*.49)*Math.cos(i*.14))*85)+'%';bar.style.animationDelay=(-i*.13)+'s';spectrum.append(bar);}
 body.querySelector('.signal').after(spectrum);
 let percent=0, state='等待分析';
 const actions=body.querySelector('.commands');
 function paint(){
 body.querySelector('h3').textContent=state;body.querySelector('progress').value=percent;
 body.querySelector('p').textContent='播放进度 '+percent+'% · '+(percent>50?'旋律稳定 · 音高 A4':'提取旋律与音高');
 actions.replaceChildren();actions.style.justifyContent='center';
 if(state==='分析完成') actions.append(command(origin==='edit'?'使用此铃声':origin==='default'?'设为默认铃声':'完成',()=>{
 if(origin==='edit'){draft.ring=song;paintProperties();} if(origin==='default'){settings.defaultRing=song;byId('default-file-name').textContent=song;persist();}if(origin==='library')music(origin);else closeScreen();
 }));
 else if(state==='分析中')actions.append(command('模拟失败',()=>{clearInterval(sessionTimer);state='分析失败';paint();}));
 else actions.append(command(state==='分析失败'?'重试':'开始分析',start));
 }
 function start(){clearInterval(sessionTimer);percent=0;state='分析中';paint();sessionTimer=setInterval(()=>{percent=Math.min(100,percent+4);if(percent===100){clearInterval(sessionTimer);state='分析完成';const item=settings.tracks?.find(t=>t.name===song);if(item)item.ready=true;persist();}paint();},160);}
 paint();
}
