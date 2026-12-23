'use strict';
let pairState=Lovers.account()?JSON.parse(Lovers.cached()):null, inviteCode='', coupleNotice='', coupleBusy=false, seq=0, coupleTimer, authDraft={}, retryId=null;
if(pairState && !('paired' in pairState))pairState=null;
const pendingCloud=new Map();
let syncBusy=false;
function rpc(action,data={}){
 return new Promise((resolve,reject)=>{
   const id=++seq;
   const timer=setTimeout(()=>{
     pendingCloud.delete(id);
     reject(new Error('服务器响应超时，请刷新查看或重新提交。'));
   },60000);
   pendingCloud.set(id,{resolve,reject,timer});
   try{Lovers.run(id,action,JSON.stringify(data));}
   catch(error){
     clearTimeout(timer);
     pendingCloud.delete(id);
     reject(error);
   }
 });
}
function coupleResult(id,json){
 const p=pendingCloud.get(id);
 if(!p)return;
 pendingCloud.delete(id);
 clearTimeout(p.timer);
 try{
   const value=JSON.parse(json);
   if(value.error)p.reject(new Error(value.error));
   else p.resolve(value);
 }catch(error){p.reject(new Error('无法读取服务器回复，请刷新后重试。'));}
}
async function cloudAction(op,payload={}){
 const syncing=op==='sync';
 if(coupleBusy || (syncing&&syncBusy))return;
 if(syncing)syncBusy=true;
 else {
   clearTimeout(coupleTimer);
   coupleBusy=true;
 }
 try{
   const before=JSON.stringify(pairState);
   const previousNotice=coupleNotice;
   const result=await rpc(op,payload);
   if(syncing && coupleBusy)return;
   if(op==='logout'){pausedPlan=null;pairState=null;inviteCode='';authDraft={};retryId=null;}
   if('paired' in result){pairState=result;if(result.paired)inviteCode='';}
   if(result.code)inviteCode=result.code;
   if(op==='unlink'){inviteCode='';if(tab==='coupleSettings')tab='couple';}
   if(op==='send'||op==='password')authDraft.image=result.image||'';
   if(op==='verify'||(op==='password'&&!result.image))authDraft={};
   coupleNotice=result.message||'';
   if(op==='create')coupleNotice=payload.joint?'共同清单已创建。':'任务已发送，可在「设置 → 对方的清单」查看进度。';
   if(op==='goal')coupleNotice='共同存钱目标已创建。';
   if(op!=='sync')retryId=null;
   if(op==='reauth'&&$('coupleStatus')){
     $('coupleStatus').textContent=coupleNotice;
   }else if(op!=='sync'||before!==JSON.stringify(pairState)||previousNotice!==coupleNotice)render();
   if((op==='verify'||op==='password')&&result.paired!==undefined)resumeAfterLogin();
   return true;
 }catch(e){
   if(syncing && coupleBusy)return;
   coupleNotice=e.message;
   if(!Lovers.account()){
     pairState=null;
     inviteCode='';
     render();
   }else if($('coupleStatus') && (tab==='coupleSettings'||pairState)){
     $('coupleStatus').textContent=coupleNotice;
   }else render();
   return false;
 }finally{
   if(syncing)syncBusy=false;
   else coupleBusy=false;
 }
}
function scheduleCoupleSync(){
 clearTimeout(coupleTimer);
 if(Lovers.account())coupleTimer=setTimeout(()=>{if(Lovers.account())cloudAction('sync');},350);
}
setInterval(()=>{if(!document.hidden&&Lovers.account()&&!$('editor').open&&!document.querySelector('.cloudForm :focus, #passwordSettings[open]'))cloudAction('sync');},45000);
function money(c){return (Number(c)/100).toFixed(2);}
function planButtons(t){
 if(!t.joint && !t.target && t.mine)return '';
 const attrs=' data-id="'+esc(t.id)+'" data-source="'+(t.joint===undefined?'item':'plan')+'"';
 return '<div class="planTools"><button class="plain" data-love="edit"'+attrs+'>编辑</button>'+
   '<button class="plain" data-love="delete"'+attrs+'>删除</button></div>';
}
function changePayload(task){
 if(task.revision!==undefined)return {id:task.id,source:'plan',revision:task.revision};
 const {title,target,monthly,saved,done,end}=task;
 return {id:task.id,source:'item',previous:{title,target,monthly,saved,done,end:end||''}};
}
async function deleteCoupleTask(task){
 const detail=task.target?'双方的存款记录也会删除。':'双方的打卡记录也会删除。';
 if(!confirm('删除「'+task.title+'」？'+detail))return;
 if(await cloudAction('delete',changePayload(task))){
   if($('editor').open && editingPlan===task)closeEditor();
 }else alert(coupleNotice||'正在同步，请稍后重试');
}
function openCoupleEditor(task){
 if(task.revision!==undefined)return edit(task,task.joint?'joint':'assign');
 const legacy={...task,kind:task.target?'goal':'daily',parts:[],unit:'',times:'22:00',
   start:data.day,end:task.end||data.day};
 edit(legacy,task.target?'joint':'assign');
 editingPlan=task;
 if(!task.target)$('hint').textContent='保存后将旧版任务改为按日期安排，原打卡记在首次执行日。';
}
let pausedPlan=null;
let planOwner='';
let savingPlan=false;

