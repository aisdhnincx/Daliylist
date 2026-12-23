-- Acknowledge creation and read back the resulting list in one transaction.
create function public.daliylist_submit(action text, payload jsonb)
returns jsonb language plpgsql security definer set search_path=pg_catalog,daliylist as $$
declare
    state jsonb;
    task_id uuid := (payload->>'id')::uuid;
    me text := auth.uid()::text;
begin
    if action='create' then
        perform public.daliylist_plans('create',payload);
        if not exists(select 1 from plan p join member m on m.pair=p.pair
                      where p.id=task_id and p.author=me and m.uid=me and p.spec=payload->'spec'
                          and p.joint=(payload->>'joint')::boolean) then
            raise exception '无法确认创建结果，请刷新后查看';
        end if;
    elsif action='goal' then
        perform public.daliylist_space('goal',payload);
        if not exists(select 1 from item i join member m on m.pair=i.pair
                      where i.id=task_id and i.author=me and m.uid=me and i.title=btrim(payload->>'title')
                          and i.target=(payload->>'target')::bigint and i.monthly=(payload->>'monthly')::bigint
                          and i.ends_on is not distinct from nullif(payload->>'end','')::date) then
            raise exception '无法确认存钱目标，请刷新后查看';
        end if;
    else
        raise exception '未知创建操作';
    end if;
    state := public.daliylist_plans('view','{}');
    return state;
end $$;
revoke all on function public.daliylist_submit(text,jsonb) from public, anon;
grant execute on function public.daliylist_submit(text,jsonb) to authenticated;
