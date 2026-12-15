-- مكتبة الروّاد — استيراد محتوى من تليجرام + إدارة المواد والحصص
-- يُطبَّق مرة واحدة في Supabase SQL Editor (بعد ترحيل 14 ديسمبر
-- quizzes-supervisors الذي أنشأ maktaba_require_perm). آمن لإعادة التشغيل.
--
-- الفكرة: الأدمن يلصق رابط رسالة تليجرام (t.me/...) في تطبيق الأدمن
-- فيدخل قائمة انتظار maktaba_content_imports بحالة pending. الاستخراج
-- نفسه يتم لاحقاً (تنزيل من تليجرام ← رفع Google Drive ← إدخال في
-- maktaba_books) ثم تُعلَّم الحالة done — عندها يظهر المحتوى تلقائياً
-- في تطبيق الطالب عبر الدمج السحابي. لا شيء يظهر قبل اكتمال الاستيراد.

-- ---------- أعمدة جديدة على الكتب: المادة/النوع/الوسائط ----------
alter table public.maktaba_books
    add column if not exists subject text not null default '';
alter table public.maktaba_books
    add column if not exists material_type text not null default '';
alter table public.maktaba_books
    add column if not exists mime_type text not null default '';

-- ---------- قائمة انتظار استيراد المحتوى من تليجرام ----------
create table if not exists public.maktaba_content_imports (
    id uuid primary key default gen_random_uuid(),
    url text not null,
    stage text not null default '',
    grade text not null default '',
    subject text not null default '',
    category text not null default '',
    title text not null default '',
    status text not null default 'pending'
        check (status in ('pending','done','failed')),
    note text not null default '',
    created_at timestamptz not null default now()
);

-- ---------- المواد لكل صف (إضافة/إعادة تسمية/إخفاء) ----------
-- renamed_from: الاسم القديم للمادة المدمجة في التطبيق حتى يعيد
-- تطبيق الطالب تسميتها؛ visible=false يخفي المادة وملفاتها عن الطلاب.
create table if not exists public.maktaba_subjects (
    id uuid primary key default gen_random_uuid(),
    stage text not null default '',
    grade text not null default '',
    name text not null,
    renamed_from text not null default '',
    visible bool not null default true,
    sort int not null default 0,
    created_at timestamptz not null default now()
);

-- ---------- RLS ----------
alter table public.maktaba_content_imports enable row level security;
alter table public.maktaba_subjects        enable row level security;

-- قائمة الاستيراد داخلية تماماً: لا وصول مباشر لأي دور عميل.
revoke all on public.maktaba_content_imports from anon, authenticated;

-- المواد: قراءة عامة لكل الصفوف بما فيها المخفية، حتى يعرف تطبيق
-- الطالب ما يجب إخفاؤه/إعادة تسميته من المدمج. لا كتابة مباشرة.
drop policy if exists maktaba_subjects_select on public.maktaba_subjects;
create policy maktaba_subjects_select on public.maktaba_subjects
    for select to anon, authenticated using (true);
grant select on public.maktaba_subjects to anon, authenticated;
revoke insert, update, delete on public.maktaba_subjects from anon, authenticated;

-- ---------- RPCs: استيراد المحتوى (صلاحية content) ----------
create or replace function public.maktaba_admin_add_content_import(
    p_code text, p_url text, p_stage text, p_grade text,
    p_subject text, p_category text, p_title text)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'content');
    if p_url is null or trim(p_url) !~* '^https?://(t\.me|telegram\.me)/' then
        raise exception 'import url must be a telegram link';
    end if;
    insert into public.maktaba_content_imports
        (url, stage, grade, subject, category, title, status)
    values (trim(p_url), coalesce(trim(p_stage), ''),
            coalesce(trim(p_grade), ''), coalesce(trim(p_subject), ''),
            coalesce(trim(p_category), ''), coalesce(trim(p_title), ''),
            'pending')
    returning id into v_id;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_list_content_imports(p_code text)
returns setof public.maktaba_content_imports
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    return query select * from public.maktaba_content_imports
                 order by created_at desc;
end;
$$;

