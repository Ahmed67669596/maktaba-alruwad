-- ============================================================
-- مكتبة الروّاد — ترحيل موحّد 15 ديسمبر 2026 (تشغيل واحد في SQL Editor)
-- ============================================================
-- هذا الملف يجمع ترحيلين بترتيبهما، وكلاهما آمن لإعادة التشغيل
-- (idempotent): تشغيله مرة ثانية لا يكسر شيئاً ولا يمسح بيانات.
--
--   الجزء الأول: مزايا الأدمن v1.8 (admin-plus)
--     * عدّادات التنزيل والبحث المجهولة (maktaba_counters +
--       maktaba_track_event + maktaba_admin_top_events)
--     * الإشعارات المجدولة (maktaba_scheduled_pushes + دوالها)
--     * تقويم سؤال اليوم (maktaba_daily_schedule + دالتاه)
--     * سجل نشاط المالك والمشرفين (maktaba_activity_log + دالتاه)
--     * عمود submitted_by في maktaba_questions
--   الجزء الثاني: النسخ الاحتياطي السحابي لتقدم الطالب
--     * جدول maktaba_backups + دالتا maktaba_backup_save/load
--
-- ملاحظة: يُفترض أن ترحيلات 14 و15 ديسمبر السابقة مطبّقة أصلاً
-- (جداول maktaba_questions ودوال الصلاحيات maktaba_require_perm /
-- maktaba_resolve_actor موجودة)، لأن الجزء الأول يعتمد عليها.
-- ============================================================

-- ============================================================
-- الجزء الأول: مزايا الأدمن v1.8
-- (migration-2026-12-15-admin-plus.sql)
-- ============================================================

-- مكتبة الروّاد — مزايا الأدمن v1.8: أرقام حية، إشعارات مجدولة،
-- سؤال اليوم بالتقويم، سجل نشاط المشرفين، وبيانات مرسل السؤال.
-- يُطبَّق بعد ترحيلات 14 و15 ديسمبر. آمن لإعادة التشغيل.

create extension if not exists pgcrypto with schema extensions;

-- ---------- عدّادات التنزيل والبحث (أرقام حية) ----------
-- تطبيق الطالب يرسل حدثاً مجهولاً عند تنزيل ملف أو بحث في مادة؛
-- لا اسم ولا جهاز — عدّاد مجمّع فقط.
create table if not exists public.maktaba_counters (
    kind text not null check (kind in ('download','search')),
    key text not null,
    label text not null default '',
    subject text not null default '',
    count bigint not null default 0,
    last_at timestamptz not null default now(),
    primary key (kind, key)
);
alter table public.maktaba_counters enable row level security;
revoke all on public.maktaba_counters from anon, authenticated;

create or replace function public.maktaba_track_event(
    p_kind text, p_key text, p_label text, p_subject text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    if p_kind not in ('download','search') then return; end if;
    if p_key is null or length(trim(p_key)) = 0 then return; end if;
    insert into public.maktaba_counters (kind, key, label, subject, count)
    values (p_kind, left(trim(p_key), 200), left(coalesce(p_label,''), 300),
            left(coalesce(p_subject,''), 200), 1)
    on conflict (kind, key) do update
        set count = public.maktaba_counters.count + 1,
            label = case when excluded.label <> '' then excluded.label
                         else public.maktaba_counters.label end,
            subject = case when excluded.subject <> '' then excluded.subject
                           else public.maktaba_counters.subject end,
            last_at = now();
end;
$$;
grant execute on function public.maktaba_track_event(text, text, text, text)
    to anon, authenticated;

create or replace function public.maktaba_admin_top_events(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'stats');
    return jsonb_build_object(
        'downloads', coalesce((select jsonb_agg(row_to_json(t)) from (
            select key, label, subject, count from public.maktaba_counters
            where kind = 'download' order by count desc limit 10) t), '[]'::jsonb),
        'searches', coalesce((select jsonb_agg(row_to_json(t)) from (
            select key, label, subject, count from public.maktaba_counters
            where kind = 'search' order by count desc limit 10) t), '[]'::jsonb),
        'total_downloads', coalesce((select sum(count) from public.maktaba_counters
            where kind = 'download'), 0),
        'total_searches', coalesce((select sum(count) from public.maktaba_counters
            where kind = 'search'), 0));
end;
$$;
grant execute on function public.maktaba_admin_top_events(text)
    to anon, authenticated;

-- ---------- إشعارات مجدولة ----------
-- تُحفظ هنا بحالة pending. الإرسال الفعلي في وقتها يحتاج مهمة
-- مجدولة على الخادم (Edge Function + cron) — حتى تُفعَّل، يرسلها
-- الأدمن من التطبيق بزر «إرسال الآن» عند حلول وقتها، فتتغير
-- الحالة إلى sent. لا شيء يُدّعى مرسلاً قبل ذلك.
create table if not exists public.maktaba_scheduled_pushes (
    id uuid primary key default gen_random_uuid(),
    title text not null,
    body text not null default '',
    send_at timestamptz not null,
    status text not null default 'pending'
        check (status in ('pending','sent','cancelled')),
    created_by text not null default '',
    created_at timestamptz not null default now()
);
alter table public.maktaba_scheduled_pushes enable row level security;
revoke all on public.maktaba_scheduled_pushes from anon, authenticated;

create or replace function public.maktaba_admin_list_scheduled_pushes(p_code text)
returns setof public.maktaba_scheduled_pushes
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'announcements');
    return query select * from public.maktaba_scheduled_pushes
                 order by send_at asc;
