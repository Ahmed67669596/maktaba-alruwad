-- مكتبة الروّاد — مزايا الأدمن v1.9: إشعارات موجهة لمرحلة/صف،
-- وإحصائية نمو أسبوعية. يُطبَّق بعد ترحيلات 14 و15 ديسمبر
-- (admin-plus). آمن لإعادة التشغيل.
--
-- الاستهداف: target_stage/target_grade فارغان = كل الطلاب.
-- مواضيع FCM المقابلة (يشترك فيها تطبيق الطالب):
--   الكل: announcements
--   مرحلة: stage_primary / stage_middle / stage_secondary
--   صف: grade_p1..grade_p6 / grade_m1..grade_m3 / grade_s1..grade_s3
-- الإشعار الفوري الموجه يحتاج أيضاً تحديث دالة maktaba-push
-- لقبول حقل topic ونشرها، واشتراك تطبيق الطالب في موضوع صفه.

create extension if not exists pgcrypto with schema extensions;

-- ---------- أعمدة الاستهداف ----------
alter table public.maktaba_announcements
    add column if not exists target_stage text not null default '';
alter table public.maktaba_announcements
    add column if not exists target_grade text not null default '';
alter table public.maktaba_scheduled_pushes
    add column if not exists target_stage text not null default '';
alter table public.maktaba_scheduled_pushes
    add column if not exists target_grade text not null default '';

-- ---------- حفظ إعلان مع الاستهداف (صلاحية announcements) ----------
-- نفس الاسم مع وسيطين إضافيين بقيم افتراضية: الأدمن القديم يستمر،
-- والجديد يرسلهما. نحذف التوقيع القديم أولاً حتى لا يبقى غموض.
drop function if exists public.maktaba_admin_upsert_announcement(
    text, uuid, text, text, bool);
create or replace function public.maktaba_admin_upsert_announcement(
    p_code text, p_id uuid, p_title text, p_body text, p_active bool,
    p_target_stage text default '', p_target_grade text default '')
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'announcements');
    if p_title is null or length(trim(p_title)) = 0 then
        raise exception 'announcement title required';
    end if;
    if p_id is null then
        insert into public.maktaba_announcements
            (title, body, active, target_stage, target_grade)
        values (trim(p_title), coalesce(p_body, ''),
                coalesce(p_active, true),
                coalesce(trim(p_target_stage), ''),
                coalesce(trim(p_target_grade), ''))
        returning id into v_id;
    else
        update public.maktaba_announcements
           set title = trim(p_title), body = coalesce(p_body, ''),
               active = coalesce(p_active, true),
               target_stage = coalesce(trim(p_target_stage), ''),
               target_grade = coalesce(trim(p_target_grade), '')
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'announcement not found'; end if;
    end if;
    return v_id;
end;
$$;
grant execute on function public.maktaba_admin_upsert_announcement(
    text, uuid, text, text, bool, text, text) to anon, authenticated;

-- ---------- جدولة إشعار مع الاستهداف ----------
drop function if exists public.maktaba_admin_upsert_scheduled_push(
    text, uuid, text, text, timestamptz);
create or replace function public.maktaba_admin_upsert_scheduled_push(
    p_code text, p_id uuid, p_title text, p_body text,
    p_send_at timestamptz,
    p_target_stage text default '', p_target_grade text default '')
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_actor jsonb := public.maktaba_require_perm(p_code, 'announcements');
    v_id uuid;
begin
    if p_title is null or length(trim(p_title)) = 0 then
        raise exception 'announcement title required';
    end if;
    if p_id is null then
        insert into public.maktaba_scheduled_pushes
            (title, body, send_at, status, created_by,
             target_stage, target_grade)
        values (trim(p_title), coalesce(p_body, ''), p_send_at, 'pending',
                coalesce(v_actor ->> 'name', ''),
                coalesce(trim(p_target_stage), ''),
                coalesce(trim(p_target_grade), ''))
        returning id into v_id;
    else
        update public.maktaba_scheduled_pushes
           set title = trim(p_title), body = coalesce(p_body, ''),
               send_at = p_send_at, status = 'pending',
               target_stage = coalesce(trim(p_target_stage), ''),
               target_grade = coalesce(trim(p_target_grade), '')
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'scheduled push not found'; end if;
    end if;
    return v_id;
end;
$$;
grant execute on function public.maktaba_admin_upsert_scheduled_push(
    text, uuid, text, text, timestamptz, text, text)
    to anon, authenticated;

-- ---------- لقطات يومية للنمو الأسبوعي ----------
-- عدّادات التنزيل/البحث مجمّعة بلا تاريخ، فتُحفظ لقطة يومية
-- للإجماليات عند فتح لوحة الأدمن، ويُحسب فرق كل أسبوع منها.
-- المستخدمون الجدد يُحسبون من first_seen مباشرة (تاريخي كامل).
create table if not exists public.maktaba_daily_stats (
    day date primary key,
    total_users bigint not null default 0,
    total_downloads bigint not null default 0,
    total_searches bigint not null default 0,
    recorded_at timestamptz not null default now()
);
alter table public.maktaba_daily_stats enable row level security;
revoke all on public.maktaba_daily_stats from anon, authenticated;

-- نمو آخر 8 أسابيع (صلاحية stats): أسبوع يبدأ الاثنين بتوقيت
-- الخرطوم. كل استدعاء يحدّث لقطة اليوم أولاً.
create or replace function public.maktaba_admin_weekly_growth(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_today date := (now() at time zone 'Africa/Khartoum')::date;
    v_result jsonb;
begin
    perform public.maktaba_require_perm(p_code, 'stats');
    insert into public.maktaba_daily_stats
        (day, total_users, total_downloads, total_searches, recorded_at)
    values (
        v_today,
        (select count(*) from public.maktaba_devices),
        coalesce((select sum(count) from public.maktaba_counters
                  where kind = 'download'), 0),
        coalesce((select sum(count) from public.maktaba_counters
                  where kind = 'search'), 0),
        now())
    on conflict (day) do update
        set total_users = excluded.total_users,
            total_downloads = excluded.total_downloads,
            total_searches = excluded.total_searches,
            recorded_at = now();

    select coalesce(jsonb_agg(row_to_json(w) order by w.week_start), '[]'::jsonb)
      into v_result
      from (
        select
            wk::date as week_start,
            (select count(*) from public.maktaba_devices d
              where (d.first_seen at time zone 'Africa/Khartoum')::date
                    >= wk::date
                and (d.first_seen at time zone 'Africa/Khartoum')::date
                    < wk::date + 7) as new_users,
            greatest(0,
                coalesce((select s.total_downloads
                            from public.maktaba_daily_stats s
                           where s.day < wk::date + 7
                           order by s.day desc limit 1), 0)
              - coalesce((select s.total_downloads
                            from public.maktaba_daily_stats s
                           where s.day < wk::date
                           order by s.day desc limit 1), 0)) as downloads,
            greatest(0,
                coalesce((select s.total_searches
                            from public.maktaba_daily_stats s
                           where s.day < wk::date + 7
                           order by s.day desc limit 1), 0)
              - coalesce((select s.total_searches
                            from public.maktaba_daily_stats s
                           where s.day < wk::date
                           order by s.day desc limit 1), 0)) as searches
          from generate_series(
                date_trunc('week', v_today::timestamp) - interval '7 weeks',
                date_trunc('week', v_today::timestamp),
                interval '1 week') as wk
      ) w;
    return jsonb_build_object('weeks', v_result);
end;
$$;
grant execute on function public.maktaba_admin_weekly_growth(text)
    to anon, authenticated;
