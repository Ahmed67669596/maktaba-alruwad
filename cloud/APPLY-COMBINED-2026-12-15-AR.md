# تطبيق الترحيل الموحّد — 15 ديسمبر 2026 (جلسة VPN واحدة)

## الملف

`~/workspace/maktaba-admin/supabase/migration-2026-12-15-combined.sql`

ملف واحد يجمع ترحيلين بالترتيب، وتشغيله **مرة واحدة** في Supabase SQL Editor
يُفعّل الاثنين معاً. آمن لإعادة التشغيل (idempotent) — لو شغّلته مرتين بالغلط
ما بيكسر شيء ولا بيمسح بيانات.

## شنو بيتفعّل

**الجزء الأول — مزايا الأدمن v1.8 (admin-plus):**

- عدّادات التنزيل والبحث المجهولة: جدول `maktaba_counters` ودالة
  `maktaba_track_event` (يناديها تطبيق الطالب) ودالة
  `maktaba_admin_top_events` (تقرأها لوحة الأدمن: أكثر الملفات تنزيلاً
  وأكثر المواد بحثاً).
- الإشعارات المجدولة: جدول `maktaba_scheduled_pushes` ودوال إدارتها.
- تقويم سؤال اليوم: جدول `maktaba_daily_schedule` (قراءة عامة لتطبيق
  الطالب) ودالتا العرض/التعيين للأدمن.
- سجل نشاط المالك والمشرفين: جدول `maktaba_activity_log` ودالتاه.
- عمود `submitted_by` في `maktaba_questions`.

**الجزء الثاني — النسخ الاحتياطي السحابي لتقدم الطالب:**

- جدول `maktaba_backups` ودالتا `maktaba_backup_save` / `maktaba_backup_load`.

## خطوات التطبيق (عند عودتك، بالـVPN)

1. افتح Supabase ← مشروع مكتبة الروّاد ← SQL Editor.
2. الصق محتوى ملف `migration-2026-12-15-combined.sql` كاملاً وشغّله مرة واحدة.
3. المفروض ينجح بدون أخطاء (Success). لو ظهر خطأ، صوّره وأرسله قبل أي محاولة ثانية.

## التحقق بعد التشغيل

في Table Editor أو SQL Editor تأكد أن الجداول دي ظهرت:
`maktaba_counters`، `maktaba_scheduled_pushes`، `maktaba_daily_schedule`،
`maktaba_activity_log`، `maktaba_backups`.

وفي Database ← Functions تأكد من وجود:
`maktaba_track_event`، `maktaba_admin_top_events`،
`maktaba_admin_list_scheduled_pushes`، `maktaba_admin_upsert_scheduled_push`،
`maktaba_admin_set_scheduled_push_status`، `maktaba_admin_delete_scheduled_push`،
`maktaba_admin_list_daily_schedule`، `maktaba_admin_set_daily_schedule`،
`maktaba_admin_log`، `maktaba_admin_list_activity`،
`maktaba_backup_save`، `maktaba_backup_load`.

بعدها عملياً: افتح تطبيق الأدمن v1.8 (الأرقام الحية والتقويم وسجل النشاط
تشتغل)، ونزّل ملفاً من تطبيق الطالب v2.6.0 ثم حدّث لوحة الأدمن — المفروض
يظهر التنزيل في «أكثر الملفات تنزيلاً».

## حدود صريحة (عشان ما تتفاجأ)

- **الإشعارات المجدولة لسه ما بتترسل براها في وقتها.** الجدول بيحفظها
  بحالة pending، والإرسال الفعلي بزر «إرسال الآن» من تطبيق الأدمن عند
  حلول وقتها، لحد ما تتفعّل مهمة مجدولة على الخادم (Edge Function + cron)
  في خطوة لاحقة. لا شيء يُدّعى مرسلاً قبل ذلك.
- **العدّادات بتبدأ من صفر.** ما في أي تنزيلات/بحوث سابقة بتتحسب؛ العدّ
  بيبدأ من لحظة تطبيق الترحيل، وبيشمل فقط طلاب **v2.6.0** (النسخ الأقدم
  ما بترسل أحداثاً أصلاً).
- التتبع مجهول ومجمّع: التنزيل يُحسب بمعرّف الملف وعنوانه ومادته، والبحث
  بمواد أول النتائج فقط — **نص البحث نفسه ما بيغادر تلفون الطالب أبداً**،
  ولا في معرّف جهاز أو مستخدم في الأحداث.
- سؤال اليوم بالتقويم: صف اليوم (بتوقيت الخرطوم) يسبق التثبيت اليدوي،
  ولو ما في صف لليوم يرجع التطبيق للتثبيت ثم التناوب اليومي كالمعتاد.