end;
$$;

create or replace function public.maktaba_admin_upsert_scheduled_push(
    p_code text, p_id uuid, p_title text, p_body text, p_send_at timestamptz)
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
            (title, body, send_at, status, created_by)
        values (trim(p_title), coalesce(p_body,''), p_send_at, 'pending',
                coalesce(v_actor ->> 'name',''))
        returning id into v_id;
    else
        update public.maktaba_scheduled_pushes
           set title = trim(p_title), body = coalesce(p_body,''),
               send_at = p_send_at, status = 'pending'
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'scheduled push not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_set_scheduled_push_status(
    p_code text, p_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'announcements');
    if p_status not in ('pending','sent','cancelled') then
        raise exception 'invalid status';
    end if;
    update public.maktaba_scheduled_pushes set status = p_status where id = p_id;
    if not found then raise exception 'scheduled push not found'; end if;
end;
$$;

create or replace function public.maktaba_admin_delete_scheduled_push(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'announcements');
    delete from public.maktaba_scheduled_pushes where id = p_id;
end;
$$;

grant execute on function public.maktaba_admin_list_scheduled_pushes(text)
    to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_scheduled_push(
    text, uuid, text, text, timestamptz) to anon, authenticated;
grant execute on function public.maktaba_admin_set_scheduled_push_status(
    text, uuid, text) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_scheduled_push(text, uuid)
    to anon, authenticated;

-- ---------- سؤال اليوم بالتقويم ----------
create table if not exists public.maktaba_daily_schedule (
    day date primary key,
    question_id uuid not null references public.maktaba_questions(id)
        on delete cascade,
    created_at timestamptz not null default now()
);
alter table public.maktaba_daily_schedule enable row level security;
-- قراءة عامة حتى يقرأها تطبيق الطالب لاحقاً؛ الكتابة عبر RPC فقط.
drop policy if exists maktaba_daily_schedule_select
    on public.maktaba_daily_schedule;
create policy maktaba_daily_schedule_select on public.maktaba_daily_schedule
    for select to anon, authenticated using (true);
grant select on public.maktaba_daily_schedule to anon, authenticated;
revoke insert, update, delete on public.maktaba_daily_schedule
    from anon, authenticated;

create or replace function public.maktaba_admin_list_daily_schedule(p_code text)
returns setof public.maktaba_daily_schedule
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    return query select * from public.maktaba_daily_schedule
                 where day >= (now() at time zone 'Africa/Khartoum')::date - 7
                 order by day asc;
end;
$$;

