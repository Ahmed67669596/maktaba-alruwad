# Build notes — maktaba-admin manual pipeline

Same manual aapt2/kotlinc/d8 pipeline as the student app (see
`../../maktaba-app/tools/BUILD-NOTES.md` for the shared history and
toolchain audit trail; admin entries were appended there through
v1.5). SDK/Kotlin referenced read-only from `../../maktaba-app/tools`;
`tools/deps` is a symlink to the student deps, so
`tools/prepare_inputs.py` DROP list excludes student-only artifacts
(FCM/Firebase set, and since 2026-12-14 the media3/ExoPlayer set).
Same persistent `debug.keystore` (cert SHA-256 e4f45c93…88b127) —
every build installs over the previous one.
Build: `bash tools/build_apk.sh` (needs JDK 17 at
`/usr/lib/jvm/java-17-openjdk-amd64`; Temurin 17 tarball reinstall
if the VM was replaced and java is missing).

## 2026-12-14: quizzes + supervisors + QuizBot import queue (admin v1.6)

- Migration `supabase/migration-2026-12-14-quizzes-supervisors.sql`
  (idempotent, 85 statements, pglast syntax-checked; NOT applied —
  Ahmed applies via phone VPN, instructions
  `~/workspace/maktaba-cloud/APPLY-QUIZZES-SUPERVISORS-AR.md`):
  - `maktaba_quizzes` + `maktaba_quiz_questions` (fk cascade).
    RLS: anon SELECT **all** quizzes incl. invisible (student merge
    hides matching bundled sets), questions only for visible quizzes;
    no direct writes.
  - `maktaba_supervisors` (bcrypt code_hash, permissions jsonb
    content/quizzes/announcements/stats/supervisors, active).
    No anon access at all; list RPC never returns code_hash.
  - `maktaba_quiz_imports` queue (url/grade/subject/title,
    pending|done|failed), internal only, no anon access.
  - Internal `maktaba_resolve_actor`/`maktaba_require_perm`
    (revoked from anon): owner code = full access, else active
    supervisor with the required permission. `maktaba_whoami`
    returns role+name+permissions for login.
  - New RPCs: quiz list/upsert/delete, quiz-question list
    (null quiz_id = all)/upsert/delete, quiz-import
    add/list/delete/set-status, supervisor
    list/upsert/set-active/delete (owner or `supervisors` perm;
    supervisor code ≥8, must differ from owner and other
    supervisors; self-deactivate/self-delete/self-demote blocked).
  - Existing write RPCs replaced in place, same signatures, gated:
    content→sections/books, quizzes→questions/daily-pin setting,
    announcements→announcements (so maktaba-push works for a
    supervisor with that perm), stats→admin_stats.
    `maktaba_admin_set_code` stays owner-only;
    `maktaba_submit_question`/`maktaba_ping` untouched.
- App v1.6/vc7, label «بناء 14 ديسمبر 2026 — الاختبارات والمشرفون»:
  - Login accepts owner or supervisor code via whoami; pre-migration
    fallback verifies owner via list-questions (legacy session hides
    quizzes/supervisors). Tabs/sections/dashboard stats gated by
    permission (المحتوى/الأسئلة/الإشعارات/الإحصائيات/المشرفون);
    identity shown on dashboard/cloud/more; cloud logout; app lock
    clears the cloud session.
  - Quiz management (السحابة ← الاختبارات, dashboard shortcut):
    sets grouped grade→subject, add/edit/delete (confirm),
    visible toggle; per-set questions editor (2–4 options, correct
    picker, explanation, add/remove option).
  - QuizBot import card in quiz screen: link+grade/subject/title →
    queue with honest «بانتظار الاستيراد — تُستخرج الأسئلة لاحقاً»
    status list + delete; never pretends instant import.
  - Supervisors screen (السحابة ← المشرفون): list, add/edit with
    permission checkboxes (إدارة المحتوى، الأسئلة والاختبارات،
    الإعلانات والإشعارات، الإحصائيات، إدارة المشرفين), active
    toggle, deactivate/delete (confirm). Codes sent only to the
    RPC (hashed server-side), cleared from the form on save, never
    stored/logged in the app.
  - prepare_inputs.py DROP += media3-{common,container,database,
    datasource,decoder,exoplayer,extractor}-1.4.1.aar.
