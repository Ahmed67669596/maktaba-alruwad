-- مكتبة الروّاد — الاختبارات (مجموعات أسئلة) + المشرفون بصلاحيات (Supabase)
-- يُطبَّق بعد migration-maktaba-cloud.sql و
-- migration-2026-12-11-announcements.sql و migration-2026-12-13-stats.sql
-- على مشروع maktaba. آمن لإعادة التشغيل (idempotent): جداول
-- if not exists، سياسات تُحذف وتُعاد، دوال create or replace.
--
-- ما الجديد:
--  1) maktaba_quizzes + maktaba_quiz_questions: مجموعات اختبارات
--     (صف + مادة + عنوان) بأسئلتها، يديرها الأدمن/المشرف من التطبيق.
--  2) maktaba_supervisors: مشرفون برمز خاص لكل واحد وصلاحيات محددة
--     (content / quizzes / announcements / stats / supervisors).
--     رمز المشرف يُحفظ bcrypt فقط — لا يُحفظ ولا يظهر نصاً صريحاً أبداً.
--  2ب) maktaba_quiz_imports: قائمة انتظار استيراد روابط QuizBot
--     (رابط + صف + مادة + عنوان، حالة pending/done/failed)؛
--     استخراج الأسئلة يتم لاحقاً من القائمة، لا فورياً.
--  3) كل دوال الكتابة الإدارية القائمة تُستبدل بنسخ تقبل رمز المالك
--     (صلاحية كاملة) أو رمز مشرف نشط لديه الصلاحية المناسبة:
--       content       -> الكتب والأقسام
--       quizzes       -> الأسئلة السحابية + سؤال اليوم + الاختبارات
--       announcements -> الإعلانات/الإشعارات
--       stats         -> قراءة إحصائيات الاستخدام
--       supervisors   -> إدارة المشرفين (وإلا فهي للمالك فقط)
--     توقيعات الدوال القائمة كما هي (توافق خلفي)، ودالتا تطبيق الطالب
--     maktaba_submit_question و maktaba_ping لا تتغيران إطلاقاً.
--     تعيين/تغيير رمز المالك (maktaba_admin_set_code) يبقى للمالك فقط.
--
-- ملحوظة قراءة الطلاب للاختبارات: تطبيق الطالب يجلب maktaba_quizzes
-- كلها بما فيها المخفية (visible=false)، لأن المجموعة السحابية المخفية
-- تُستخدم أيضاً لإخفاء مجموعة مدمجة مطابقة لها في التطبيق. لذلك سياسة
-- قراءة المجموعات مفتوحة كلها، بينما أسئلة الاختبار لا تُقرأ إلا إذا
-- كانت مجموعتها ظاهرة — محتوى الاختبار المخفي لا يصل الطلاب.
--
-- النموذج الأمني نفسه: قراءة عامة محدودة عبر RLS، لا كتابة مباشرة
-- لأي دور عميل، وكل كتابة إدارية عبر RPC security-definer تتحقق من
-- الرمز على الخادم.

create extension if not exists pgcrypto with schema extensions;

-- ---------- الجداول ----------
create table if not exists public.maktaba_quizzes (
    id uuid primary key default gen_random_uuid(),
    grade text not null default '',
    subject text not null default '',
    title text not null,
    visible bool not null default true,
    sort int not null default 0,
    created_at timestamptz not null default now()
);

create table if not exists public.maktaba_quiz_questions (
    id uuid primary key default gen_random_uuid(),
    quiz_id uuid not null references public.maktaba_quizzes(id) on delete cascade,
    q text not null,
    options jsonb not null default '[]'::jsonb,
    correct int not null default 0,
    explanation text not null default '',
    sort int not null default 0,
    created_at timestamptz not null default now()
);

create index if not exists maktaba_quiz_questions_quiz_idx
    on public.maktaba_quiz_questions (quiz_id, sort, created_at);
create index if not exists maktaba_quizzes_grade_subject_idx
    on public.maktaba_quizzes (grade, subject, sort, created_at);

-- permissions: كائن jsonb بمفاتيح content/quizzes/announcements/
-- stats/supervisors وقيم bool (تُطبَّع عند الحفظ بدالة أدناه).
create table if not exists public.maktaba_supervisors (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    code_hash text not null,
    permissions jsonb not null default '{}'::jsonb,
    active bool not null default true,
    created_at timestamptz not null default now()
);