create or replace function public.maktaba_admin_set_daily_schedule(
    p_code text, p_day date, p_question_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_question_id is null then
        delete from public.maktaba_daily_schedule where day = p_day;
    else
        insert into public.maktaba_daily_schedule (day, question_id)
        values (p_day, p_question_id)
        on conflict (day) do update set question_id = excluded.question_id;
    end if;
end;
$$;

grant execute on function public.maktaba_admin_list_daily_schedule(text)
    to anon, authenticated;
grant execute on function public.maktaba_admin_set_daily_schedule(text, date, uuid)
    to anon, authenticated;

-- ---------- سجل نشاط المالك والمشرفين ----------
create table if not exists public.maktaba_activity_log (
    id uuid primary key default gen_random_uuid(),
    actor_name text not null default '',
    role text not null default '',
    action text not null,
    detail text not null default '',
    created_at timestamptz not null default now()
);
create index if not exists maktaba_activity_log_created_idx
    on public.maktaba_activity_log (created_at desc);
alter table public.maktaba_activity_log enable row level security;
revoke all on public.maktaba_activity_log from anon, authenticated;

-- تطبيق الأدمن يناديها بعد كل عملية ناجحة؛ الخادم يعرف الفاعل من الرمز.
create or replace function public.maktaba_admin_log(
    p_code text, p_action text, p_detail text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_actor jsonb := public.maktaba_resolve_actor(p_code);
begin
    insert into public.maktaba_activity_log (actor_name, role, action, detail)
    values (coalesce(v_actor ->> 'name',''), coalesce(v_actor ->> 'role',''),
            left(coalesce(p_action,''), 200), left(coalesce(p_detail,''), 500));
end;
$$;
grant execute on function public.maktaba_admin_log(text, text, text)
    to anon, authenticated;

create or replace function public.maktaba_admin_list_activity(p_code text)
returns setof public.maktaba_activity_log
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'supervisors');
    return query select * from public.maktaba_activity_log
                 order by created_at desc limit 200;
end;
$$;
grant execute on function public.maktaba_admin_list_activity(text)
    to anon, authenticated;

-- ---------- مرسل سؤال المراجعة ----------
-- عمود اختياري: يظهر في بطاقة المراجعة إن أرسله تطبيق الطالب مستقبلاً.
alter table public.maktaba_questions
    add column if not exists submitted_by text not null default '';


-- ============================================================
-- الجزء الثاني: النسخ الاحتياطي السحابي لتقدم الطالب
-- (migration-2026-12-15-student-backups.sql)
-- ============================================================

-- مكتبة الروّاد — النسخ الاحتياطي السحابي لتقدم الطالب (Supabase)
-- يُطبَّق مرة واحدة في SQL Editor على مشروع maktaba. آمن لإعادة التشغيل.
--
-- النموذج: بلا حسابات طلاب. مفتاح النسخة بصمة SHA-256 يولّدها التطبيق
-- من معرّف الجهاز المجهول أو من رمز يختاره الطالب — الرمز نفسه لا يصل
-- الخادم أبداً. الجدول مغلق تماماً أمام أدوار العميل؛ الوصول فقط عبر
-- دالتين security-definer بمعرفة البصمة كاملة (64 حرفاً hex).
-- النسخة: تقدم وبطاقات وملاحظات وخطة ونقاط (JSON) — لا أسرار فيها.

create table if not exists public.maktaba_backups (
    key_hash text primary key
        check (key_hash ~ '^[0-9a-f]{64}$'),
    payload jsonb not null,
    updated_at timestamptz not null default now()
);

alter table public.maktaba_backups enable row level security;
revoke all on public.maktaba_backups from anon, authenticated;

-- حفظ/تحديث نسخة (سقف حجم ~2 ميغابايت حتى لا يُساء استخدام الجدول).
create or replace function public.maktaba_backup_save(
    p_key_hash text, p_payload jsonb)
returns timestamptz
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_at timestamptz;
begin
    if p_key_hash is null or p_key_hash !~ '^[0-9a-f]{64}$' then
        raise exception 'invalid backup key';
    end if;
    if p_payload is null or jsonb_typeof(p_payload) <> 'object'
       or octet_length(p_payload::text) > 2097152 then
        raise exception 'invalid backup payload';
    end if;
    insert into public.maktaba_backups (key_hash, payload, updated_at)
    values (p_key_hash, p_payload, now())
    on conflict (key_hash) do update
        set payload = excluded.payload, updated_at = now()
    returning updated_at into v_at;
    return v_at;
end;
$$;

-- استعادة نسخة ببصمتها؛ null إن لم توجد نسخة بهذا المفتاح.
create or replace function public.maktaba_backup_load(p_key_hash text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_row record;
begin
    if p_key_hash is null or p_key_hash !~ '^[0-9a-f]{64}$' then
        raise exception 'invalid backup key';
    end if;
    select payload, updated_at into v_row
      from public.maktaba_backups
     where key_hash = p_key_hash;
    if not found then
        return null;
    end if;
    return jsonb_build_object('payload', v_row.payload, 'updated_at', v_row.updated_at);
end;
$$;

grant execute on function public.maktaba_backup_save(text, jsonb)
    to anon, authenticated;
grant execute on function public.maktaba_backup_load(text)
    to anon, authenticated;
