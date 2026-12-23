create schema daliylist;
revoke all on schema daliylist from public, anon, authenticated;
create table daliylist.member(uid text primary key, pair uuid, invite uuid unique, expires timestamptz);
create table daliylist.shelf(uid text not null, device uuid not null, items jsonb not null, primary key(uid,device));
create table daliylist.item(id uuid primary key, pair uuid not null, author text not null, recipient text not null, title text not null check(length(title) between 1 and 120), target bigint not null check(target>=0), monthly bigint not null check(monthly>=0), done boolean not null default false, created timestamptz not null default now());
create table daliylist.entry(id uuid primary key,item uuid not null references daliylist.item, who text not null, cents bigint not null check(cents>0),stamp timestamptz not null default now());
create function public.daliylist_space(action text, payload jsonb default '{}') returns jsonb
language plpgsql security definer set search_path=pg_catalog,daliylist as $$
declare me text:=auth.uid()::text; bond uuid; other_id text; code uuid; it daliylist.item%rowtype; amount bigint; contributed bigint; request_id uuid;
begin
 if me is null or coalesce(auth.jwt()->>'is_anonymous','false')='true' then raise exception '请先登录'; end if;
 insert into member(uid) values(me) on conflict do nothing;
 if action='join' then
   select uid into other_id from member where invite=(payload->>'code')::uuid and expires>now();
   if other_id is null or other_id=me then raise exception '邀请码无效或已过期'; end if;
   perform uid from member where uid in(me,other_id) order by uid for update;
   if exists(select 1 from member where uid in(me,other_id) and pair is not null)
      or not exists(select 1 from member where uid=other_id and invite=(payload->>'code')::uuid and expires>now()) then raise exception '绑定状态已变化'; end if;
   update member set pair=(select gen_random_uuid()),invite=null,expires=null where uid in(me,other_id);
   return '{}';
 end if;
 select pair into bond from member where uid=me for update;
 if action='invite' and bond is null then
   code:=gen_random_uuid(); update member set invite=code,expires=now()+interval '15 minutes' where uid=me;
   return jsonb_build_object('code',code);
 end if;
 if action='unlink' then
   update member set pair=null,invite=null,expires=null where pair=bond or uid=me;
   return '{}';
 end if;
 select uid into other_id from member where pair=bond and uid<>me;
 if action='sync' then
   if jsonb_typeof(payload->'items') is distinct from 'array' then raise exception '清单格式有误';end if;
   insert into shelf values(me,(payload->>'device')::uuid,payload->'items') on conflict(uid,device) do update set items=excluded.items;
 elsif action in ('assign','goal') and other_id is not null then
   insert into item(id,pair,author,recipient,title,target,monthly) values((payload->>'id')::uuid,bond,me,other_id,btrim(payload->>'title'),case when action='goal' then (payload->>'target')::bigint else 0 end,case when action='goal' then (payload->>'monthly')::bigint else 0 end) on conflict(id) do nothing;
   if action='goal' and ((payload->>'target')::bigint<=0 or (payload->>'monthly')::bigint<=0) then raise exception '金额须大于零';end if;
 elsif action in ('finish','deposit') and other_id is not null then
   select * into it from item where id=(payload->>'id')::uuid and pair=bond for update;
   if not found then raise exception '清单已失效';end if;
   if action='finish' then
     if it.target<>0 or it.recipient<>me then raise exception '仅执行人可打卡';end if;
     update item set done=(payload->>'done')::boolean where id=it.id;
   else
     request_id:=(payload->>'request')::uuid;
     if exists(select 1 from entry where id=request_id and who=me and item=it.id) then return '{}';end if;
     amount:=(payload->>'cents')::bigint;
     select coalesce(sum(cents),0) into contributed from entry where item=it.id;
     if amount<=0 or amount>it.target-contributed then raise exception '金额须在目标剩余额度内';end if;
     insert into entry(id,item,who,cents) values(request_id,it.id,me,amount);
   end if;
 elsif action<>'view' then raise exception '请先绑定伴侣';end if;
 return jsonb_build_object('paired',bond is not null,'partnerTasks',coalesce((select jsonb_agg(p) from shelf cross join lateral jsonb_array_elements(items) p where uid=other_id),'[]'),
 'items',coalesce((select jsonb_agg(jsonb_build_object('id',i.id,'title',i.title,'mine',i.recipient=me,'target',i.target,'monthly',i.monthly,'done',i.done,'saved',coalesce(a.total,0),'monthSaved',coalesce(a.monthly,0),'mySaved',coalesce(a.mine,0)) order by i.created desc)
 from item i left join lateral(select sum(cents) total,sum(cents) filter(where date_trunc('month',stamp at time zone 'Asia/Shanghai')=date_trunc('month',now() at time zone 'Asia/Shanghai')) monthly,sum(cents) filter(where who=me) mine from entry where item=i.id) a on true where i.pair=bond),'[]'));
end $$;
revoke all on function public.daliylist_space(text,jsonb) from public,anon;
grant execute on function public.daliylist_space(text,jsonb) to authenticated;