-- ---------- RLS: قراءة عامة محدودة، لا كتابة مباشرة ----------
alter table public.maktaba_quizzes        enable row level security;
alter table public.maktaba_quiz_questions enable row level security;
alter table public.maktaba_supervisors    enable row level security;

drop policy if exists maktaba_quizzes_select        on public.maktaba_quizzes;
drop policy if exists maktaba_quiz_questions_select on public.maktaba_quiz_questions;

-- كل المجموعات تُقرأ (حتى المخفية — انظر الملحوظة أعلاه: المخفية
-- تخفي المجموعة المدمجة المطابقة في تطبيق الطالب).
create policy maktaba_quizzes_select on public.maktaba_quizzes
    for select to anon, authenticated using (true);

-- أسئلة المجموعات الظاهرة فقط.
create policy maktaba_quiz_questions_select on public.maktaba_quiz_questions
    for select to anon, authenticated using (
        exists (select 1 from public.maktaba_quizzes z
                 where z.id = quiz_id and z.visible = true));

grant select on public.maktaba_quizzes        to anon, authenticated;
grant select on public.maktaba_quiz_questions to anon, authenticated;
revoke insert, update, delete on public.maktaba_quizzes        from anon, authenticated;
revoke insert, update, delete on public.maktaba_quiz_questions from anon, authenticated;

-- maktaba_supervisors: لا سياسات إطلاقاً => لا وصول مباشر لأي دور
-- عميل (الرموز المُجزّأة لا تغادر الخادم أبداً).
revoke all on public.maktaba_supervisors from anon, authenticated;

-- قائمة انتظار استيراد اختبارات QuizBot: الأدمن/المشرف يلصق الرابط
-- مع الصف والمادة والعنوان، والاستخراج الفعلي للأسئلة يتم لاحقاً
-- (بواسطة Muse من هذه القائمة) ثم تُنشأ المجموعة في maktaba_quizzes.
-- داخلية تماماً: لا وصول مباشر لأي دور عميل، ولا تصل الطلاب.
create table if not exists public.maktaba_quiz_imports (
    id uuid primary key default gen_random_uuid(),
    url text not null,
    grade text not null default '',
    subject text not null default '',
    title text not null default '',
    status text not null default 'pending'
        check (status in ('pending','done','failed')),
    created_at timestamptz not null default now()
);
alter table public.maktaba_quiz_imports enable row level security;
revoke all on public.maktaba_quiz_imports from anon, authenticated;

-- ---------- أدوات الصلاحيات الداخلية ----------
-- تطبيع الصلاحيات: يقبل كائناً {"content": true, ...} أو مصفوفة
-- ["content", ...] ويعيد دائماً كائناً بالمفاتيح الخمسة المعروفة فقط.
create or replace function public.maktaba_normalize_permissions(p_permissions jsonb)
returns jsonb
language plpgsql
immutable
as $$
declare
    v_keys text[] := array['content','quizzes','announcements','stats','supervisors'];
    v_key text;
    v_out jsonb := '{}'::jsonb;
begin
    foreach v_key in array v_keys loop
        v_out := v_out || jsonb_build_object(v_key,
            case
                when p_permissions is null then false
                when jsonb_typeof(p_permissions) = 'object'
                    then coalesce(p_permissions ->> v_key, '')
                         in ('true', 't', 'yes', '1')
                when jsonb_typeof(p_permissions) = 'array'
                    then p_permissions ? v_key
                else false
            end);
    end loop;
    return v_out;
end;
$$;
revoke all on function public.maktaba_normalize_permissions(jsonb)
    from public, anon, authenticated;

