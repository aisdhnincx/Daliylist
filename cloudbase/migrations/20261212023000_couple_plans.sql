-- Keep the 1.3 RPC and its savings ledger available to older clients.
create table daliylist.plan (
    id uuid primary key,
    pair uuid not null,
    author text not null,
    recipient text not null,
    joint boolean not null,
    spec jsonb not null,
    marks jsonb not null default '{}',
    created timestamptz not null default now()
);
create index plan_pair on daliylist.plan(pair, created desc);
revoke all on daliylist.plan from public, anon, authenticated;

create function public.daliylist_plans(action text, payload jsonb default '{}')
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
begin
    if me is null or coalesce(auth.jwt()->>'is_anonymous','false')='true' then
        raise exception '请先登录';
    end if;
    -- The existing RPC locks this user's membership until the transaction ends.
    if action in ('sync','view') then
        result := public.daliylist_space(action,payload);
        return result || jsonb_build_object('plans', coalesce((
            select jsonb_agg(p.spec || jsonb_build_object(
                'id',p.id,'mine',p.recipient=me,'joint',p.joint,'marks',p.marks
            ) order by p.created desc)
            from plan p join member m on m.pair=p.pair
            where m.uid=me and me in (p.author,p.recipient)
        ),'[]'));
    end if;
    select pair into bond from member where uid=me for update;
    select uid into partner from member where pair=bond and uid<>me;
    if partner is null then raise exception '请先绑定伴侣'; end if;

    if action='create' then
        spec_in := payload->'spec';
    elsif action='mark' then
        select * into plan_row from plan
          where id=(payload->>'id')::uuid and pair=bond and me in (author,recipient) for update;
        if not found or (not plan_row.joint and plan_row.recipient<>me) then
            raise exception '仅执行人可打卡';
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
    if action='create' then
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
        insert into plan(id,pair,author,recipient,joint,spec)
        values((payload->>'id')::uuid,bond,me,partner,(payload->>'joint')::boolean,spec_in)
        on conflict(id) do nothing;
    else
        day_key := (payload->>'day')::date;
        segment := (payload->>'segment')::integer;
        if (day_key >= starts and jsonb_typeof(payload->'done')='boolean'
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
