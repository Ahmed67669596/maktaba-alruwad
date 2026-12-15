# تفعيل الإشعارات الفورية (Push) — مكتبة الروّاد

الحالة: الكود جاهز بالكامل (دالة `maktaba-push` + تطبيق الطلاب مشترك في
موضوع `announcements` + تطبيق الأدمن يدفع بعد إرسال الإعلان). التفعيل
يحتاج خطوتين: نشر الدالة، ولصق مفتاح حساب خدمة Firebase كسرّ في
Supabase — يلصقه أحمد بنفسه، والمفتاح لا يُرسل في المحادثة ولا يدخل
التطبيق أبداً. قبل التفعيل تعمل الإعلانات كما هي (تنبيه عند فتح
التطبيق) ويعرض الأدمن ملحوظة «الإشعار الفوري لسه ما مفعّل».

مشروع Firebase: **maktaba-alruwad** (رقم المشروع 654581894733، تطبيق
أندرويد `com.maktaba.app`). مشروع Supabase: **maktaba**
(ref: `kxnezhunnairckpjdtzg`) — لا تلمس مشروع المتجر.

## ١) نشر الدالة في Supabase

1. Dashboard → **Edge Functions** → **Deploy a new function** → **Via Editor**.
2. اسم الدالة: `maktaba-push` بالضبط.
3. امسح الكود الافتراضي والصق كامل محتوى
   `functions/maktaba-push/index.ts` (بجانب هذا الملف).
4. اضغط **Deploy function**.
   - إن ظهر خيار **Verify JWT**: اتركه مفعّلاً — تطبيق الأدمن يرسل
     مفتاح anon في ترويسة Authorization، فيمرّ التحقق. (التحقق الحقيقي
     من رمز الأدمن يتم داخل الدالة نفسها قبل أي إرسال.)

## ٢) إنشاء مفتاح حساب خدمة Firebase (أحمد بنفسه)

1. افتح https://console.firebase.google.com واختر مشروع **maktaba-alruwad**.
2. ⚙️ **Project settings** → تبويب **Service accounts**.
3. اضغط **Generate new private key** → **Generate key** — ينزّل ملف JSON.
4. افتح الملف وانسخ محتواه **كاملاً** كما هو (من `{` إلى `}`).

> هذا الملف مفتاح خاص بكامل صلاحيات المشروع — لا ترسله في المحادثة،
> ولا تشاركه مع أي أحد، واحذف النسخة من التنزيلات بعد لصقه في الخطوة ٣.

## ٣) لصق المفتاح كسرّ في Supabase (أحمد بنفسه)

1. Supabase Dashboard (مشروع **maktaba**) → **Edge Functions** → **Secrets**.
2. أضف سرّاً: الاسم بالضبط `FCM_SERVICE_ACCOUNT` والقيمة هي محتوى ملف
   JSON كاملاً من الخطوة ٢.
3. احفظ. لا حاجة لإعادة نشر الدالة — السرّ يُقرأ عند كل طلب.

## اختبار سريع

من تطبيق الأدمن: تبويب **الإشعارات** → اكتب إشعاراً تجريبياً →
**إرسال الإشعار للطلاب**، وتطبيق الطلاب مقفول تماماً على الهاتف.
المتوقع: يصل إشعار فوري بأيقونة المكتبة، والضغط عليه يفتح الرئيسية.

قبل لصق السرّ: يعرض الأدمن «تم إرسال الإشعار للطلاب» مع ملحوظة
«الإشعار الفوري لسه ما مفعّل — بيصل عند فتح التطبيق» — وهذا طبيعي.

اختبار curl اختياري (استبدل `<ANON_KEY>` بمفتاح anon من
`supabase-project.md` و`<ADMIN_CODE>` برمز الأدمن السحابي — لا تشاركه):

```bash
curl -X POST "https://kxnezhunnairckpjdtzg.supabase.co/functions/v1/maktaba-push" \
  -H "Authorization: Bearer <ANON_KEY>" \
  -H "apikey: <ANON_KEY>" \
  -H "Content-Type: application/json" \
  -d '{"adminCode":"<ADMIN_CODE>","title":"اختبار","body":"إشعار تجريبي","type":"announcement"}'
```

المتوقع بعد التفعيل: `{"ok":true,"messageId":"projects/maktaba-alruwad/messages/..."}`.
قبل لصق السرّ: `{"ok":false,"error":"no_key",...}`.
رمز خاطئ: `{"ok":false,"error":"bad_code",...}` ولا يُرسل أي إشعار.
