alter table daliylist.item add column ends_on date check(ends_on between '0001-01-01' and '9999-12-31');

create or replace function public.daliylist_space(action text, payload jsonb default '{}') returns jsonb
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
   insert into item(id,pair,author,recipient,title,target,monthly,ends_on) values((payload->>'id')::uuid,bond,me,other_id,btrim(payload->>'title'),case when action='goal' then (payload->>'target')::bigint else 0 end,case when action='goal' then (payload->>'monthly')::bigint else 0 end,case when action='goal' then nullif(payload->>'end','')::date end) on conflict(id) do nothing;
   if action='goal' and ((payload->>'target')::bigint<=0 or (payload->>'monthly')::bigint<=0) then raise exception '金额须大于零';end if;
 elsif action in ('finish','deposit') and other_id is not null then
   select * into it from item where id=(payload->>'id')::uuid and pair=bond for update;
   if not found then raise exception '清单已失效';end if;
   if action='finish' then
     if it.target<>0 or it.recipient<>me then raise exception '仅执行人可打卡';end if;
     update item set done=(payload->>'done')::boolean where id=it.id;
   else
     if it.ends_on < (now() at time zone 'Asia/Shanghai')::date then raise exception '清单已结束';end if;
     request_id:=(payload->>'request')::uuid;
     if exists(select 1 from entry where id=request_id and who=me and item=it.id) then return '{}';end if;
     amount:=(payload->>'cents')::bigint;
     select coalesce(sum(cents),0) into contributed from entry where item=it.id;
     if amount<=0 or amount>it.target-contributed then raise exception '金额须在目标剩余额度内';end if;
     insert into entry(id,item,who,cents) values(request_id,it.id,me,amount);
   end if;
 elsif action<>'view' then raise exception '请先绑定伴侣';end if;
 return jsonb_build_object('paired',bond is not null,'partnerTasks',coalesce((select jsonb_agg(p) from shelf cross join lateral jsonb_array_elements(items) p where uid=other_id),'[]'),
 'items',coalesce((select jsonb_agg(jsonb_build_object('id',i.id,'title',i.title,'mine',i.recipient=me,'target',i.target,'end',coalesce(i.ends_on::text,''),'monthly',i.monthly,'done',i.done,'saved',coalesce(a.total,0),'monthSaved',coalesce(a.monthly,0),'mySaved',coalesce(a.mine,0)) order by i.created desc)
 from item i left join lateral(select sum(cents) total,sum(cents) filter(where date_trunc('month',stamp at time zone 'Asia/Shanghai')=date_trunc('month',now() at time zone 'Asia/Shanghai')) monthly,sum(cents) filter(where who=me) mine from entry where item=i.id) a on true where i.pair=bond),'[]'));
end $$;
revoke all on function public.daliylist_space(text,jsonb) from public,anon;
grant execute on function public.daliylist_space(text,jsonb) to authenticated;




create or replace function public.daliylist_plans(action text, payload jsonb default '{}')
returns jsonb language plpgsql security definer set search_path=pg_catalog,daliylist as $$
declare
    me text := auth.uid()::text;
    bond uuid;
    partner text;
    result jsonb;
    plan_row daliylist.plan%rowtype;
    spec_in jsonb;
    kind text;
    starts date;
    ends date;
    gap integer;
    parts jsonb;
    point jsonb;
    slots text[];
    slot text;
    day_key date;
    segment integer;
    mark_key text;
    old_item daliylist.item%rowtype;
    amount_saved bigint;
    old_segment integer;
    segment_map jsonb := '{}';
    retained jsonb := '{}';
    previous_key text;
    new_title text;
    legacy boolean := coalesce(payload->>'source'='item',false);
