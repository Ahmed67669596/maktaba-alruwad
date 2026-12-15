-- مكتبة الشهادة — الربط السحابي (Supabase)
-- يُطبَّق مرة واحدة على مشروع Supabase المخصص للمكتبة.
-- ملفات الكتب تبقى على Google Drive (روابط عامة)؛ هنا البيانات الوصفية فقط.

create extension if not exists pgcrypto with schema extensions;

-- ---------- الجداول ----------
create table if not exists public.maktaba_sections (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    stage text not null default '',
    sort int not null default 0,
    created_at timestamptz not null default now()
);

create table if not exists public.maktaba_books (
    id uuid primary key default gen_random_uuid(),
    title text not null,
    stage text not null default '',
    grade text not null default '',
    category text not null default '',
    drive_file_id text not null,
    size_bytes bigint not null default 0,
    section_id uuid references public.maktaba_sections(id) on delete set null,
    published bool not null default true,
    created_at timestamptz not null default now()
);

create table if not exists public.maktaba_questions (
    id uuid primary key default gen_random_uuid(),
    question text not null,
    options jsonb not null default '[]'::jsonb,
    correct_index int not null default -1,
    explanation text not null default '',
    subject text not null default '',
    grade text not null default '',
    status text not null default 'pending'
        check (status in ('pending','approved','rejected')),
    created_at timestamptz not null default now()
);

create table if not exists public.maktaba_admin (
    id int primary key check (id = 1),
    code_hash text not null
);

-- ---------- RLS: قراءة عامة محدودة، لا كتابة مباشرة ----------
alter table public.maktaba_sections  enable row level security;
alter table public.maktaba_books     enable row level security;
alter table public.maktaba_questions enable row level security;
alter table public.maktaba_admin     enable row level security;

drop policy if exists maktaba_sections_select  on public.maktaba_sections;
drop policy if exists maktaba_books_select     on public.maktaba_books;
drop policy if exists maktaba_questions_select on public.maktaba_questions;

create policy maktaba_sections_select on public.maktaba_sections
    for select to anon, authenticated using (true);

create policy maktaba_books_select on public.maktaba_books
    for select to anon, authenticated using (published = true);

create policy maktaba_questions_select on public.maktaba_questions
    for select to anon, authenticated using (status = 'approved');

-- maktaba_admin: لا سياسات إطلاقاً => لا وصول مباشر لأي دور عميل.

grant select on public.maktaba_sections  to anon, authenticated;
grant select on public.maktaba_books     to anon, authenticated;
grant select on public.maktaba_questions to anon, authenticated;
revoke all on public.maktaba_admin from anon, authenticated;

-- ---------- التحقق من رمز الأدمن ----------
create or replace function public.maktaba_check_code(p_code text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_hash text;
begin
    select code_hash into v_hash from public.maktaba_admin where id = 1;
    if v_hash is null then
        raise exception 'admin code not set yet';
    end if;
    if p_code is null or extensions.crypt(p_code, v_hash) <> v_hash then
        raise exception 'invalid admin code';
    end if;
end;
$$;
revoke all on function public.maktaba_check_code(text) from public, anon, authenticated;

-- ---------- تعيين/تغيير رمز الأدمن ----------
create or replace function public.maktaba_admin_set_code(p_old_code text, p_new_code text)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_hash text;
begin
    if p_new_code is null or length(p_new_code) < 8 then
        raise exception 'admin code must be at least 8 characters';
    end if;
    select code_hash into v_hash from public.maktaba_admin where id = 1;
    if v_hash is not null then
        -- رمز موجود: لا بد من الرمز القديم الصحيح.
        if p_old_code is null or extensions.crypt(p_old_code, v_hash) <> v_hash then
            raise exception 'invalid admin code';
        end if;
        update public.maktaba_admin
           set code_hash = extensions.crypt(p_new_code, extensions.gen_salt('bf'))
         where id = 1;
    else
        -- إعداد أول مرة: p_old_code قد يكون فارغاً.
        insert into public.maktaba_admin (id, code_hash)
        values (1, extensions.crypt(p_new_code, extensions.gen_salt('bf')));
    end if;
end;
$$;

-- ---------- الأقسام ----------
create or replace function public.maktaba_admin_upsert_section(
    p_code text, p_id uuid, p_name text, p_stage text, p_sort int)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
    delete from public.maktaba_sections where id = p_id;
end;
$$;

-- ---------- الكتب والمذكرات ----------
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
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
    return query select * from public.maktaba_books order by created_at desc;
end;
$$;

-- ---------- الأسئلة ----------
create or replace function public.maktaba_admin_list_questions(p_code text)
returns setof public.maktaba_questions
language plpgsql
security definer
set search_path = public, extensions
as $$
begin
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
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
    perform public.maktaba_check_code(p_code);
    delete from public.maktaba_questions where id = p_id;
end;
$$;

-- ---------- إرسال الطلاب (يصل معلّقاً دائماً) ----------
create or replace function public.maktaba_submit_question(
    p_question text, p_options jsonb, p_correct_index int,
    p_explanation text, p_subject text, p_grade text)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare v_id uuid;
begin
    if p_question is null or length(trim(p_question)) = 0 then
        raise exception 'question text required';
    end if;
    insert into public.maktaba_questions
        (question, options, correct_index, explanation, subject, grade, status)
    values (p_question, coalesce(p_options,'[]'::jsonb), coalesce(p_correct_index,-1),
            coalesce(p_explanation,''), coalesce(p_subject,''), coalesce(p_grade,''), 'pending')
    returning id into v_id;
    return v_id;
end;
$$;

-- ---------- صلاحيات تنفيذ الـ RPC ----------
grant execute on function public.maktaba_admin_set_code(text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_section(text, uuid, text, text, int) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_section(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_book(text, uuid, text, text, text, text, text, bigint, uuid, bool) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_book(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_admin_list_books(text) to anon, authenticated;
grant execute on function public.maktaba_admin_list_questions(text) to anon, authenticated;
grant execute on function public.maktaba_admin_set_question_status(text, uuid, text) to anon, authenticated;
grant execute on function public.maktaba_admin_upsert_question(text, uuid, text, jsonb, int, text, text, text, text) to anon, authenticated;
grant execute on function public.maktaba_admin_delete_question(text, uuid) to anon, authenticated;
grant execute on function public.maktaba_submit_question(text, jsonb, int, text, text, text) to anon, authenticated;