- APK 29,540,901 bytes, MD5 f06962261bf0a8db9f5a3aa286355eac,
  badging 1.6/vc7, apksigner OK same cert e4f45c93…88b127 as v1.5,
  dex has المشرفون/الاختبارات/استيراد من رابط QuizBot/maktaba_whoami,
  zero com/google/firebase and zero androidx/media3, d8 log clean.
  Previous backed up as maktaba-admin-2026-12-13-v1.5.apk
  (MD5 50e665256382cd8657342057ed316f12). Copied to
  ~/workspace/your_files/maktaba-admin.apk (symlink target in goals
  files). NOT published anywhere, NOT device-tested: Ahmed applies
  the migration, then tests owner login, quiz CRUD + visibility,
  QuizBot queue add, supervisor create + restricted login,
  deactivate blocks login.
- JDK 17 was missing again (VM replacement): Temurin 17.0.21.1+2
  reinstalled to /usr/lib/jvm, symlink java-17-openjdk-amd64.
  Local PostgreSQL end-to-end migration test was attempted but
  apt-get update stalled via proxy and was killed; migration is
  pglast syntax-checked only — first real run is Ahmed's apply.

## 2026-12-15: Telegram content import + subjects + lessons (admin v1.7, student v2.5.1)

- Migration `supabase/migration-2026-12-15-content-imports-subjects.sql`
  (idempotent; NOT applied — Ahmed via phone VPN, instructions
  `~/workspace/maktaba-cloud/APPLY-CONTENT-IMPORTS-SUBJECTS-AR.md`;
  requires 14 Dec migration for maktaba_require_perm):
  `maktaba_content_imports` queue (url/stage/grade/subject/category/
  title, pending|done|failed, internal only, t.me links enforced),
  `maktaba_subjects` (stage/grade/name/renamed_from/visible/sort;
  anon SELECT all incl. hidden so student can hide/rename bundled;
  rename also updates cloud books subject), books gain
  subject/material_type/mime_type columns, upsert_book extended with
  defaulted params (old admin still works; new admin falls back to old
  signature pre-migration). All RPCs gated by `content` permission.
- Admin v1.7/vc8: new Cloud sections (content perm) — «إضافة من
  تليجرام» (paste t.me link + stage/grade/subject/category chips
  incl. حصص/فيديوهات/صوتيات + title → honest «بانتظار الاستيراد»
  queue, delete), «الحصص» (cloud lessons/media list, filter,
  show/hide via published, delete confirm), «المواد» (add/rename/
  hide subject per grade). Sections CRUD unchanged. Extraction
  itself = Muse downloads from Telegram, uploads Drive, inserts
  maktaba_books row, marks import done → student cloud merge.
- Student v2.5.1/vc22: fetches/caches maktaba_subjects (silent
  pre-migration), Catalog.applyCloud subject rules (hide subject+
  files, rename bundled/cloud), cloud books carry subject/
  material_type/mime_type with media extension so lessons open in
  player; «حصص» classification added. Zero Quran-folder/QuizBot dex.
- Builds: admin 29,680,165 B MD5 2c5da46f14fe1b6cfc633b972398244b;
  student 43,296,204 B MD5 e80311a860e88fa44d25bcccea3ca072; same
  keystore, dex strings verified, copied to your_files. Admin
  build_apk.sh JAVA_HOME now falls back to student tools/jdk.
  NOT device-tested; Ahmed applies migration then tests queue add,
  subject hide/rename, lesson hide.

## 2026-12-15: admin-plus features (admin v1.8/vc9)
- v1.7 shipped as vc8, so v1.8 is vc9 (installs over v1.7).
- Migration `supabase/migration-2026-12-15-admin-plus.sql` (idempotent,
  NOT applied — Ahmed via VPN, instructions
  `~/workspace/maktaba-cloud/APPLY-ADMIN-PLUS-AR.md`): maktaba_counters
  + maktaba_track_event (anon, student app to send download/search
  events in a future update) + maktaba_admin_top_events (stats perm);
  maktaba_scheduled_pushes + RPCs (announcements perm; auto-send needs
  a server cron/edge job — until then «إرسال الآن» in app, honest
  pending status); maktaba_daily_schedule (public read, quizzes perm
  writes; student reads pin today, calendar read in future update);
  maktaba_activity_log + maktaba_admin_log (actor resolved server-side;
  admin app logs after every successful mutating RPC via Cloud.rpc hook)
  + list gated supervisors perm; maktaba_questions.submitted_by column.