begin
    if me is null or coalesce(auth.jwt()->>'is_anonymous','false')='true' then
        raise exception '请先登录';
    end if;
    -- The existing RPC locks this user's membership until the transaction ends.
    if action in ('sync','view') then
        result := public.daliylist_space(action,payload);
        return result || jsonb_build_object('plans', coalesce((
            select jsonb_agg(p.spec || jsonb_build_object(
                'id',p.id,'mine',p.recipient=me,'joint',p.joint,'marks',p.marks,'revision',p.revision
            ) order by p.created desc)
            from plan p join member m on m.pair=p.pair
            where m.uid=me and me in (p.author,p.recipient)
        ),'[]'));
    end if;
    select pair into bond from member where uid=me for update;
    select uid into partner from member where pair=bond and uid<>me;
    if partner is null then raise exception '请先绑定伴侣'; end if;

    if action in ('edit','delete') then
        if legacy then
            select * into old_item from item where id=(payload->>'id')::uuid
                and pair=bond and me in (author,recipient) for update;
            if not found or (old_item.target=0 and old_item.author<>me) then
                raise exception '清单已删除或无权修改';
            end if;
            select coalesce(sum(cents),0) into amount_saved from entry where item=old_item.id;
            if coalesce(old_item.ends_on::text,'') is distinct from coalesce(payload#>>'{previous,end}','')
                or old_item.title is distinct from payload#>>'{previous,title}'
                or old_item.target is distinct from (payload#>>'{previous,target}')::bigint
                or old_item.monthly is distinct from (payload#>>'{previous,monthly}')::bigint
                or amount_saved is distinct from (payload#>>'{previous,saved}')::bigint
                or old_item.done is distinct from (payload#>>'{previous,done}')::boolean then
                raise exception '清单有新变化，请刷新后再操作';
            end if;
            if action='delete' then
                delete from entry where item=old_item.id;
                delete from item where id=old_item.id;
                return public.daliylist_plans('view','{}');
            end if;
            if old_item.target>0 then
                new_title := btrim(payload->>'title');
                if (length(new_title) between 1 and 120
                    and (payload->>'target')::bigint between greatest(1,amount_saved) and 9007199254740991
                    and (payload->>'monthly')::bigint between 1 and 9007199254740991) is not true then
                    raise exception '请检查名称和金额，总目标不能低于已存金额';
                end if;
                update item set title=new_title,target=(payload->>'target')::bigint,
                    monthly=(payload->>'monthly')::bigint,ends_on=nullif(payload->>'end','')::date where id=old_item.id;
                return public.daliylist_plans('view','{}');
            end if;
            if payload#>>'{spec,kind}' is distinct from 'daily' or (payload->>'joint')::boolean is distinct from false then
                raise exception '旧版任务请使用每日任务设置';
            end if;
        else
            select * into plan_row from plan where id=(payload->>'id')::uuid
                and pair=bond and me in (author,recipient) for update;
            if not found or (not plan_row.joint and plan_row.author<>me) then
                raise exception '清单已删除或无权修改';
            end if;
            if (payload->>'revision')::integer is distinct from plan_row.revision then
                raise exception '清单已被修改，请刷新后再操作';
            end if;
            if action='delete' then
                delete from plan where id=plan_row.id;
                return public.daliylist_plans('view','{}');
            end if;
            if plan_row.spec->>'kind' is distinct from payload#>>'{spec,kind}'
                or plan_row.joint is distinct from (payload->>'joint')::boolean then
                raise exception '不能变更清单类型或执行人';
            end if;
        end if;
    end if;

    if action in ('create','edit') then
        spec_in := payload->'spec';
    elsif action='mark' then
        select * into plan_row from plan
          where id=(payload->>'id')::uuid and pair=bond and me in (author,recipient) for update;
        if not found or (not plan_row.joint and plan_row.recipient<>me) then
            raise exception '仅执行人可打卡';
        end if;
        if payload ? 'revision' and (payload->>'revision')::integer is distinct from plan_row.revision then
            raise exception '清单已被修改，请刷新后再打卡';
        end if;
        spec_in := plan_row.spec;
    else
        raise exception '未知清单操作';
    end if;
    kind := spec_in->>'kind';
    starts := (spec_in->>'start')::date;
    ends := (spec_in->>'end')::date;
    gap := (spec_in->>'period')::integer;
    parts := spec_in->'parts';
    if action in ('create','edit') then
        if (kind in ('daily','habit','wish','life','big','wishParts')
            and length(btrim(spec_in->>'title')) between 1 and 120
            and jsonb_typeof(spec_in->'title')='string'
            and jsonb_typeof(spec_in->'unit')='string'
            and starts between date '0001-01-01' and ends and ends <= date '9999-12-31'
            and starts::text=spec_in->>'start' and ends::text=spec_in->>'end'
            and (kind<>'habit' or ends-starts=20)
            and (gap=0 or (kind='daily' and gap between 1 and ends-starts))
            and jsonb_typeof(parts)='array'
            and jsonb_typeof(payload->'joint')='boolean') is not true then
            raise exception '请检查名称、类型和日期范围';
        end if;
        if kind in ('life','big','wishParts') then
            if jsonb_array_length(parts)=0 then raise exception '至少需要一个分段'; end if;
            for point in select value from jsonb_array_elements(parts) loop
                if (jsonb_typeof(point->'title')='string'
                    and point->>'amount' ~ '^[0-9]+([.][0-9]+)?$' and (point->>'amount')::numeric>0
                    and (point->>'date'='' or (kind<>'life' and (point->>'date')::date between starts and ends
                        and ((point->>'date')::date)::text=point->>'date'))
                    and (point->>'time' ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
                        or (kind<>'life' and point->>'date'='' and point->>'time'=''))) is not true then
                    raise exception '请检查分段完成量和提醒时间';
                end if;
            end loop;
        else
            slots := string_to_array(spec_in->>'times',',');
            if (jsonb_array_length(parts)=0 and cardinality(slots) between 1 and 3
                and cardinality(slots)=(select count(distinct t) from unnest(slots) t)
                and (gap=0 or '09:00'=any(slots))) is not true then
                raise exception '请设置 1 至 3 个不同的提醒时间';
            end if;
            foreach slot in array slots loop
                if slot !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then raise exception '时间不正确'; end if;
            end loop;
        end if;
        if action='edit' then
            if legacy then
                -- Move a pre-schedule assignment to the regular daily planner on its first edit.
                if old_item.done then
                    retained:=jsonb_build_object((starts+gap)::text||'/0',true);
                end if;
                insert into plan(id,pair,author,recipient,joint,spec,marks,created)
                values(old_item.id,bond,me,old_item.recipient,false,spec_in,retained,old_item.created);
                delete from item where id=old_item.id;
                return public.daliylist_plans('view','{}');
            end if;

            -- A retained point carries its prior one-based position. Zero denotes a new point.
            if jsonb_array_length(parts)=0 then
                segment_map := '{"0":0}';
            else
                segment := 0;
                for point in select value from jsonb_array_elements(parts) loop
                    segment := segment+1;
                    old_segment := (point->>'id')::integer;
                    if old_segment is null or old_segment<0 or old_segment>jsonb_array_length(plan_row.spec->'parts')
                        or segment_map ? old_segment::text then
                        raise exception '分段已变化，请刷新后再编辑';
                    end if;
                    if old_segment>0 then
                        segment_map := segment_map || jsonb_build_object(old_segment::text,segment);
                    end if;
                end loop;
            end if;
            for previous_key in select jsonb_object_keys(plan_row.marks) loop
                segment := (segment_map->>split_part(previous_key,'/',2))::integer;
                if segment is null then continue; end if;
                if kind in ('daily','habit','life') then
                    day_key := split_part(previous_key,'/',1)::date;
                    if day_key not between starts and ends or
                        (gap>0 and (day_key=starts or (day_key-starts)%gap<>0)) then continue; end if;
                end if;
                retained := retained || jsonb_build_object(split_part(previous_key,'/',1)||'/'||segment,true);
            end loop;
            update plan set spec=spec_in, marks=retained, revision=revision+1 where id=plan_row.id;
            return public.daliylist_plans('view','{}');
        end if;
        insert into plan(id,pair,author,recipient,joint,spec)
        values((payload->>'id')::uuid,bond,me,partner,(payload->>'joint')::boolean,spec_in)
        on conflict(id) do nothing;
    else
        day_key := (payload->>'day')::date;
        segment := (payload->>'segment')::integer;
        if (day_key between starts and ends and jsonb_typeof(payload->'done')='boolean'
            and (case when jsonb_array_length(parts)=0 then segment=0
                      else segment between 1 and jsonb_array_length(parts) end)) is not true then
            raise exception '请检查打卡日期和分段';
        end if;
        if kind in ('daily','habit','life') then
            if day_key>ends or (gap>0 and (day_key=starts or (day_key-starts)%gap<>0)) then
                raise exception '当天无需打卡';
            end if;
            mark_key := day_key::text;
        else
            mark_key := '*';
        end if;
        mark_key := mark_key || '/' || segment;
        update plan set marks=case when (payload->>'done')::boolean
            then marks || jsonb_build_object(mark_key,true) else marks - mark_key end
        where id=plan_row.id;
    end if;
    return '{}';
end $$;
revoke all on function public.daliylist_plans(text,jsonb) from public, anon;
grant execute on function public.daliylist_plans(text,jsonb) to authenticated;

create function daliylist.cleanup_history() returns void language plpgsql
set search_path=pg_catalog,daliylist as $$
declare cutoff date := (now() at time zone 'Asia/Shanghai')::date - 7;
begin
    delete from plan where (spec->>'end')::date < cutoff;
    perform id from item where ends_on < cutoff order by id for update;
    delete from entry e using item i where e.item=i.id and i.ends_on < cutoff;
    delete from item where ends_on < cutoff;
    update shelf s set items=coalesce((
        select jsonb_agg(t order by pos) from jsonb_array_elements(s.items) with ordinality as r(t,pos)
        where coalesce(t->>'end','9999-12-31') >= cutoff::text
    ),'[]') where exists(
        select 1 from jsonb_array_elements(s.items) t where t->>'end' < cutoff::text
    );
end $$;
revoke all on function daliylist.cleanup_history() from public,anon,authenticated;