function editorMessage(message){
 const status=$('saveStatus');
 status.textContent=message;
 if(message && $('editor').open)status.scrollIntoView({block:'nearest'});
}
function pauseForLogin(){
 if(!planMode || !$('editor').open)return;
 const kind=$('kind').value;
 pausedPlan={
   owner:planOwner, mode:planMode, original:editingPlan, retryId,
   values:{kind,title:$('name').value,start:$('start').value,end:$('end').value,
     period:intervalMode()?Number($('period').value):0,times:slotValues().join(','),
     unit:$('unit').value,parts:segmented(kind)?readParts():[]},
   savings:['savingsTarget','savingsMonthly','savingsEnd'].map(id=>$(id).value)
 };
 closeEditor();
 authDraft={email:planOwner,mode:'password'};
 coupleNotice='登录已失效。请用原账号重新登录，清单草稿已暂存。';
 navigate('couple');
}
function resumeAfterLogin(){
 if(!pausedPlan || !Lovers.account())return;
 const draft=pausedPlan;
 pausedPlan=null;
 if(draft.owner.toLowerCase()!==Lovers.account().toLowerCase() || !pairState?.paired)return;
 edit(draft.values,draft.mode);
 editingPlan=draft.original;
 editing=editingPlan?.id||0;
 $('kind').disabled=!!editingPlan;
 $('remove').hidden=!editingPlan;
 if(!editingPlan)$('formTitle').textContent=planMode==='joint'?'创建共同清单':'给对方下达任务';
 if(draft.values.kind==='goal'){
   ['savingsTarget','savingsMonthly','savingsEnd'].forEach((id,i)=>$(id).value=draft.savings[i]);
 }
 retryId=draft.retryId;
 editorMessage('已恢复草稿，请核对内容并再次保存。');
}
async function submitCoupleTask(action,payload){
 if(savingPlan)return;
 if(!Lovers.account()){pauseForLogin();return;}
 if(coupleBusy){editorMessage('上一项操作正在处理，请稍后再次保存。');return;}
 const button=$('saveTask');
 const draft=editingPlan;
 savingPlan=true;
 button.disabled=true;
 button.textContent=action==='create'&&!payload.joint&&!draft?'正在发送…':'正在保存…';
 $('dismiss').disabled=$('remove').disabled=true;
 editorMessage(button.textContent);
 try{
   if(draft){
     Object.assign(payload,changePayload(draft));
     action='edit';
   }else payload.id=operationId(action+JSON.stringify(payload));
   const success=await cloudAction(action,payload);
   if(success)closeEditor();
   else if(!Lovers.account())pauseForLogin();
   else editorMessage(coupleNotice||'保存未完成，请重试。');
 }catch(error){
   editorMessage(error.message||'保存未完成，请重试。');
 }finally{
   savingPlan=false;
   button.disabled=$('dismiss').disabled=$('remove').disabled=false;
   button.textContent='保存清单';
 }
}
function loveItems(items){
 if(!items.length)return '';
 return '<section class="remoteData">'+items.map(i=>{
 const id=esc(i.id);
 if(!i.target)return '<article class="loveCard">'+planButtons(i)+'<small>♡ '+(i.mine?'对方交给我 · 每天 22:00 提醒':'我交给对方')+'</small><h2>'+esc(i.title)+'</h2>'+
   (i.mine?'<button class="heart" data-love="finish" data-id="'+id+'" data-done="'+(!i.done)+'">'+(i.done?'♥ 已完成 · 撤销':'♡ 点亮完成')+'</button>':'<span>'+(i.done?'♥ 对方已完成':'等待对方完成')+'</span>')+'</article>';
 return '<article class="loveCard">'+planButtons(i)+'<small>♡ 共同存钱'+(i.end?' · 至 '+esc(i.end):'')+'</small><h2>'+esc(i.title)+'</h2><progress max="'+Number(i.target)+'" value="'+Number(i.saved)+'"></progress><p>共同进度 ¥'+money(i.saved)+' / '+money(i.target)+'</p><small>本月 ¥'+money(i.monthSaved)+' / '+money(i.monthly)+' · 我累计 ¥'+money(i.mySaved)+'</small>'+
 (i.saved<i.target?'<form class="cloudForm" data-op="deposit" data-id="'+id+'"><label>我这次存入（元）<input name="amount" type="number" min="0.01" max="'+money(i.target-i.saved)+'" step="0.01" required></label><button>记一笔</button></form>':'<p>♥ 已达成</p>')+'</article>';
 }).join('')+'</section>';
}
function partnerRow(t){
 const pts=Array.isArray(t.parts)?t.parts:[];
 const progress=pts.length?esc(t.finished)+' / '+esc(t.total)+' '+esc(t.unit):(t.done||t.achieved?'已完成':'未完成');
 const schedule=t.period?'每 '+Number(t.period)+' 天':esc(names[t.kind]||'清单');
 const segments=pts.map(p=>'<li>'+(p.done?'✓ ':'○ ')+esc(p.title||'分段')+' · '+esc(p.amount)+' '+esc(t.unit)+' · '+esc(p.date||'')+' '+esc(p.time||'无提醒')+'</li>').join('');
 return '<article class="row"><div><b>'+esc(t.title)+'</b><p class="meta">'+schedule+' · '+esc(t.start)+' — '+esc(t.end)+'</p><p>'+progress+'</p>'+ (segments?'<ul>'+segments+'</ul>':'<small>'+esc(t.times||'')+'</small>')+'</div></article>';
}
function passwordFields(optional=false){
 const required=optional?'':' required';
 return '<label>新密码'+(optional?'（选填）':'')+'<input name="password" type="password" autocomplete="new-password" minlength="8" maxlength="64"'+required+'></label>'+
  '<small>8 至 64 位，包含大小写字母、数字和特殊字符</small>'+
  '<label>确认新密码<input type="password" name="confirm" autocomplete="new-password" maxlength="64"'+required+'></label>';
}
function loginForm(){
 const mode=authDraft.mode||'password';
 const options=[['password','邮箱密码登录'],['signin','邮箱验证码登录'],['signup','注册新账号']];
 const captcha=authDraft.image?'<img alt="图形验证码" src="'+esc(authDraft.image)+'"><label>图中字符<input name="picture" required></label>':'';
 const fields=mode==='password'?'<label>登录密码<input type="password" name="password" autocomplete="current-password" required></label>'+captcha+
  '<button value="password">登录</button><button type="button" class="plain" data-love="useCode">首次设置密码或忘记密码？用验证码登录</button>':
  captcha+'<button value="send" formnovalidate>发送邮箱验证码</button><label>邮箱验证码<input name="code" required inputmode="numeric" autocomplete="one-time-code"></label>'+
  (mode==='signup'?passwordFields(true):'')+'<button value="verify">'+(mode==='signup'?'注册并进入':'验证并进入')+'</button>';
 return '<form data-op="auth" class="cloudForm"><label>账号操作<select name="mode">'+options.map(([key,label])=>'<option value="'+key+'" '+(mode===key?'selected':'')+'>'+label+'</option>').join('')+'</select></label>'+
  '<label>邮箱<input name="email" type="email" autocomplete="username" required value="'+esc(authDraft.email||'')+'"></label>'+fields+'</form>';
}
function passwordForm(){
 return '<details id="passwordSettings"><summary>设置或修改登录密码</summary><form data-op="setPassword" class="cloudForm">'+
  '<button type="button" data-love="reauth">发送邮箱验证码</button><label>邮箱验证码<input name="code" autocomplete="one-time-code" inputmode="numeric" required></label>'+
  '<label>原密码（首次设置可留空）<input type="password" name="old" autocomplete="current-password"></label>'+
  passwordFields()+'<button>保存登录密码</button></form></details>';
}
function changeLoginMode(form,mode){
 authDraft={mode,email:form.elements.email.value.trim()};
 coupleNotice='';
 renderCouple();
}
function validPassword(form){
 const pass=form.elements.password,confirm=form.elements.confirm;
 if(!confirm)return true;
 pass.setCustomValidity(pass.value && !(/^[\s\S]{8,64}$/.test(pass.value)&&/[a-z]/.test(pass.value)&&/[A-Z]/.test(pass.value)&&/\d/.test(pass.value)&&/[^a-zA-Z0-9\s]/.test(pass.value))?'请使用大小写字母、数字和特殊字符':'');
 confirm.setCustomValidity(pass.value===confirm.value?'':'两次输入的密码不一致');
 return form.reportValidity();
}
document.addEventListener('input',e=>{
 const f=e.target.closest('.cloudForm');
 if(f?.elements.confirm){
   f.elements.password.setCustomValidity('');
   f.elements.confirm.setCustomValidity('');
 }
});
document.addEventListener('change',e=>{
 if(e.target.matches('[data-op="auth"] select'))changeLoginMode(e.target.form,e.target.value);
});
function planCard(t){
 const canAct=(t.joint||t.mine)&&availablePlan(t);
 const badge=t.joint?'共同清单':t.mine?'对方交给我':'我交给对方';
 const time=t.period?'每 '+t.period+' 天':names[t.kind];
 const schedule=pretty(t.start)+' — '+pretty(t.end);
 function check(segment,checked,text){
   if(!canAct)return '<p>'+(checked?'♥ ':'♡ ')+text+'</p>';
   return '<button class="heart" data-love="mark" data-id="'+esc(t.id)+'" data-segment="'+segment+'" data-done="'+(!checked)+'" aria-pressed="'+checked+'">'+(checked?'♥ ':'♡ ')+text+'</button>';
 }
 let content='';
 if(t.parts.length){
   content='<progress max="100" value="'+t.percent+'"></progress><details data-plan="'+esc(t.id)+'" '+(expandedParts.has(t.id)?'open':'')+'><summary>'+esc(t.title)+' · '+esc(t.finished)+' / '+esc(t.total)+' '+esc(t.unit)+
     '</summary>'+
     t.parts.map((p,i)=>check(p.id,p.done,esc(p.title||'分段 '+(i+1))+' · '+esc(p.amount)+' '+esc(t.unit)+'<small> '+esc(p.time?(p.date||'每天')+' '+p.time:'不提醒')+'</small>')).join('')+'</details>';
 }else{
   content='<h2>'+esc(t.title)+'</h2><p>'+esc(t.times.split(',').join(' / '))+'</p>';
   if(t.kind==='habit')content+='<p>已打卡 '+t.count+' / 21 天</p>';
   if(t.kind==='wish')content+='<p>阶段提醒 · '+[t.start,middle(t.start,t.end),t.end].join(' · ')+'</p>';
   content+=check(0,t.done,t.done?(canAct?'已完成 · 撤销':'已完成'):canAct?'点亮完成':data.day<t.start?'未开始':data.day>t.end?'已到期':!t.active&&t.kind!=='wish'?'今天无需打卡':'待完成');
 }
 return '<article class="loveCard">'+planButtons(t)+'<small>♡ '+badge+' · '+time+'<br>'+schedule+'</small>'+content+'</article>';
}
document.addEventListener('toggle',e=>{
 const id=e.target.dataset?.plan;
 if(id){if(e.target.open)expandedParts.add(id);else expandedParts.delete(id);}
},true);
async function saveSavingsGoal(){
 const title=$('name').value.trim();
 const target=Math.round(Number($('savingsTarget').value)*100);
 const monthly=Math.round(Number($('savingsMonthly').value)*100);
 const status=$('saveStatus');
 if(!title){status.textContent='请填写目标名称';return;}
 if(!Number.isSafeInteger(target)||!Number.isSafeInteger(monthly)||target<1||monthly<1){
   status.textContent='请填写有效的目标金额';
   return;
 }
 if(editingPlan && target<editingPlan.saved){status.textContent='目标不能低于已存金额';return;}
 return submitCoupleTask('goal',{title,target,monthly,end:$('savingsEnd').value});
}
async function savePlan(joint,times){
 const kind=$('kind').value;
 const spec={kind,title:$('name').value.trim(),start:$('start').value,end:$('end').value,
  period:intervalMode()?Number($('period').value):0,times:segmented(kind)?'':times.sort().join(','),
  unit:$('unit').value.trim(),parts:segmented(kind)?readParts():[]};
 if(!spec.title){editorMessage('请填写清单名称');$('name').focus();return;}
 return submitCoupleTask('create',{joint,spec});
}
function availablePlan(task){
 return task.active || (data.day>=task.start && ['wish','big','wishParts'].includes(task.kind));
}
function coupleLists(){
 const pending=[],completed=[],sent=[],other=[];
 for(const t of data.plans){
   if(ended(t))continue;
   if(!t.mine&&!t.joint)sent.push(t);
   else if(t.done)completed.push(t);
   else if(availablePlan(t))pending.push(t);
   else other.push(t);
 }
 for(const item of pairState.items){
   if(ended(item))continue;
   if(item.target){
     (item.saved>=item.target?completed:pending).push(item);
   }else if(!item.mine)sent.push(item);
   else (item.done?completed:pending).push(item);
 }
 return {pending,completed,sent,other};
}
function coupleCards(items){
 return items.map(item=>item.joint===undefined?loveItems([item]):planCard(item)).join('');
}
function coupleTasks(){
 const {pending,completed}=coupleLists();
 let html='<div class="planActions"><button data-love="joint">创建共同清单</button><button data-love="assign">给对方下达任务</button></div>'+
   '<section class="couplePending"><h2>待完成 · '+pending.length+'</h2>'+
   (pending.length?coupleCards(pending):'<p class="empty">目前没有待完成的清单。</p>')+'</section>';
 if(completed.length){
   html+='<details id="coupleCompleted"><summary>已完成 · '+completed.length+'</summary>'+coupleCards(completed)+'</details>';
 }
 return html;
}
function coupleSettings(email){
 let html='<section class="coupleSettings"><div class="accountLine"><b>'+esc(email)+'</b><button class="plain" data-love="sync">刷新同步</button></div>'+
   passwordForm()+
   '<details id="visibilitySettings"><summary>我的清单可见性</summary><p class="meta">开启共享后，伴侣可以看到本机清单和进度。勾选为私密的清单仅自己可见。</p>'+
   '<button data-love="sharing">'+(Lovers.sharing()?'关闭本机共享':'开启本机共享')+'</button>'+
   data.tasks.filter(t=>!ended(t)).map(t=>'<label class="privacy"><input type="checkbox" data-private="'+t.id+'" '+(Lovers.hidden(String(t.id))?'checked':'')+'>私密 · '+esc(t.title)+'</label>').join('')+'</details>';
 if(pairState?.paired){
   const {sent,other}=coupleLists();
   const partner=pairState.partnerTasks.filter(t=>!ended(t));
   html+='<details id="partnerLists"><summary>对方的清单 · '+(partner.length+sent.length)+'</summary>'+
     (sent.length?'<h2>我交给对方</h2>'+coupleCards(sent):'')+
     (partner.length?'<h2>对方共享的清单</h2>'+partner.map(partnerRow).join(''):'<p class="meta">对方暂无共享的个人清单。</p>')+'</details>';
   if(other.length)html+='<details id="otherPlans"><summary>非当日安排 · '+other.length+'</summary>'+coupleCards(other)+'</details>';
 }
 if(!data.enabled)html+='<button class="notice" data-permission>开启情侣清单通知</button>';
 if(pairState?.paired)html+='<button class="danger" data-love="unlink">解除绑定</button>';
 return html+'<button class="danger" data-love="logout">退出账号</button></section>';
}
function renderCouple(){
 const email=Lovers.account();
 if(!email){
   pairState=null;
   tab='couple';
 }
 const settings=tab==='coupleSettings';
 const openSections=Array.from(document.querySelectorAll('#content details[id][open]'),el=>el.id);
 let html='<div class="coupleHeading"><h1>'+(settings?'设置':'情侣空间')+'</h1>';
 if(email)html+=settings?'<button class="plain" data-tab="couple">返回情侣空间</button>':'<button class="plain" data-tab="coupleSettings">设置</button>';
 html+='</div><p role="status" id="coupleStatus">'+esc(coupleNotice)+'</p>';
 if(!email){
   if(!coupleNotice&&Lovers.expired())html+='<p class="notice">登录已失效，请重新登录后继续。</p>';
   html+=loginForm();
 }
 else if(settings)html+=coupleSettings(email);
 else if(pairState?.paired)html+=coupleTasks();
 else if(pairState){
   html+='<section class="loveCard"><h2>绑定伴侣</h2><p>绑定后会自动共享非私密清单。请先在「设置」中检查清单可见性。</p><button data-love="invite">生成一次性邀请码</button>'+
     (inviteCode?'<label>发给对方 · 15 分钟内有效<input readonly value="'+esc(inviteCode)+'"></label>':'')+
     '<form class="cloudForm" data-op="join"><label>对方的邀请码<input name="code" required></label><button>接受邀请并绑定</button></form></section>';
 }else html+='<button class="plain" data-love="sync">刷新同步</button>';
 $('content').innerHTML=html;
 for(const id of openSections){
   if($(id) && id!=='passwordSettings')$(id).open=true;
 }
}
document.addEventListener('change',e=>{if(e.target.dataset.private)cloudAction('privacy',{id:e.target.dataset.private,hidden:e.target.checked});});
document.addEventListener('click',async e=>{
 const b=e.target.closest('[data-love]');if(!b||coupleBusy)return;
 const op=b.dataset.love;
 if(op==='useCode')return changeLoginMode(b.form,'signin');
 if(op==='assign'||op==='joint')return edit(null,op);
 if(op==='mark'){
   const plan=data.plans.find(t=>t.id===b.dataset.id);
   if(plan)return cloudAction('mark',{id:plan.id,revision:plan.revision,segment:Number(b.dataset.segment),done:b.dataset.done==='true',day:data.day});
   return;
 }
 if(op==='edit'||op==='delete'){
   const list=b.dataset.source==='item'?pairState.items:data.plans;
   const task=list.find(t=>t.id===b.dataset.id);
   if(task)return op==='edit'?openCoupleEditor(task):deleteCoupleTask(task);
   return;
 }
 if(op==='unlink'&&!confirm('解除后双方将失去对方的清单和这段关系的共同记录。继续？'))return;
 if(op==='invite'&&!Lovers.sharing()){await cloudAction('sharing',{on:true});if(coupleNotice)return;}
 const payload=op==='sharing'?{on:!Lovers.sharing()}:op==='finish'?{id:b.dataset.id,done:b.dataset.done==='true'}:{};
 cloudAction(op,payload);
});
function operationId(signature){
 if(!retryId||retryId.signature!==signature){
   const a=new Uint8Array(16);crypto.getRandomValues(a);a[6]=(a[6]&15)|64;a[8]=(a[8]&63)|128;
   const s=Array.from(a,b=>b.toString(16).padStart(2,'0')).join('');
   retryId={signature,id:[s.slice(0,8),s.slice(8,12),s.slice(12,16),s.slice(16,20),s.slice(20)].join('-')};
 }
 return retryId.id;
}
document.addEventListener('submit',async e=>{
 const f=e.target;if(!f.matches('.cloudForm'))return;e.preventDefault();if(coupleBusy)return;
 const d=new FormData(f),op=f.dataset.op;
 if(op==='auth'){
   if(!f.elements.email.reportValidity())return;
   const mode=d.get('mode'),act=e.submitter?.value||(mode==='password'?'password':'verify');
   if(act!=='send'&&!validPassword(f))return;
   authDraft={email:d.get('email').trim(),mode,image:authDraft.image||''};
   return cloudAction(act,{email:authDraft.email,signup:mode==='signup',code:(d.get('code')||'').trim(),
     password:act==='send'?'':d.get('password')||'',picture:(d.get('picture')||'').trim()});
 }
 if(op==='setPassword'){
   if(!validPassword(f))return;
   return cloudAction(op,{old:d.get('old'),password:d.get('password'),code:d.get('code').trim()});
 }
 if(op==='join'){
   const code=d.get('code').trim();
   if(!Lovers.sharing()){await cloudAction('sharing',{on:true});if(coupleNotice)return;}
   return cloudAction('join',{code});
 }
 if(op==='deposit'){
   const payload={id:f.dataset.id,cents:Math.round(Number(d.get('amount'))*100)};
   payload.request=operationId(op+JSON.stringify(payload));
   cloudAction(op,payload);
 }
});
