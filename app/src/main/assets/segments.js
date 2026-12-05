'use strict';
const expandedParts=new Set();
function segmented(kind){return ['life','big','wishParts'].includes(kind);}
function partCard(task){
 const daily=task.kind==='life', open=expandedParts.has(task.id);
 const enabled=data.day>=task.start&&(!daily||data.day<=task.end);
 const unit=esc(task.unit), id=task.id;
 const children=task.parts.map((p,i)=>{
   const name=p.title||'分段 '+(i+1);
   const when=p.date?p.date+' '+p.time:p.time?'每天 '+p.time:'不提醒';
   return '<button class="partItem" data-task="'+id+'" data-part="'+p.id+'" aria-pressed="'+p.done+'" '+(enabled?'':'disabled')+'>'+
     '<span class="partCheck" aria-hidden="true">'+(p.done?'✓':'○')+'</span><span>'+esc(name)+'<small>'+esc(when)+'</small></span><strong>'+esc(p.amount)+' '+unit+'</strong></button>';
 }).join('');
 return '<article class="partCard"><div class="partHead"><button class="partSummary" data-expand="'+id+'" aria-expanded="'+open+'"><span class="meta">'+names[task.kind]+' · '+(daily?'今日进度':'累计进度')+'</span><b>'+esc(task.title)+'</b>'+
   '<span class="progressText">'+esc(task.finished)+' / '+esc(task.total)+' '+unit+' · '+task.percent+'%</span><progress max="100" value="'+task.percent+'"></progress>'+
   '<span class="meta">'+task.parts.filter(p=>p.done).length+' / '+task.parts.length+' 段完成　⌄</span></button>'+
   '<button class="plain" aria-label="编辑 '+esc(task.title)+'" data-edit="'+id+'">⋯</button></div>'+
   '<div class="partList" '+(open?'':'hidden')+'>'+children+'</div></article>';
}
function readPart(row){
 const value=field=>row.querySelector('[data-field="'+field+'"]').value;
 const mode=$('kind').value==='life'?'daily':value('mode');
 return {id:Number(row.dataset.id),title:value('title'),amount:value('amount'),date:mode==='once'?value('date'):'',time:mode==='off'?'':value('time')};
}
function readParts(){return Array.from($('partsEditor').children,readPart);}
function addPartEditor(part){
 const box=$('partsEditor');
 const row=document.createElement('section');
 const prev=box.lastElementChild?readPart(box.lastElementChild):null;
 const nextHour=prev&&prev.time?(Number(prev.time.slice(0,2))+2)%24:8;
 const defaults={id:0,title:'',amount:prev?prev.amount:'1',date:'',time:String(nextHour).padStart(2,'0')+':00'};
 const p=part||defaults;
 row.className='pointEditor';row.dataset.id=p.id;
 row.innerHTML='<div class="section"><b class="pointNumber"></b><button type="button" class="plain" data-drop>移除</button></div>'+
   '<label>分段名称（选填）<input data-field="title"></label><label>完成量<input required type="number" step="any" min="0" data-field="amount"></label>'+
   '<label class="pointMode">提醒方式<select data-field="mode"><option value="daily">每天</option><option value="once">指定日期</option><option value="off">不提醒</option></select></label>'+
   '<label class="pointDate">提醒日期<input type="date" data-field="date"></label>'+
   '<label>提醒时间<input type="time" data-field="time"></label>';
 for(const field of ['title','amount','date','time']) row.querySelector('[data-field="'+field+'"]').value=p[field];
 row.querySelector('[data-field="mode"]').value=p.date?'once':p.time?'daily':'off';
 box.appendChild(row);
}
function syncPoints(){
 const daily=$('kind').value==='life';
 const rows=Array.from($('partsEditor').children);
 let total=0;
 rows.forEach((row,i)=>{
   row.querySelector('.pointNumber').textContent='分段 '+(i+1);
   row.querySelector('[data-drop]').disabled=rows.length===1;
   const date=row.querySelector('[data-field="date"]'),time=row.querySelector('[data-field="time"]');
   const mode=daily?'daily':row.querySelector('[data-field="mode"]').value;
   row.querySelector('.pointMode').hidden=daily;
   row.querySelector('.pointDate').hidden=date.disabled=mode!=='once';
   date.required=!date.disabled;
   date.min=$('start').value;date.max=$('end').value;
   time.closest('label').hidden=time.disabled=mode==='off';time.required=!time.disabled;
   if(time.required&&!time.value)time.value='09:00';
   const amount=row.querySelector('[data-field="amount"]');
   amount.setCustomValidity(Number(amount.value)>0?'':'请输入大于零的完成量');
   total+=Number(amount.value)||0;
 });
 $('partTotal').textContent=(daily?'每日目标 ':'总目标 ')+Number(total.toPrecision(12))+' '+$('unit').value+' · '+rows.length+' 段';
}
function updatePartFields(kind){
 const on=segmented(kind);
 $('partFields').hidden=$('partFields').disabled=!on;
 $('ordinaryTimes').hidden=$('ordinaryTimes').disabled=on;
 if(on){
   if(!$('partsEditor').childElementCount)addPartEditor();
   syncPoints();
 }
}
function bindPartEditor(){
 $('addPart').onclick=()=>{addPartEditor();syncPoints();};
 $('partsEditor').onclick=e=>{
   if(e.target.closest('[data-drop]')&&$('partsEditor').childElementCount>1){
     e.target.closest('.pointEditor').remove();syncPoints();
   }
 };
 $('partFields').oninput=syncPoints;
 $('partFields').onchange=syncPoints;
}