-- التعرف على صاحب الرمز: المالك أولاً، ثم المشرفون (نشطون وغير نشطين
-- للتمييز في رسالة الخطأ). يعيد jsonb:
--   {role: 'owner'|'supervisor', name, supervisor_id, permissions}
-- صلاحيات المالك كلها true. يرفع استثناء عند رمز خاطئ/مشرف موقوف.
create or replace function public.maktaba_resolve_actor(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_owner_hash text;
    v_sup record;
begin
    if p_code is null or length(p_code) = 0 then
        raise exception 'invalid admin code';
    end if;
    select code_hash into v_owner_hash from public.maktaba_admin where id = 1;
    if v_owner_hash is not null
       and extensions.crypt(p_code, v_owner_hash) = v_owner_hash then
        return jsonb_build_object(
            'role', 'owner',
            'name', 'المالك',
            'supervisor_id', null,
            'permissions', public.maktaba_normalize_permissions(
                '["content","quizzes","announcements","stats","supervisors"]'::jsonb));
    end if;
    for v_sup in
        select id, name, code_hash, permissions, active
          from public.maktaba_supervisors order by created_at
    loop
        if extensions.crypt(p_code, v_sup.code_hash) = v_sup.code_hash then
            if not v_sup.active then
                raise exception 'supervisor inactive';
            end if;
            return jsonb_build_object(
                'role', 'supervisor',
                'name', v_sup.name,
                'supervisor_id', v_sup.id,
                'permissions', public.maktaba_normalize_permissions(v_sup.permissions));
        end if;
    end loop;
    if v_owner_hash is null then
        raise exception 'admin code not set yet';
    end if;
    raise exception 'invalid admin code';
end;
$$;
revoke all on function public.maktaba_resolve_actor(text)
    from public, anon, authenticated;

-- التحقق من رمز + صلاحية محددة. يعيد بيانات صاحب الرمز (actor).
create or replace function public.maktaba_require_perm(p_code text, p_perm text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_actor jsonb := public.maktaba_resolve_actor(p_code);
begin
    if p_perm is not null
       and coalesce((v_actor -> 'permissions' ->> p_perm)::bool, false) is not true then
        raise exception 'permission denied: %', p_perm;
    end if;
    return v_actor;
end;
$$;
revoke all on function public.maktaba_require_perm(text, text)
    from public, anon, authenticated;

-- من أنا؟ — يستخدمها تطبيق الأدمن عند تسجيل الدخول ليعرف الدور
-- والصلاحيات فيُظهر الأقسام المسموحة فقط.
create or replace function public.maktaba_whoami(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    return public.maktaba_resolve_actor(p_code);
end;
$$;

-- ---------- الاختبارات: مجموعات وأسئلة (صلاحية quizzes) ----------
-- كل المجموعات بما فيها المخفية (للإدارة؛ الطلاب يقرؤون عبر RLS).
create or replace function public.maktaba_admin_list_quizzes(p_code text)
returns setof public.maktaba_quizzes
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    return query select * from public.maktaba_quizzes
                 order by grade, subject, sort, created_at;
end;
$$;

create or replace function public.maktaba_admin_upsert_quiz(
    p_code text, p_id uuid, p_grade text, p_subject text,
    p_title text, p_visible bool, p_sort int)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_title is null or length(trim(p_title)) = 0 then
        raise exception 'quiz title required';
    end if;
    if p_id is null then
        insert into public.maktaba_quizzes (grade, subject, title, visible, sort)
        values (coalesce(trim(p_grade), ''), coalesce(trim(p_subject), ''),
                trim(p_title), coalesce(p_visible, true), coalesce(p_sort, 0))
        returning id into v_id;
    else
        update public.maktaba_quizzes
           set grade = coalesce(trim(p_grade), ''),
               subject = coalesce(trim(p_subject), ''),
               title = trim(p_title),
               visible = coalesce(p_visible, true),
               sort = coalesce(p_sort, 0)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'quiz not found'; end if;
    end if;
    return v_id;
end;
$$;

-- حذف المجموعة يحذف أسئلتها معها (on delete cascade).
create or replace function public.maktaba_admin_delete_quiz(p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    delete from public.maktaba_quizzes where id = p_id;
end;
$$;

-- أسئلة مجموعة واحدة، أو كل الأسئلة إذا كان p_quiz_id فارغاً
-- (تطبيق الأدمن يجلب الكل مرة واحدة لعرض الأعداد والتجميع).
create or replace function public.maktaba_admin_list_quiz_questions(
    p_code text, p_quiz_id uuid)
returns setof public.maktaba_quiz_questions
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    return query select * from public.maktaba_quiz_questions
                 where p_quiz_id is null or quiz_id = p_quiz_id
                 order by sort, created_at;
end;
$$;

create or replace function public.maktaba_admin_upsert_quiz_question(
    p_code text, p_id uuid, p_quiz_id uuid, p_q text, p_options jsonb,
    p_correct int, p_explanation text, p_sort int)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_q is null or length(trim(p_q)) = 0 then
        raise exception 'question text required';
    end if;
    if p_options is null or jsonb_typeof(p_options) <> 'array'
       or jsonb_array_length(p_options) < 2
       or jsonb_array_length(p_options) > 4 then
        raise exception 'options must be 2 to 4';
    end if;
    if p_correct is null or p_correct < 0
       or p_correct >= jsonb_array_length(p_options) then
        raise exception 'correct index out of range';
    end if;
    if p_id is null then
        insert into public.maktaba_quiz_questions
            (quiz_id, q, options, correct, explanation, sort)
        values (p_quiz_id, trim(p_q), p_options, p_correct,
                coalesce(p_explanation, ''), coalesce(p_sort, 0))
        returning id into v_id;
    else
        update public.maktaba_quiz_questions
           set quiz_id = p_quiz_id, q = trim(p_q), options = p_options,
               correct = p_correct, explanation = coalesce(p_explanation, ''),
               sort = coalesce(p_sort, 0)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'quiz question not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_quiz_question(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    delete from public.maktaba_quiz_questions where id = p_id;
end;
$$;

-- ---------- استيراد من رابط QuizBot (قائمة انتظار، صلاحية quizzes) ----------
create or replace function public.maktaba_admin_add_quiz_import(
    p_code text, p_url text, p_grade text, p_subject text, p_title text)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_url is null or length(trim(p_url)) = 0
       or trim(p_url) !~* '^https?://' then
        raise exception 'import url must be an http(s) link';
    end if;
    insert into public.maktaba_quiz_imports (url, grade, subject, title, status)
    values (trim(p_url), coalesce(trim(p_grade), ''),
            coalesce(trim(p_subject), ''), coalesce(trim(p_title), ''), 'pending')
    returning id into v_id;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_list_quiz_imports(p_code text)
returns setof public.maktaba_quiz_imports
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    return query select * from public.maktaba_quiz_imports
                 order by created_at desc;
end;
$$;

create or replace function public.maktaba_admin_delete_quiz_import(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    delete from public.maktaba_quiz_imports where id = p_id;
end;
$$;

-- تحديث حالة طلب الاستيراد بعد استخراج الأسئلة (pending/done/failed).
create or replace function public.maktaba_admin_set_quiz_import_status(
    p_code text, p_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_status not in ('pending','done','failed') then
        raise exception 'invalid status';
    end if;
    update public.maktaba_quiz_imports set status = p_status where id = p_id;
    if not found then raise exception 'quiz import not found'; end if;
end;
$$;

-- ---------- المشرفون (المالك، أو مشرف بصلاحية supervisors) ----------
-- القائمة بلا code_hash إطلاقاً.
create or replace function public.maktaba_admin_list_supervisors(p_code text)
returns table (id uuid, name text, permissions jsonb,
               active bool, created_at timestamptz)
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'supervisors');
    return query
        select s.id, s.name,
               public.maktaba_normalize_permissions(s.permissions),
               s.active, s.created_at
          from public.maktaba_supervisors s
         order by s.created_at;
end;
$$;

-- إضافة مشرف (p_id فارغ، p_new_code مطلوب 8+ أحرف) أو تعديله
-- (p_new_code فارغ = الإبقاء على رمزه الحالي). الرمز يُجزّأ bcrypt
-- على الخادم ولا يُحفظ نصاً صريحاً. لا يجوز أن يطابق رمزَ المالك
-- ولا رمزَ مشرف آخر (حتى يُعرف صاحب كل رمز بلا لبس).
create or replace function public.maktaba_admin_upsert_supervisor(
    p_code text, p_id uuid, p_name text, p_new_code text,
    p_permissions jsonb, p_active bool)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_actor jsonb := public.maktaba_require_perm(p_code, 'supervisors');
    v_id uuid;
    v_owner_hash text;
    v_other record;
    v_perms jsonb := public.maktaba_normalize_permissions(p_permissions);
begin
    if p_name is null or length(trim(p_name)) = 0 then
        raise exception 'supervisor name required';
    end if;
    -- حماية ذاتية: المشرف لا يسحب من نفسه صلاحية إدارة المشرفين
    -- ولا يوقف نفسه (المالك وحده يفعل ذلك به).
    if v_actor ->> 'role' = 'supervisor'
       and p_id is not null
       and (v_actor ->> 'supervisor_id')::uuid = p_id
       and (coalesce((v_perms ->> 'supervisors')::bool, false) is not true
            or coalesce(p_active, true) is not true) then
        raise exception 'cannot remove own supervisor access';
    end if;
    if p_new_code is not null and length(p_new_code) > 0 then
        if length(p_new_code) < 8 then
            raise exception 'supervisor code must be at least 8 characters';
        end if;
        select code_hash into v_owner_hash from public.maktaba_admin where id = 1;
        if v_owner_hash is not null
           and extensions.crypt(p_new_code, v_owner_hash) = v_owner_hash then
            raise exception 'supervisor code must differ from owner code';
        end if;
        for v_other in
            select id, code_hash from public.maktaba_supervisors
             where p_id is null or id <> p_id
        loop
            if extensions.crypt(p_new_code, v_other.code_hash) = v_other.code_hash then
                raise exception 'supervisor code already in use';
            end if;
        end loop;
    end if;
    if p_id is null then
        if p_new_code is null or length(p_new_code) = 0 then
            raise exception 'supervisor code must be at least 8 characters';
        end if;
        insert into public.maktaba_supervisors (name, code_hash, permissions, active)
        values (trim(p_name),
                extensions.crypt(p_new_code, extensions.gen_salt('bf')),
                v_perms, coalesce(p_active, true))
        returning id into v_id;
    else
        update public.maktaba_supervisors
           set name = trim(p_name),
               permissions = v_perms,
               active = coalesce(p_active, true),
               code_hash = case
                   when p_new_code is not null and length(p_new_code) > 0
                   then extensions.crypt(p_new_code, extensions.gen_salt('bf'))
                   else code_hash end
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'supervisor not found'; end if;
    end if;
    return v_id;
end;
$$;

-- تفعيل/إيقاف مشرف (الموقوف لا يستطيع الدخول برمزه إطلاقاً).
create or replace function public.maktaba_admin_set_supervisor_active(
    p_code text, p_id uuid, p_active bool)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_actor jsonb := public.maktaba_require_perm(p_code, 'supervisors');
begin
    if v_actor ->> 'role' = 'supervisor'
       and (v_actor ->> 'supervisor_id')::uuid = p_id
       and coalesce(p_active, true) is not true then
        raise exception 'cannot remove own supervisor access';
    end if;
    update public.maktaba_supervisors
       set active = coalesce(p_active, true) where id = p_id;
    if not found then raise exception 'supervisor not found'; end if;
end;
$$;

create or replace function public.maktaba_admin_delete_supervisor(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_actor jsonb := public.maktaba_require_perm(p_code, 'supervisors');
begin
    if v_actor ->> 'role' = 'supervisor'
       and (v_actor ->> 'supervisor_id')::uuid = p_id then
        raise exception 'cannot remove own supervisor access';
    end if;
    delete from public.maktaba_supervisors where id = p_id;
end;
$$;

-- =====================================================================
-- الدوال القائمة: نفس التوقيعات والمنطق، لكن التحقق صار
-- maktaba_require_perm بالصلاحية المناسبة بدل maktaba_check_code
-- (رمز المالك يمر دائماً بكل الصلاحيات).
-- =====================================================================

-- ---------- الأقسام والكتب (content) ----------
create or replace function public.maktaba_admin_upsert_section(
    p_code text, p_id uuid, p_name text, p_stage text, p_sort int)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'content');
    if p_id is null then
        insert into public.maktaba_sections (name, stage, sort)
        values (p_name, coalesce(p_stage,''), coalesce(p_sort,0))
        returning id into v_id;
    else
        update public.maktaba_sections
           set name = p_name, stage = coalesce(p_stage,''), sort = coalesce(p_sort,0)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'section not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_section(p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    delete from public.maktaba_sections where id = p_id;
end;
$$;

create or replace function public.maktaba_admin_upsert_book(
    p_code text, p_id uuid, p_title text, p_stage text, p_grade text,
    p_category text, p_drive_file_id text, p_size_bytes bigint,
    p_section_id uuid, p_published bool)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'content');
    if p_id is null then
        insert into public.maktaba_books
            (title, stage, grade, category, drive_file_id, size_bytes, section_id, published)
        values (p_title, coalesce(p_stage,''), coalesce(p_grade,''), coalesce(p_category,''),
                p_drive_file_id, coalesce(p_size_bytes,0), p_section_id, coalesce(p_published,true))
        returning id into v_id;
    else
        update public.maktaba_books
           set title = p_title, stage = coalesce(p_stage,''), grade = coalesce(p_grade,''),
               category = coalesce(p_category,''), drive_file_id = p_drive_file_id,
               size_bytes = coalesce(p_size_bytes,0), section_id = p_section_id,
               published = coalesce(p_published,true)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'book not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_book(p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    delete from public.maktaba_books where id = p_id;
end;
$$;

create or replace function public.maktaba_admin_list_books(p_code text)
returns setof public.maktaba_books
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    return query select * from public.maktaba_books order by created_at desc;
end;
$$;

-- ---------- الأسئلة السحابية وسؤال اليوم (quizzes) ----------
create or replace function public.maktaba_admin_list_questions(p_code text)
returns setof public.maktaba_questions
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    return query select * from public.maktaba_questions order by created_at desc;
end;
$$;

create or replace function public.maktaba_admin_set_question_status(
    p_code text, p_id uuid, p_status text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if p_status not in ('pending','approved','rejected') then
        raise exception 'invalid status';
    end if;
    update public.maktaba_questions set status = p_status where id = p_id;
    if not found then raise exception 'question not found'; end if;
end;
$$;

create or replace function public.maktaba_admin_upsert_question(
    p_code text, p_id uuid, p_question text, p_options jsonb,
    p_correct_index int, p_explanation text, p_subject text, p_grade text, p_status text)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    if coalesce(p_status,'pending') not in ('pending','approved','rejected') then
        raise exception 'invalid status';
    end if;
    if p_id is null then
        insert into public.maktaba_questions
            (question, options, correct_index, explanation, subject, grade, status)
        values (p_question, coalesce(p_options,'[]'::jsonb), coalesce(p_correct_index,-1),
                coalesce(p_explanation,''), coalesce(p_subject,''), coalesce(p_grade,''),
                coalesce(p_status,'pending'))
        returning id into v_id;
    else
        update public.maktaba_questions
           set question = p_question, options = coalesce(p_options,'[]'::jsonb),
               correct_index = coalesce(p_correct_index,-1),
               explanation = coalesce(p_explanation,''), subject = coalesce(p_subject,''),
               grade = coalesce(p_grade,''), status = coalesce(p_status,'pending')
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'question not found'; end if;
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_question(p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
    delete from public.maktaba_questions where id = p_id;
end;
$$;

-- تثبيت سؤال اليوم إعدادٌ يخص الأسئلة، فهو بصلاحية quizzes.
-- (لو لم يكن ترحيل الإعلانات مطبقاً بعد فجدول maktaba_settings غير
-- موجود وستفشل هذه الدالة عند الاستدعاء فقط — طبّق الترحيلات بالترتيب.)
create or replace function public.maktaba_admin_set_setting(
    p_code text, p_key text, p_value text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'quizzes');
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

-- ---------- الإعلانات/الإشعارات (announcements) ----------
-- ملحوظة: دالة maktaba-push تتحقق من الرمز عبر
-- maktaba_admin_list_announcements، فيعمل الإشعار الفوري للمشرف
-- صاحب صلاحية announcements أيضاً.
create or replace function public.maktaba_admin_upsert_announcement(
    p_code text, p_id uuid, p_title text, p_body text, p_active bool)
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
    perform public.maktaba_require_perm(p_code, 'announcements');
    delete from public.maktaba_announcements where id = p_id;
end;
$$;

create or replace function public.maktaba_admin_list_announcements(p_code text)
returns setof public.maktaba_announcements
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'announcements');
    return query select * from public.maktaba_announcements
                 order by created_at desc;
end;
$$;

-- ---------- إحصائيات الاستخدام (stats) ----------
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
    perform public.maktaba_require_perm(p_code, 'stats');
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
grant execute on function public.maktaba_whoami(text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_quizzes(text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_quiz(text, uuid, text, text, text, bool, int) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_quiz(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_list_quiz_questions(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_quiz_question(text, uuid, uuid, text, jsonb, int, text, int) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_quiz_question(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_add_quiz_import(text, text, text, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_quiz_imports(text) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_quiz_import(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_set_quiz_import_status(text, uuid, text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_supervisors(text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_supervisor(text, uuid, text, text, jsonb, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_set_supervisor_active(text, uuid, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_supervisor(text, uuid) to anon, authenticated;
-- القائمة (أُعيد منحها احتياطاً — نفس التوقيعات):
grant execute on function public.maktaba_admin_upsert_section(text, uuid, text, text, int) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_section(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_book(text, uuid, text, text, text, text, text, bigint, uuid, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_book(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_list_books(text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_questions(text) to anon, authenticated;
grant execute on function public.maktaba_admin_set_question_status(text, uuid, text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_question(text, uuid, text, jsonb, int, text, text, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_question(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_set_setting(text, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_announcement(text, uuid, text, text, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_announcement(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_list_announcements(text) to anon, authenticated;
grant execute on function public.maktaba_admin_stats(text) to anon, authenticated;