create or replace function public.maktaba_admin_delete_content_import(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    delete from public.maktaba_content_imports where id = p_id;
end;
$$;

-- تحديث حالة طلب الاستيراد بعد تنزيله من تليجرام ورفعه لدرايف
-- وإدخاله في maktaba_books (pending/done/failed) مع ملاحظة اختيارية.
create or replace function public.maktaba_admin_set_content_import_status(
    p_code text, p_id uuid, p_status text, p_note text default '')
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    if p_status not in ('pending','done','failed') then
        raise exception 'invalid status';
    end if;
    update public.maktaba_content_imports
       set status = p_status, note = coalesce(p_note, '')
     where id = p_id;
    if not found then raise exception 'content import not found'; end if;
end;
$$;

-- ---------- RPCs: المواد (صلاحية content) ----------
create or replace function public.maktaba_admin_list_subjects(p_code text)
returns setof public.maktaba_subjects
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    return query select * from public.maktaba_subjects
                 order by stage, grade, sort, created_at;
end;
$$;

create or replace function public.maktaba_admin_upsert_subject(
    p_code text, p_id uuid, p_stage text, p_grade text, p_name text,
    p_renamed_from text, p_visible bool, p_sort int)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_require_perm(p_code, 'content');
    if p_name is null or length(trim(p_name)) = 0 then
        raise exception 'subject name required';
    end if;
    if p_id is null then
        insert into public.maktaba_subjects
            (stage, grade, name, renamed_from, visible, sort)
        values (coalesce(trim(p_stage), ''), coalesce(trim(p_grade), ''),
                trim(p_name), coalesce(trim(p_renamed_from), ''),
                coalesce(p_visible, true), coalesce(p_sort, 0))
        returning id into v_id;
    else
        update public.maktaba_subjects
           set stage = coalesce(trim(p_stage), ''),
               grade = coalesce(trim(p_grade), ''),
               name = trim(p_name),
               renamed_from = coalesce(trim(p_renamed_from), ''),
               visible = coalesce(p_visible, true),
               sort = coalesce(p_sort, 0)
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'subject not found'; end if;
    end if;
    -- إعادة تسمية تنعكس على كتب السحابة لنفس الصف والمادة القديمة.
    if coalesce(trim(p_renamed_from), '') <> ''
       and trim(p_renamed_from) <> trim(p_name) then
        update public.maktaba_books
           set subject = trim(p_name)
         where grade = coalesce(trim(p_grade), '')
           and subject = trim(p_renamed_from);
    end if;
    return v_id;
end;
$$;

create or replace function public.maktaba_admin_delete_subject(
    p_code text, p_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_require_perm(p_code, 'content');
    delete from public.maktaba_subjects where id = p_id;
end;
$$;

-- ---------- توسيع إضافة/تعديل كتاب بالمادة والنوع والوسائط ----------
-- نفس الاسم مع وسائط إضافية لها قيم افتراضية: تطبيق الأدمن القديم
-- (الذي لا يرسلها) يستمر في العمل، والجديد يرسلها. نحذف التوقيع
-- القديم أولاً حتى لا يبقى غموض عند PostgREST.
drop function if exists public.maktaba_admin_upsert_book(
    text, uuid, text, text, text, text, text, bigint, uuid, bool);
create or replace function public.maktaba_admin_upsert_book(
    p_code text, p_id uuid, p_title text, p_stage text, p_grade text,
    p_category text, p_drive_file_id text, p_size_bytes bigint,
    p_section_id uuid, p_published bool,
    p_subject text default '', p_material_type text default '',
    p_mime_type text default '')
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
            (title, stage, grade, category, drive_file_id, size_bytes,
             section_id, published, subject, material_type, mime_type)
        values (p_title, coalesce(p_stage,''), coalesce(p_grade,''),
                coalesce(p_category,''), p_drive_file_id,
                coalesce(p_size_bytes,0), p_section_id,
                coalesce(p_published,true), coalesce(p_subject,''),
                coalesce(p_material_type,''), coalesce(p_mime_type,''))
        returning id into v_id;
    else
        update public.maktaba_books
           set title = p_title, stage = coalesce(p_stage,''),
               grade = coalesce(p_grade,''),
               category = coalesce(p_category,''),
               drive_file_id = p_drive_file_id,
               size_bytes = coalesce(p_size_bytes,0),
               section_id = p_section_id,
               published = coalesce(p_published,true),
               subject = coalesce(p_subject,''),
               material_type = coalesce(p_material_type,''),
               mime_type = coalesce(p_mime_type,'')
         where id = p_id
        returning id into v_id;
        if v_id is null then raise exception 'book not found'; end if;
    end if;
    return v_id;
end;
$$;

-- ---------- منح التنفيذ ----------
grant execute on function public.maktaba_admin_add_content_import(
    text, text, text, text, text, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_content_imports(text)
    to anon, authenticated;
grant execute on function public.maktaba_admin_delete_content_import(text, uuid)
    to anon, authenticated;
grant execute on function public.maktaba_admin_set_content_import_status(
    text, uuid, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_subjects(text)
    to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_subject(
    text, uuid, text, text, text, text, bool, int) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_subject(text, uuid)
    to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_book(
    text, uuid, text, text, text, text, text, bigint, uuid, bool,
    text, text, text) to anon, authenticated;
