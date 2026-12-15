-- مكتبة الروّاد — إحصائيات الاستخدام (Supabase)
-- يُطبَّق بعد migration-maktaba-cloud.sql و migration-2026-12-11-announcements.sql
-- على مشروع maktaba. آمن لإعادة التشغيل (idempotent).
--
-- الخصوصية: لا بيانات شخصية إطلاقاً. تطبيق الطالب يولّد معرّفاً عشوائياً
-- مجهولاً (UUID) يُحفظ على الجهاز فقط، ويرسل «نبضة» عند فتح التطبيق
-- (maktaba_ping) لتحديث آخر ظهور. لا اسم، لا رقم هاتف، لا موقع.
--
-- النموذج الأمني نفسه: الجدول مغلق تماماً أمام أدوار العميل (RLS مفعّل
-- وبدون أي سياسة قراءة/كتابة مباشرة)، الكتابة عبر RPC security-definer
-- محدودة (maktaba_ping)، وقراءة الإحصائيات للأدمن فقط عبر RPC تتحقق من
-- رمز الأدمن السحابي (maktaba_check_code من الترحيل الأول).

create extension if not exists pgcrypto with schema extensions;

-- ---------- جدول الأجهزة (مجهولة الهوية) ----------
create table if not exists public.maktaba_devices (
    device_id   text primary key,
    first_seen  timestamptz not null default now(),
    last_seen   timestamptz not null default now(),
    app_version text
);

create index if not exists maktaba_devices_last_seen_idx
    on public.maktaba_devices (last_seen desc);
create index if not exists maktaba_devices_first_seen_idx
    on public.maktaba_devices (first_seen desc);

-- ---------- RLS: لا وصول مباشر لأي دور عميل ----------
alter table public.maktaba_devices enable row level security;

-- لا سياسات select/insert/update/delete لـ anon/authenticated عمداً:
-- الوصول الوحيد عبر الدالتين أدناه (security definer).
revoke all on public.maktaba_devices from anon, authenticated;

-- ---------- نبضة فتح التطبيق (من تطبيق الطالب) ----------
-- تُنشئ صف الجهاز أول مرة، وتحدّث last_seen وإصدار التطبيق بعدها.
-- لا تعيد أي بيانات.
create or replace function public.maktaba_ping(
    p_device_id text, p_app_version text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    if p_device_id is null
       or length(trim(p_device_id)) < 8
       or length(trim(p_device_id)) > 64 then
        raise exception 'invalid device id';
    end if;
    insert into public.maktaba_devices (device_id, app_version)
    values (trim(p_device_id), left(coalesce(p_app_version, ''), 32))
    on conflict (device_id) do update
        set last_seen = now(),
            app_version = excluded.app_version;
end;
$$;

-- ---------- إحصائيات الاستخدام (للأدمن فقط) ----------
-- «اليوم» بتوقيت السودان (Africa/Khartoum) لا بتوقيت الخادم.
create or replace function public.maktaba_admin_stats(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_today date := (now() at time zone 'Africa/Khartoum')::date;
    v_result jsonb;
begin
    perform public.maktaba_check_code(p_code);
    select jsonb_build_object(
        'total_users',  count(*),
        'daily_users',  count(*) filter (
            where (last_seen at time zone 'Africa/Khartoum')::date = v_today),
        'weekly_users', count(*) filter (
            where last_seen >= now() - interval '7 days'),
        'new_today',    count(*) filter (
            where (first_seen at time zone 'Africa/Khartoum')::date = v_today)
    ) into v_result
    from public.maktaba_devices;
    return v_result;
end;
$$;

-- ---------- صلاحيات تنفيذ الـ RPC ----------
grant execute on function public.maktaba_ping(text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_stats(text) to anon, authenticated;
