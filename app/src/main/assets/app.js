'use strict';
const $=id=>document.getElementById(id);
const names={daily:'每日任务',habit:'21 天习惯',wish:'愿望清单',life:'生活习惯',big:'大清单',wishParts:'分段愿望'};
let tab='today', data, editing=0;
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const utc=s=>new Date(s+'T00:00:00Z');
const offset=(s,n)=>new Date(utc(s).getTime()+n*86400000).toISOString().slice(0,10);
const middle=(s,e)=>offset(s,Math.floor((utc(e)-utc(s))/172800000));
const pretty=s=>s.replace(/-/g,'.');
function navigate(t){tab=t;window.scrollTo(0,0);render();}
function row(t){
 if(segmented(t.kind))return partCard(t);
 const active=t.active;
 const can=tab!=='manage'&&(active||t.kind==='wish');
 const checked=t.kind==='wish'?t.achieved:t.done;
 let info=names[t.kind]+' · '+pretty(t.start)+' — '+pretty(t.end);
 if(t.kind==='wish') info=(t.achieved?'已实现':data.day<t.start?'未开始':data.day>t.end?'已到期':'进行中')+' · '+pretty(t.start)+' — '+pretty(t.end);
 if(t.kind==='habit') info='已打卡 '+t.count+' / 21 天 · 至 '+pretty(t.end);
 if(t.period) info='每 '+t.period+' 天 · 至 '+pretty(t.end);
 info+=' · '+t.times.split(',').join(' / ');
 const progress=t.kind==='habit'?'<div class="dots">'+Array.from({length:21},(_,i)=>'<i class="'+(i<t.count?'filled':'')+'"></i>').join('')+'</div>':'';
 return '<article class="row">'+(can?'<button class="tick" aria-label="'+(checked?'撤销完成':'标记完成')+' '+esc(t.title)+'" data-toggle="'+t.id+'">'+(checked?'✓':'○')+'</button>':'')+'<div class="body"><button class="title" data-edit="'+t.id+'">'+esc(t.title)+'</button><div class="meta">'+info+'</div>'+progress+'</div><button aria-label="编辑 '+esc(t.title)+'" class="plain" data-edit="'+t.id+'">⋯</button></article>';
}
function render(){
 data=JSON.parse(App.snapshot());
 const today=tab==='today', manage=tab==='manage';
 const items=data.tasks.filter(t=>manage||(today?['daily','habit','life'].includes(t.kind)&&t.active:t.kind===tab||(tab==='habit'&&t.kind==='life')||(tab==='wish'&&t.kind==='wishParts')));
 const completed=t=>today?t.done:(tab==='wish'||tab==='big')?t.achieved:false;
 const pending=items.filter(t=>!completed(t)),done=items.filter(completed);
 const weekday='日一二三四五六'[utc(data.day).getUTCDay()];
 let html='<div class="eyebrow">'+pretty(data.day)+'　星期'+weekday+'</div><h1>'+({today:'今日清单',habit:'我的习惯',big:'大清单',wish:'愿望清单',manage:'管理清单'}[tab])+'</h1>';
 if(!manage)html+='<section class="hero"><div><small>'+({today:'今日已完成',habit:'习惯计划',big:'已完成',wish:'已经实现'}[tab])+'</small><b>'+(tab==='habit'?items.length+' <span>项</span>':done.length+' <span>/ '+items.length+' 项</span>')+'</b></div><div class="orb" aria-hidden="true">'+({today:'☀',habit:'↻',big:'▤',wish:'✧'}[tab])+'</div></section>';
 html+='<div class="section"><h2>'+({today:'待完成',habit:'习惯计划',big:'进行中的清单',wish:'我的愿望',manage:'全部清单'}[tab])+' · '+pending.length+'</h2><button class="add" data-add>＋ 添加</button></div>';
 html+=pending.length?pending.map(row).join(''):'<p class="empty">'+(today&&done.length?'今天的清单已全部完成。':({today:'今天还没有待办，添加一项每日任务吧。',habit:'添加 21 天习惯，或把生活习惯拆成每天的分段点。',big:'添加一份大清单，为每个分段设置完成量。',wish:'添加愿望，选择阶段提醒或按分段记录进度。',manage:'你添加的所有清单都会出现在这里。'}[tab]))+'</p>';
 if(done.length)html+='<details><summary>'+(today?'今日已完成':tab==='big'?'已完成':'已实现')+' · '+done.length+'</summary>'+done.map(row).join('')+'</details>';
 if(!data.enabled)html+='<button class="notice" data-permission>通知尚未开启 · 设置提醒权限 ›</button>';
 if(data.enabled&&!data.exact)html+='<button class="notice" data-precise>按设定时间提醒 · 允许精确闹钟 ›</button>';
 $('content').innerHTML=html;
 document.querySelectorAll('nav button').forEach(b=>b.classList.toggle('active',b.dataset.tab===tab));
}
function intervalMode(){return $('kind').value==='daily'&&$('repeat').value==='interval';}
function slotValues(){return Array.from($('slots').querySelectorAll('input'),el=>el.value);}
function showSlots(times){
 const fixed=intervalMode();
 if(fixed)times=['09:00',...times.filter(t=>t!=='09:00')];
 if(!times.length)times=['22:00'];
 $('slots').innerHTML=times.map((time,i)=>{
   const arrival=fixed&&i===0;
   return '<div class="slot"><label>'+(arrival?'加入今日清单':'待办提醒')+'<input required type="time" value="'+esc(time)+'" '+(arrival?'readonly':'')+'></label>'+
     (!arrival&&times.length>1?'<button type="button" class="plain" aria-label="移除提醒时间" data-index="'+i+'">移除</button>':'')+'</div>';
 }).join('');
 $('addSlot').disabled=times.length>=3;
 summarize();
}
function summarize(){
 const times=slotValues().filter(Boolean).sort();
 $('latest').textContent=times.length?'最晚提醒 '+times[times.length-1]+' · 最多 3 个时间':'请选择提醒时间';
}
function dates(changed){
 const k=$('kind').value,s=$('start').value,interval=intervalMode();
 $('repeatOptions').hidden=k!=='daily';$('periodLabel').hidden=!interval;
 $('period').disabled=!interval;$('period').required=interval;
 if(!s)return;
 const n=Number($('period').value);
 const maxDays=(utc('9999-12-31')-utc(s))/86400000;
 $('period').max=Math.max(1,maxDays);
 const valid=Number.isInteger(n)&&n>0&&n<=maxDays;
 const first=interval&&valid?offset(s,n):s;
 $('end').min=first;
 if(k==='habit')$('end').value=offset(s,20);
 else if(changed&&$('end').value<first)$('end').value=interval?offset(s,Math.min(maxDays,Math.max(30,n*3))):first;
 $('end').disabled=k==='habit';
 const e=$('end').value;
 updatePartFields(k);
 $('hint').textContent=segmented(k)?(k==='life'?'每天重新累计，各分段在设定的时间提醒。':'进度跨日保留。默认每天按时提醒，到期或该段完成后停止。'):interval?(valid?'首次 '+first+' 加入今日，此后每 '+n+' 天一次。到期日 09:00 提醒。':'请输入有效的间隔天数。'):
   k==='wish'&&e>=s?'阶段日期：'+s+'、'+middle(s,e)+'、'+e+'，同日合并。':k==='habit'?'从开始日起连续安排 21 天。':'起止日期均计入，每天安排一次。';
}
function edit(t){
 editing=t?t.id:0;
 const options=['daily','habit','wish'];
 if(tab==='big')options.push('big');
 if(tab==='habit')options.push('life');
 if(tab==='wish')options.push('wishParts');
 if(t&&!options.includes(t.kind))options.push(t.kind);
 $('kind').innerHTML=options.map(k=>'<option value="'+k+'">'+names[k]+'</option>').join('');
 $('kind').value=t?t.kind:['big','habit','wish'].includes(tab)?tab:'daily';$('kind').disabled=!!t;
 $('formTitle').textContent=t?'编辑清单':'添加清单';$('name').value=t?t.title:'';
 $('start').value=t?t.start:data.day;$('end').value=t?t.end:data.day;$('remove').hidden=!t;
 $('repeat').value=t&&t.period?'interval':'daily';$('period').value=t&&t.period?t.period:3;
 $('unit').value=t?t.unit:'';
 $('partsEditor').innerHTML='';
 if(t)t.parts.forEach(part=>addPartEditor(part));
 dates(false);showSlots(t?t.times.split(','):['22:00']);$('editor').showModal();
}
function closeEditor(){$('editor').close();}
function back(){if($('editor').open){closeEditor();return true;}if(tab!=='today'){navigate('today');return true;}return false;}
document.addEventListener('click',e=>{
 const b=e.target.closest('button');if(!b)return;
 if(b.dataset.expand){
   const id=Number(b.dataset.expand);
   if(expandedParts.has(id))expandedParts.delete(id);else expandedParts.add(id);
   const card=b.closest('.partCard');
   card.querySelector('.partList').hidden=!expandedParts.has(id);
   b.setAttribute('aria-expanded',String(expandedParts.has(id)));return;
 }
 if(b.dataset.part){App.setPart(Number(b.dataset.task),Number(b.dataset.part),data.day,b.getAttribute('aria-pressed')!=='true');return;}
 if(b.dataset.tab)navigate(b.dataset.tab);
 if('add' in b.dataset)edit(null);
 if(b.dataset.edit)edit(data.tasks.find(t=>t.id===Number(b.dataset.edit)));
 if(b.dataset.toggle)App.toggle(Number(b.dataset.toggle),data.day);
 if('precise' in b.dataset)App.precise();
 if('permission' in b.dataset)App.permissions();
});
bindPartEditor();
$('manage').onclick=()=>navigate('manage');$('dismiss').onclick=closeEditor;
$('remove').onclick=()=>App.remove(editing);
for(const id of ['start','end','period'])$(id).onchange=()=>dates(true);
for(const id of ['kind','repeat'])$(id).onchange=()=>{
 let times=slotValues();
 if(intervalMode()&&!times.includes('09:00')&&times.length===3){
   // Let the user decide which custom reminder to replace.
   $(id).value=id==='repeat'?'daily':$('kind').dataset.previous||'habit';
   $('latest').textContent='请先移除一个提醒时间，为 09:00 加入提醒留出位置。';
   return;
 }
 dates(true);showSlots(times);
};
$('kind').onfocus=()=>{$('kind').dataset.previous=$('kind').value;};
$('slots').oninput=summarize;
$('slots').onclick=e=>{
 const b=e.target.closest('button');if(!b)return;
 const times=slotValues();times.splice(Number(b.dataset.index),1);showSlots(times);
};
$('addSlot').onclick=()=>{const times=slotValues();if(times.length<3)showSlots([...times,['12:00','18:00','22:00','08:00'].find(t=>!times.includes(t))]);};
$('form').onsubmit=e=>{
 e.preventDefault();const times=slotValues();
 if(!segmented($('kind').value)&&new Set(times).size!==times.length){$('latest').textContent='请为每次提醒选择不同的时间。';return;}
 App.save(editing,$('name').value,$('kind').value,$('start').value,$('end').value,intervalMode()?Number($('period').value):0,times.join(','),$('unit').value,JSON.stringify(segmented($('kind').value)?readParts():[]));
};
render();