- App: dashboard «طلبات معلقة» badges (pending questions/quiz imports/
  content imports with shortcuts) + «الأرقام الحية» card; notifications
  tab toggle فوري/مجدولة; cloud sections تقويم سؤال اليوم/سجل النشاط/
  نسخة احتياطية (JSON export per permissions, save/share); review card
  shows full question content incl. correct answer, explanation,
  subject/grade, submitter + date when present. All degrade gracefully
  pre-migration. APK 29,844,005 B MD5 d5c55c77cd7ef9f343887e38768314e8.

## 2026-12-15: admin v1.9/vc10 — targeted push, preview, search, alerts, weekly growth

- Migration `supabase/migration-2026-12-15-admin-v19.sql` (idempotent;
  NOT applied — Ahmed via VPN, instructions
  `~/workspace/maktaba-cloud/APPLY-ADMIN-V19-AR.md`): target_stage/
  target_grade on announcements + scheduled pushes, upsert RPCs
  replaced with defaulted target params (old signature dropped),
  maktaba_daily_stats snapshots + maktaba_admin_weekly_growth
  (stats perm; new users from first_seen, downloads/searches as
  weekly deltas of daily cumulative snapshots).
- Targeting UI in announcements + scheduled pushes (stage/grade
  chips, topic scheme announcements/stage_*/grade_* documented in
  AdminV19Screens.Targeting). HONEST GATE: targeted announcements
  are saved with target but NOT push-sent yet — deployed
  maktaba-push ignores topic (would broadcast to all) and student
  app only subscribes to announcements. Function source updated to
  accept whitelisted topic (tests 26/26) but NOT redeployed;
  student topic subscription + announcement filtering still needed,
  then a later admin build enables targeted send.
- Preview before publish: announcement card + phone-notification
  mock in both push forms; question preview (no answer revealed)
  in cloud-question form + quiz-question editor.
- Global search «السحابة ← بحث وفلترة» (content/quizzes perms):
  books/quizzes/questions/imports, text + kind/status/subject/
  grade filters, tap jumps to the editing section.
- Admin alerts: 60s pending poll while logged in, dashboard tab
  badge, local notification on increase (POST_NOTIFICATIONS
  requested at login; no alert while app closed — no admin push
  server). Weekly growth bars on dashboard (stats perm).
- APK 29,983,269 B, MD5 06bd69e0ace87425a78dbd989d7cfe76, signer
  e4f45c93…88b127, dex verified new strings + zero
  «القرآن الكريم كاملاً». Not device-tested.

## 2026-12-15: targeted push actually sends (admin v1.9.1/vc11)
- maktaba-push redeployed with topic allowlist + student v2.7 stage/grade
  topic subscriptions live, so instant targeted sends and scheduled
  «إرسال الآن» now pass Targeting.topic(stage, grade)
  (announcements / stage_primary|middle|secondary / grade_p1..p6/m1..m3/s1..s3)
  to Cloud.sendPush instead of saving without push. UI honesty notes
  updated («ويصلهم فورياً — ما بيصل باقي الطلاب»); success toast names
  the target label. Scheduled auto-send at time still needs server cron
  (unchanged, «إرسال الآن» manual).
- APK 29,983,269 bytes, MD5 c0453b0aeaa9a66e2d6b2c3b58ae87b9, badging
  1.9.1/vc11, same keystore, dex has stage_primary/grade_s3/new copy,
  old «لسه ما مفعّل» targeted note gone, zero «القرآن الكريم كاملاً».
  Delivered ~/workspace/your_files/maktaba-admin.apk; backup
  maktaba-admin-2026-12-15-v1.9.1.apk. NOT device-tested.
