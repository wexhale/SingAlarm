const library = [['千灯愿','示例音轨','03:42'],['月光奏鸣曲','贝多芬','05:28'],['梦幻曲','舒曼','02:54']];
function useTrack(name,origin){
 if(origin==='edit'){draft.ring=name;paintProperties();}
 if(origin==='default'){settings.defaultRing=name;byId('default-file-name').textContent=name;persist();}

}
function music(origin) {
  if(origin!=='library'){
    const body=screenView(origin==='edit'?'闹钟铃声':'默认铃声');
    const current=origin==='edit'?draft.ring:settings.defaultRing;
    const names=new Set([...library.map(t=>t[0]),...(settings.tracks||[]).filter(t=>t.ready).map(t=>t.name),current].filter(Boolean));
    for(const name of names){
      const row=command(name,()=>{
        useTrack(name,origin);
        for(const item of body.querySelectorAll('.trackChoice'))item.setAttribute('aria-pressed',item===row);
      });row.className='trackChoice';
      const length=document.createElement('small');
      length.textContent=library.find(t=>t[0]===name)?.[2] || settings.tracks?.find(t=>t.name===name)?.duration || '—:—';
      const spectrum=document.createElement('span');spectrum.className='miniSpectrum';spectrum.setAttribute('aria-hidden','true');row.prepend(spectrum);row.append(length);
      row.setAttribute('aria-pressed',name===current);body.append(row);
    }
    if(origin==='edit'){
      body.prepend(binaryRow('此闹钟震动',(draft.vibration??settings.vibration)!==false,value=>{
        draft.vibration=value;
        editorExtras();
      }));
    }
    return;
  }
  const body = screenView('铃声库');
  body.classList.add('soundLibrary');
  body.innerHTML = '<label class="librarySearch"><input type="search" aria-label="搜索歌曲或歌手" placeholder="输入关键词"><i aria-hidden="true"></i></label><input type="file" accept="audio/*" hidden><div class="songs"></div>';
  const [search,file] = body.querySelectorAll('input');
  const choose=iconAction('导入音频','upload',()=>file.click());body.previousElementSibling.append(choose);
  let playing = '', elapsed = 0;
  choose.onclick = () => file.click();
  file.onchange = () => {
    const track=file.files[0];if(!track)return;
    settings.tracks??=[];
    let item=settings.tracks.find(t=>t.name===track.name);
    if(!item){item={name:track.name,ready:false};settings.tracks.push(item);}
    const url=URL.createObjectURL(track),audio=new Audio();
    audio.onloadedmetadata=()=>{
      if(Number.isFinite(audio.duration)){
        const seconds=Math.floor(audio.duration);
        item.duration=[Math.floor(seconds/60),seconds%60].map(n=>String(n).padStart(2,'0')).join(':');
        persist();paint();
      }
      URL.revokeObjectURL(url);
    };
    audio.onerror=()=>URL.revokeObjectURL(url);
    audio.preload='metadata';audio.src=url;
    search.value='';file.value='';persist();paint();
  };
  function paint(){
    const rows = body.querySelector('.songs'); rows.replaceChildren();
    const local=settings.tracks||[];const available=local.filter(t=>t.ready).map(t=>[t.name,'本地音频',t.duration||'—:—']);
    const tracks = [...library,...available].filter(t=>t.join(' ').includes(search.value.trim()));
    const heading=document.createElement('h3');heading.textContent='已分析';rows.append(heading);
    if(!tracks.length) rows.append(document.createTextNode('没有匹配的歌曲'));
    tracks.forEach(([name,artist,length])=>{
      const row = document.createElement('div'); row.className='songRow';
      row.classList.toggle('playing',playing===name);
      const bars=document.createElement('span');bars.className='trackSpectrum';bars.setAttribute('aria-hidden','true');
      for(let i=0;i<9;i++){const bar=document.createElement('i');bar.style.height=(20+70*Math.abs(Math.sin((i+1)*(name.length+.8))))+'%';bar.style.animationDelay=(-i*.17)+'s';bars.append(bar);}
      row.append(bars);
      const pick = command(name,()=>origin==='library'?(playing=playing===name?'':name,elapsed=0,paint()):useTrack(name,origin)); const meta=document.createElement('small'); meta.textContent=artist+' · '+length; pick.append(meta);
      const play=iconAction((playing===name?'暂停':'试听')+name,playing===name?'pause':'play',()=>{playing=playing===name?'':name;elapsed=0;paint();}); row.append(pick,play);rows.append(row);
    });
    const pending=document.createElement('h3');pending.textContent='未分析';rows.append(pending);
    const matches=local.filter(t=>!t.ready&&t.name.includes(search.value.trim()));
    if(!matches.length)rows.append(document.createTextNode('暂无匹配的待分析音频'));
    for(const t of matches){const row=document.createElement('div');row.className='songRow';row.append(command(t.name+' · 分析',()=>analyze(t.name,origin,true)),iconAction('试听或暂停 '+t.name,playing===t.name?'pause':'play',()=>{playing=playing===t.name?'':t.name;elapsed=0;paint();}));rows.append(row);}
  }
  const progress=document.createElement('small');body.append(progress);
  sessionTimer=setInterval(()=>{progress.textContent=playing?'模拟试听 · '+playing+'　'+Math.floor(++elapsed/60)+':'+String(elapsed%60).padStart(2,'0'):'';},1000);
  search.oninput=paint;paint();
}
