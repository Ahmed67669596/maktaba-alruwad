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
