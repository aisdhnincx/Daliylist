'use strict';
const $=id=>document.getElementById(id);
const names={daily:'每日任务',habit:'21 天习惯',wish:'愿望清单',life:'生活习惯',big:'大清单',wishParts:'分段愿望'};
let tab='today', data, editing=0, planMode=null, editingPlan=null;
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const utc=s=>new Date(s+'T00:00:00Z');
const offset=(s,n)=>new Date(utc(s).getTime()+n*86400000).toISOString().slice(0,10);
const middle=(s,e)=>offset(s,Math.floor((utc(e)-utc(s))/172800000));
const pretty=s=>s.replace(/-/g,'.');
function navigate(t){tab=t;window.scrollTo(0,0);render();if(t==='couple'||t==='today')scheduleCoupleSync();}
function row(t){
 if(t.joint!==undefined)return planCard(t);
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
function alarmPanel(){
 const s=JSON.parse(App.alarmState());
 const format=n=>n?new Date(n).toLocaleString('zh-CN'):'暂无';
 const panel=$('alarmInfo');
 panel.innerHTML='<h2>提醒检查</h2><p>通知：'+(s.enabled?'已开启':'已关闭')+' · '+(s.exact?'精确闹钟':'普通调度，可能延迟')+'</p><p>下次已登记：'+format(s.next)+'<br>上次闹钟触发：'+format(s.last)+'<br>后台测试：'+esc(s.probe)+'</p>'+
 '<p>开启「闹钟和提醒」后，清单会作为系统闹钟登记，可在系统中显示。若设备限制后台运行，请在应用信息中检查电池和自启动设置。</p>'+
 (!s.enabled?'<button data-permission>允许通知</button>':'')+(!s.exact?'<button data-precise>允许精确闹钟</button>':'')+
 '<button data-channel>通知声音和横幅</button><button data-settings>应用信息</button><button data-test>1 分钟后台测试</button><button data-closealarm>关闭</button>';
 if(!panel.open)panel.showModal();
}
function ended(task){
 return !!task.end && task.end<data.day;
}
function historyRow(t){
 const shared=t.joint!==undefined||t.target>0;
 const label=t.target?'共同存钱':names[t.kind];
 const owner=shared?(t.joint||t.target?'共同清单':t.mine?'对方交给我':'我交给对方'):'个人清单';
 let progress;
 if(t.target)progress='已存 ¥'+money(t.saved)+' / ¥'+money(t.target);
 else if(t.parts.length)progress=(t.kind==='life'?'最后一天完成 ':'已完成 ')+esc(t.finished)+' / '+esc(t.total)+' '+esc(t.unit);
 else if(t.kind==='wish')progress=t.achieved?'已实现':'未实现';
 else progress='已打卡 '+t.count+' 天';
 const range=(t.start?pretty(t.start)+' — ':'截至 ')+pretty(t.end);
 return '<article class="historyRow"><small>'+owner+' · '+label+'</small><h2>'+esc(t.title)+'</h2><p>'+progress+'</p>'+
   '<div class="meta">'+esc(range)+'<br>'+pretty(offset(t.end,8))+' 自动删除</div></article>';
}
function renderHistory(){
 const goals=pairState?.paired?pairState.items.filter(t=>t.target>0):[];
 const history=[...data.tasks,...data.plans,...goals].filter(t=>ended(t)&&t.end>=offset(data.day,-7));
 history.sort((a,b)=>b.end.localeCompare(a.end));
 $('content').innerHTML='<h1>历史记录</h1><p class="meta">清单结束后保留 7 天，随后自动删除。</p>'+
   (history.length?history.map(historyRow).join(''):'<p class="empty">最近 7 天没有结束的清单。</p>');
 document.querySelectorAll('nav button').forEach(b=>b.classList.remove('active'));
}
function render(){
 data=JSON.parse(App.snapshot());if($('alarmInfo').open)alarmPanel();
 if(tab==='history')return renderHistory();
 if(tab==='couple'||tab==='coupleSettings'){
   renderCouple();
   document.querySelectorAll('nav button').forEach(b=>b.classList.toggle('active',b.dataset.tab==='couple'));
   return;
 }
 const today=tab==='today', manage=tab==='manage';
 const plans=data.plans.filter(t=>(t.joint||t.mine)&&!manage);
 const items=data.tasks.concat(plans).filter(t=>!ended(t)).filter(t=>manage||(today?(t.active&&(['daily','habit','life'].includes(t.kind)||t.joint!==undefined)):t.kind===tab||(tab==='habit'&&t.kind==='life')||(tab==='wish'&&t.kind==='wishParts')));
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
 if(today)html+='<button class="plain" data-alarm>提醒检查与后台测试</button>';
 if(today&&pairState&&pairState.paired)html+=loveItems(pairState.items.filter(i=>!ended(i)&&(i.target>0?i.saved<i.target:i.mine&&!i.done)));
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
 const saving=k==='goal';
 $('savingsFields').hidden=$('savingsFields').disabled=!saving;
 $('planSchedule').hidden=$('planSchedule').disabled=saving;
 $('name').placeholder=saving?'例如：一起攒旅行基金':'例如：背 20 个单词';
 if(saving)return;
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
function edit(t,mode=null){
 planMode=mode;
 planOwner=mode?Lovers.account():'';
 editorMessage('');
 editingPlan=mode?t:null;
 editing=t?t.id:0;
 const options=mode?Object.keys(names):['daily','habit','wish'];
 if(!mode&&tab==='big')options.push('big');
 if(!mode&&tab==='habit')options.push('life');
 if(!mode&&tab==='wish')options.push('wishParts');
 if(t&&!mode&&!options.includes(t.kind))options.push(t.kind);
 $('kind').innerHTML=options.map(k=>'<option value="'+k+'">'+names[k]+'</option>').join('');
 if(mode==='joint'){
   $('kind').add(new Option('共同存钱','goal'));
   $('savingsTarget').value=t?.target?money(t.target):'100';
   $('savingsMonthly').value=t?.target?money(t.monthly):'10';
   $('savingsEnd').min=data.day;
   $('savingsEnd').value=t?.target?t.end||'':'';
 }
 $('kind').value=t?t.kind:['big','habit','wish'].includes(tab)?tab:'daily';$('kind').disabled=!!t;
 $('formTitle').textContent=t?'编辑清单':mode==='joint'?'创建共同清单':mode==='assign'?'给对方下达任务':'添加清单';
 $('name').value=t?t.title:'';
 $('start').value=t?t.start:data.day;$('end').value=t?t.end:data.day;$('remove').hidden=!t;
 $('repeat').value=t&&t.period?'interval':'daily';$('period').value=t&&t.period?t.period:3;
 $('taskVisibility').hidden=!!mode||!Lovers.account();$('privateTask').checked=!!t&&Lovers.hidden(String(t.id));
 $('unit').value=t?t.unit:'';
 $('partsEditor').innerHTML='';
 if(t)t.parts.forEach(part=>addPartEditor(part));
 dates(false);showSlots(t?.times?t.times.split(','):['22:00']);$('editor').showModal();
 $('editor').scrollTop=0;
}
function closeEditor(){$('editor').close();}
$('editor').addEventListener('cancel',event=>{if(savingPlan)event.preventDefault();});
$('form').addEventListener('invalid',event=>{
 const field=event.target;
 if(field!==$('form').querySelector('input:invalid, select:invalid'))return;
 const part=field.closest('.pointEditor')?.querySelector('.pointNumber')?.textContent||'';
 const label=field.closest('label')?.firstChild?.textContent||'输入内容';
 editorMessage(part+' '+label+'：'+field.validationMessage);
 field.scrollIntoView({block:'center'});
},true);
$('form').addEventListener('input',()=>{if(!savingPlan)editorMessage('');});
function back(){if($('alarmInfo').open){$('alarmInfo').close();return true;}if($('editor').open){if(!savingPlan)closeEditor();return true;}if(tab==='coupleSettings'){navigate('couple');return true;}if(tab!=='today'){navigate('today');return true;}return false;}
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
 if('alarm' in b.dataset)alarmPanel();
 if('channel' in b.dataset)App.channelSettings();
 if('settings' in b.dataset)App.appSettings();
 if('test' in b.dataset)App.alarmTest();
 if('closealarm' in b.dataset)$('alarmInfo').close();
 if('precise' in b.dataset)App.precise();
 if('permission' in b.dataset)App.permissions();
});
bindPartEditor();
$('manage').onclick=()=>navigate('manage');$('dismiss').onclick=closeEditor;
$('remove').onclick=()=>editingPlan?deleteCoupleTask(editingPlan):App.remove(editing);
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
 if(planMode==='joint' && $('kind').value==='goal')return saveSavingsGoal();
 if(!segmented($('kind').value)&&new Set(times).size!==times.length){$('latest').textContent='请为每次提醒选择不同的时间。';return;}
 if(planMode)return savePlan(planMode==='joint',times);
 App.save(editing,$('name').value,$('kind').value,$('start').value,$('end').value,intervalMode()?Number($('period').value):0,times.join(','),$('unit').value,JSON.stringify(segmented($('kind').value)?readParts():[]),$('privateTask').checked);
};
render();
scheduleCoupleSync();
