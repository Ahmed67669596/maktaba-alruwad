-- مكتبة الشهادة — إعلانات الأدمن + تثبيت سؤال اليوم (Supabase)
-- يُطبَّق بعد migration-maktaba-cloud.sql على مشروع maktaba.
-- آمن لإعادة التشغيل (idempotent): جداول if not exists، سياسات تُحذف
-- وتُعاد، دوال create or replace.
--
-- النموذج الأمني نفسه: قراءة عامة محدودة عبر RLS، لا كتابة مباشرة
-- لأي دور عميل، وكل كتابة إدارية عبر RPC security-definer تتحقق من
-- رمز الأدمن (maktaba_check_code من الترحيل الأول).

create extension if not exists pgcrypto with schema extensions;

-- ---------- الجداول ----------
create table if not exists public.maktaba_announcements (
    id uuid primary key default gen_random_uuid(),
    title text not null,
    body text not null default '',
    active bool not null default true,
    created_at timestamptz not null default now()
);

-- إعدادات عامة مفتاح/قيمة — حالياً: daily_question_id (معرّف سؤال معتمد
-- مثبّت كسؤال اليوم؛ غياب الصف أو قيمة فارغة = التناوب اليومي التلقائي).
create table if not exists public.maktaba_settings (
    key text primary key,
    value text
);

-- ---------- RLS: قراءة عامة محدودة، لا كتابة مباشرة ----------
alter table public.maktaba_announcements enable row level security;
alter table public.maktaba_settings      enable row level security;

drop policy if exists maktaba_announcements_select on public.maktaba_announcements;
drop policy if exists maktaba_settings_select      on public.maktaba_settings;

-- الطلاب يرون الإعلانات الفعّالة فقط؛ غير الفعّالة لا تصلهم إطلاقاً.
create policy maktaba_announcements_select on public.maktaba_announcements
    for select to anon, authenticated using (active = true);

create policy maktaba_settings_select on public.maktaba_settings
    for select to anon, authenticated using (true);

grant select on public.maktaba_announcements to anon, authenticated;
grant select on public.maktaba_settings      to anon, authenticated;
revoke insert, update, delete on public.maktaba_announcements from anon, authenticated;
revoke insert, update, delete on public.maktaba_settings      from anon, authenticated;

-- ---------- إعلانات الأدمن ----------
-- إنشاء/تعديل إعلان (يشمل تفعيل/إيقاف عبر p_active).
create or replace function public.maktaba_admin_upsert_announcement(
    p_code text, p_id uuid, p_title text, p_body text, p_active bool)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_check_code(p_code);
    if p_title is null or length(trim(p_title)) = 0 then
        raise exception 'announcement title required';
    end if;
    if p_id is null then
        insert into public.maktaba_announcements (title, body, active)
        values (trim(p_title), coalesce(p_body, ''), coalesce(p_active, true))
        returning id into v_id;
    else
        update public.maktaba_announcements
           set title = trim(p_title), body = coalesce(p_body, ''),
               active = coalesce(p_active, true)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'announcement not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_announcement(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_check_code(p_code);
    delete from public.maktaba_announcements where id = p_id;
end;
$$;

-- كل الإعلانات بما فيها غير الفعّالة (للأدمن فقط — RLS يخفيها عن الطلاب).
create or replace function public.maktaba_admin_list_announcements(p_code text)
returns setof public.maktaba_announcements
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_check_code(p_code);
    return query select * from public.maktaba_announcements
                 order by created_at desc;
end;
$$;

-- ---------- إعدادات (تثبيت سؤال اليوم) ----------
-- p_value فارغ/NULL = حذف الإعداد (إلغاء التثبيت والرجوع للتناوب اليومي).
create or replace function public.maktaba_admin_set_setting(
    p_code text, p_key text, p_value text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_check_code(p_code);
    if p_key is null or length(trim(p_key)) = 0 then
        raise exception 'setting key required';
    end if;
    if p_value is null or length(trim(p_value)) = 0 then
        delete from public.maktaba_settings where key = trim(p_key);
    else
        insert into public.maktaba_settings (key, value)
        values (trim(p_key), trim(p_value))
        on conflict (key) do update set value = excluded.value;
    end if;
end;
$$;

-- ---------- صلاحيات تنفيذ الـ RPC ----------
grant execute on function public.maktaba_admin_upsert_announcement(text, uuid, text, text, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_announcement(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_list_announcements(text) to anon, authenticated;
grant execute on function public.maktaba_admin_set_setting(text, text, text) to anon, authenticated;
