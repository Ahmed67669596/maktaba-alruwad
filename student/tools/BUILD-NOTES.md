# Build notes — maktaba-app manual pipeline

Rebuilt 2026-11-27 after the VM wipe destroyed /opt/android-sdk, /tmp/build_apk.sh
and all downloaded dependencies. Everything needed for a rebuild now lives
under `tools/` (persistent workspace) — nothing under /tmp or /opt.

## Layout

- `tools/android-sdk/` — command-line tools, build-tools 34.0.0, platform android-34
  (ext12 android.jar). sdkmanager itself cannot run here (its Java HTTP stack
  fails proxy tunnelling with NoSuchElementException), so the SDK zips were
  fetched with curl from dl.google.com and unzipped by hand.
- `tools/kotlin-compiler-embeddable.jar` + stdlib/annotations/trove4j/script-runtime
  — Kotlin compiler **1.9.24** (run via `K2JVMCompiler`). The GitHub release zip
  for the compiler was unreachable, so the embeddable jar from Maven Central
  is used instead. Classpath in `tools/kotlin-compiler-cp.txt`.
- `tools/deps/compose-compiler-1.5.14.jar` — Compose compiler plugin
  (`org.jetbrains.compose.compiler:compiler:1.5.14`), matching Kotlin 1.9.24
  and the Gradle files. (The old `kotlin-compose-compiler-plugin-embeddable`
  coordinates 404 on Central for 1.5.14.)
- `tools/deps/` — all AAR/JAR dependencies resolved by `tools/resolve_deps.py`
  (BOM-aware; see below) plus the pinned lifecycle 2.6.2 set.
- `tools/debug.keystore` — see below (project root, `debug.keystore`).
- `tools/build_apk.sh` — the build. `tools/prepare_inputs.py` (dedupe) and
  `tools/assemble_apk.py` (dex STORED) are its helpers.

## Root cause of the launch crash (dex audit, 2026-11-27)

25 AndroidX library `R` classes were missing from the dex — the old manual
build ran `aapt2 link` only on the app's own `res/`, so no library `R.java`
was ever generated. The first crash is `NoClassDefFoundError` on
`androidx/compose/ui/R$id` inside `setContent`, before any composition.
Fix: `build_apk.sh` compiles every AAR's `res/` and links with `-R` plus
`--extra-packages` per library; the script fails the build if any of the 25
R classes is not generated.

## Version decisions (all verified by trial dexing)

- Kotlin 1.9.24 + Compose compiler 1.5.14, exactly as the Gradle files
  declare. Kotlin 2.0.21 made d8 34 log "malformed kotlin.Metadata" errors.
- Lifecycle unified on **2.6.2** (NOT 2.8.2): d8 8.2.2-dev in build-tools 34
  throws NPE on `LiveData$1` in livedata-core 2.8.2 (verified 2026-11-27);
  livedata-core 2.6.2 dexes cleanly. 2.8.2 AARs are multiplatform shells —
  their classes live in `-android` variants — while 2.6.2 AARs carry the
  classes directly. `app/build.gradle.kts` was updated to match (2.6.2).
- Duplicates removed by `prepare_inputs.py`: runtime 1.0.1, runtime-saveable
  1.0.1, annotation 1.1.0, collection-ktx 1.2.0 are dropped entirely; remaining
  duplicated classes are stripped from the non-preferred jar
  (`-android` variants win, then higher version). Emoji2's flatbuffer classes
  (`MetadataList`/`MetadataItem`) live in the AAR's `libs/repackaged.jar`,
  which the old build ignored — they are now included.
- `prepare_inputs.py` must keep the non-class entries of each `classes.jar`
  (especially `META-INF/*.kotlin_module`): kotlinc cannot resolve top-level
  Kotlin declarations (e.g. `Text`) from a jar stripped down to `.class`
  files alone. Only `.class` entries are deduped.
- kotlinc must be run with `-kotlin-home tools/kotlin-home` (containing
  `kotlin-stdlib.jar` etc.): the embeddable compiler loads its built-ins
  from kotlin-home, and a `-cp` stdlib alone is silently ignored.
- `com.gemalto.jp2.JP2Decoder`/`JP2Encoder`: NO Maven Central artifact
  provides them (verified via Central class search). The app now catches
  that failure in `GroundedAi.extract` and reports "no extractable text"
  instead of crashing. `jai-imageio-jpeg2000:1.4.0` is still included.
- `androidx.savedstate.Restarter`: no artifact ships it (checked savedstate
  1.2.1 and 1.3.1); `Recreator` only loads it reflectively when restoring
  state saved by a pre-1.2 app, which this app never produces. Latent only.

## Signature

`debug.keystore` at the project root is generated ONCE by the build script
and reused. The APK the user already installed was signed with a
regenerated-every-build keystore, so its signature differs: **the user must
uninstall the old app before installing this build**.

## Verification (run after every build)

- `aapt2 dump badging` — sdkVersion 21, targetSdk 34, all screens/densities.
- `apksigner verify` — OK.
- `~/.audit-tmp/dexwalk.py` missing-class scan over the new dex — must show
  zero reachable missing classes, and R classes / LiveData / MainActivity
  defined. No `malformed kotlin.Metadata` lines in `tools/work/d8.log`.
- No emulator/device run is possible from this VM; install + launch must be
  tested on a real Android 14 phone.

## 2026-12-11: NoSuchMethodError KeyframesSpecConfig.at + dark redesign

Root cause: the plain Compose 1.6.8 AARs are empty KMP shells; real classes
live in the `-android` variants. Three `-android` variants in tools/deps
were stuck at **1.6.0** (animation-core-android, foundation-layout-android,
material-ripple-android) while ui/foundation/animation/material3 were
1.6.8/1.2.1 (BOM 2024.06.00). foundation 1.6.8's TextField cursor animation
calls `KeyframesSpecConfig.at(Object,int)KeyframeEntity`, absent in
animation-core 1.6.0, present in 1.6.8 (verified in class bytes + final dex
via dexdump, both bridge and real descriptors). Fix: downloaded the three
1.6.8 artifacts (+ plain shells) from dl.google.com/dl/android/maven2,
moved 1.6.0 copies to tools/deps-old-1.6.0/. All Compose artifacts now
1.6.8 (material3 1.2.1), lifecycle 2.6.2, navigation 2.7.7, activity 1.9.0.
Do NOT upgrade Compose past 1.6.8 without Kotlin 2.0 (compiler 1.5.14 pin).

Also: UI redesigned dark-green per Ahmed's reference screenshot (Palette +
GlyphIcon in ui/Theme.kt, six bottom tabs, المزيد via top three-dots menu,
flashcards route = PlanScreen initialTab 1). versionCode 2 / 1.1, build
label «بناء 11 ديسمبر 2026 — إصلاح التعطل». Same debug.keystore (cert
SHA-256 e4f45c93… matches 27 Nov APK, installs over it). Old APK backed up
as app-debug-2026-11-27.apk. JDK 17 was missing in VM; Temurin 17 tarball
installed to /usr/lib/jvm (symlink java-17-openjdk-amd64) — may vanish on
VM replacement; reinstall the same way if build fails with java not found.

## 2026-12-11 (2): library layout squeeze + reader "not PDF" fix

Ahmed confirmed crash-fix build opens/navigates. Two bugs from screenshots:
1. Library list cramped at bottom, huge empty area above: the grade-chips
   Row (الكل + 3 grades) overflowed screen width; the last OutlinedButton
   (الاول ثانوي, far left in RTL) was squeezed narrow, its text wrapped
   vertically, button became very tall, pushing count+LazyColumn down.
   Fix: stage/grade chip rows are horizontalScroll, chip text maxLines=1,
   search fields singleLine, NavHost Modifier.fillMaxSize(). LazyColumn
   already had weight(1f).
2. Reader: «file not in PDF format or corrupted». downloadUrl was
   drive.google.com/uc?export=download&id=… — for large files Drive
   returns the virus-scan-warning HTML page (verified: 139MB file, old
   URL -> 200 text/html 2503 bytes; 39 catalog files >25MB), which the
   app saved as the "PDF" with no validation. Files ARE publicly shared
   (small/exam files return real %PDF at exact catalog size on both URLs).
   Fix: downloadUrl = drive.usercontent.google.com/download?id=…&
   export=download&confirm=t (verified returns %PDF + exact size for
   397KB, 1.5MB and 139MB files); Downloader rejects text/html,
   verifies downloaded bytes == Content-Length and %PDF magic before
   rename, Arabic retry error otherwise; isDownloaded() checks %PDF
   magic and deletes pre-existing corrupt files so they re-download;
   ReaderScreen uses isDownloaded() instead of exists().
versionCode 3 / 1.2, label «بناء 11 ديسمبر 2026 — إصلاح القارئ», same
keystore cert e4f45c93…, catalog unchanged (stats 324, zero Quran files).
Previous APK backed up as app-debug-2026-12-11-crashfix.apk.

## 2026-12-11 (3): AI «لم أجد نصاً» fix + OCR + credits + cloud sync

Ahmed: AI notebook said «لم أجد نصاً» for التربية الإسلامية ثاني ابتدائي.
Investigation (VM, real catalog files): that book HAS a text layer
(56/56 pages, desktop PDFBox 2.0.27 extracts 30,752 chars / 241
sentences); متوسط Arabic book also extracts (207/208 pp); ثانوي exam +
bio exercises extract ZERO (true scans, CamScanner). Root cause on
device: pdfbox-android AAR assets/ (112 fontbox cmap files, 4.6MB) were
never packaged by the manual pipeline (prepare_inputs ignored AAR
assets; assemble only added catalog.json) -> extraction IOException ->
caught -> empty -> AND the empty result was cached forever (cache
poisoning). Fixes:
- prepare_inputs.py now extracts AAR assets/ -> work/aar-assets and
  jni/<abi>/*.so -> work/jni (arm64-v8a + armeabi-v7a only);
  assemble_apk.py packages app assets tree + AAR assets + lib/<abi>/.
  Manifest extractNativeLibs=true.
- GroundedAi: cache v2 (filesDir/text2, META total/done/ocr, resumable
  partial OCR, never caches empty-complete), Arabic normalization
  (bidi/tatweel strip, NFKC, lam-alef word-initial repairs, اهلل->الله
  etc.), robust sentence chunking.
- OCR fallback for scanned books: ML Kit has NO Arabic model (verified:
  text-recognition-arabic 404; scripts = Latin/Chinese/Devanagari/
  Japanese/Korean). Used tess-two 9.1.0 (tools/deps) + ara.traineddata
  (standard tessdata, 2.49MB, app assets/tessdata/). PdfRenderer
  ~200dpi, page-by-page, progress + cancel + resume in NotebookScreen,
  result cached. Native libs ARM only: +~11.3MB raw.
- Notebook buttons weight(1f)+maxLines=1 («أسئلة» wrap fix).
- المزيد: حقوق المطور أحمد التجاني + تواصل مع المطور (WhatsApp
  wa.me/249967669595, Telegram t.me/i249i, Facebook page id
  61597226154506) as tappable cards.
- Cloud sync (data/CloudSync.kt): assets/supabase.json NOW FILLED with
  project kxnezhunnairckpjdtzg url+anon key. Startup: apply cache then
  background fetch (sections/books published/questions approved, 8s
  timeout, silent failure), merge into Catalog (dedupe drive_file_id,
  cloud sections = extra stages or merged by name), approved questions
  into بنك الأسئلة labelled «معتمد», «تحديث المحتوى» button in المكتبة,
  student question -> RPC maktaba_submit_question (pending), offline
  outbox in Store flushed on sync. Schema NOT yet applied at build
  time: REST returns PGRST205/404 (verified) -> sync fails silently to
  bundled catalog; live sync activates when migration lands, no rebuild.
versionCode 4 / 1.3, label «بناء 11 ديسمبر 2026 — إصلاح الذكاء
الاصطناعي», same keystore cert e4f45c93…, catalog 324 zero Quran.
APK 36,863,550 bytes (+8.44MB: pdfbox assets + tess native ARM +
traineddata), MD5 44fefc057e9249205f326100b920828e. Previous APK
backed up as app-debug-2026-12-11-readerfix.apk. NOT device-tested:
OCR speed/quality on HONOR X7c is Ahmed's test.

## 2026-12-11 (4): UI polish — diagnostics removed, top bar/menu, chip wrap

Ahmed: «شيل سجل الأخطاء برا، وصلح الأيقونات العلوية والقائمة العلوية دي
وخليه متناسق» (screenshot: خطتي, plain dropdown, «المراجعة الذكية» chip
wrapping vertically letter-by-letter).
- Crash diagnostics REMOVED at his request: CrashDiagnostics object +
  uncaught-exception handler + ApplicationExitInfo reading deleted from
  MainActivity; «تشخيص آخر خروج» section deleted from MoreScreen; call
  sites in go()/FileRow cleaned; onCreate deletes legacy crash_log.txt.
  Verified absent from dex: تشخيص آخر خروج / سجل التعطل /
  CrashDiagnostics / REASON_CRASH. Init error screen + double-back-exit
  guard kept.
- Top bar: three identical 52dp circular buttons (TopCircleButton in
  Theme.kt: TopButton surface + MenuBorder border + green ripple),
  custom glyphs MENU/MORE/BOOK optically centered, one baseline.
  Dropdown redesigned: 268dp, MenuSurface (#16211A), 18dp rounded,
  MenuBorder border, shadow, AppMenuItem rows (green glyph in AccentTint
  rounded square: GRID المزيد / STORAGE التنزيلات / NOTEBOOK الدفتر /
  EXAM محاكاة امتحان), inset dividers, green ripple. Same destinations.
  Reader top bar harmonized (44dp TopCircleButtons, Palette colors).
- Chip/button wrap fixed GLOBALLY: shared AppButton/AppOutlinedButton/
  AppTextButton/ChipButton in Theme.kt enforce single-line text
  (maxLines=1, softWrap=false, ellipsis); ALL raw Button/OutlinedButton/
  TextButton call sites in Screens/Reader/Notebook replaced (grep-clean
  outside Theme). Chip rows: خطتي tabs + المكتبة stage/grade +
  notebook mode/qtype now ChipButton with real selected state;
  خطتي/library rows horizontalScroll; quiz/exam/home button rows
  weight-balanced; reader bottom row horizontalScroll. Bottom-nav
  labels 11sp single-line. New buttons MUST use the App* wrappers.
versionCode 5 / 1.4, label «بناء 11 ديسمبر 2026 — تحسين الواجهة», same
keystore cert e4f45c93…, catalog 324 zero Quran. APK 36,838,974 bytes,
MD5 3699b4c7d3bfa0ce5a89b6f2fece6ff9. Previous APK backed up as
app-debug-2026-12-11-ai-fix.apk. Build interrupted once by VM restart
(JDK 17 wiped with /usr/lib/jvm — Temurin 17 reinstalled to
/usr/lib/jvm, symlink java-17-openjdk-amd64; rerun clean: 25 R classes,
kotlinc 334 app classes, d8 3 dex STORED, no malformed-metadata).
NOT device-tested: Ahmed's HONOR X7c is the real test.

## 2026-12-11 (5): real cloud AI (maktaba-ai Edge Function -> Gemini)

Ahmed judged local extractive AI «غبي» + generated questions incoherent,
approved real cloud LLM. Architecture: Supabase Edge Function
`maktaba-ai` (~/workspace/maktaba-cloud/functions/maktaba-ai/index.ts,
Deno/TS, deploy via dashboard paste — see ~/workspace/maktaba-cloud/
DEPLOY-AI.md) reads GEMINI_API_KEY from Supabase secrets (never in app),
calls Gemini OpenAI-compatible endpoint, model env-configurable
(default gemini-3.5-flash-lite, GEMINI_MODEL secret; LLM_BASE_URL/
LLM_API_KEY swap provider). Contract POST {mode:summary|explain|
questions|ask, text<=24k, question?, bookTitle?, subject?, grade?,
count?} -> {ok,mode,result} or structured validated questions[4 opts]
(retry once on malformed JSON); errors no_key(503)/quota(429)/
bad_request(400)/upstream(502); per-IP 30req/10min best-effort.
Arabic grounded-only prompts, page-marker citations. Function unit-
tested in Node with mocked upstream: 19/19 pass (test.mjs beside it).
NOT deployed by agent; Ahmed creates free key at aistudio.google.com/
apikey and pastes into Supabase secrets himself.

App: ai/CloudAi.kt (excerpt builder <=20k chars w/ [صفحة N] markers —
keyword-scored pages for ask/explain/questions, distributed sample for
summary; 30s read timeout; local result cache filesDir/cloud_ai keyed
by mode+books+question+count; any failure -> null -> silent local
fallback). Notebook cloud-first + new «اسأل» tab + review via summary
mode w/ review instruction; tf/essay questions stay local; cloud MCQ
interactive practice (tap -> correct/incorrect + explanation + score);
«إرسال للأدمن للاعتماد» submits pending via maktaba_submit_question
RPC + local pending copy; «تحديث» bypasses cache; fallback prefixed
«وضع محلي — بدون اتصال»; loading «جاري التحليل بالذكاء الاصطناعي…».
Reader «شرح» cloud-first on current page ±1, local fallback.
versionCode 6 / 1.5, label «بناء 11 ديسمبر 2026 — ذكاء اصطناعي سحابي»,
same keystore cert e4f45c93…, catalog 324 zero Quran, dex verified
free of GEMINI_API_KEY/AIza/generativelanguage strings. APK 36,884,030
bytes, MD5 1e0a32ebe69012780294131c8acc44f6. Previous backed up as
app-debug-2026-12-11-ui-polish.apk. NOT device-tested; end-to-end
needs Ahmed's key + function deploy + phone test.

## 2026-12-11 (6): home «لوحة الطالب» + AI question generator from curricula

Ahmed picked mockup ١ (لوحة الطالب) and added: «الطالب يختار الصف والمادة
والذكاء يولدها ليهو» — combined into one v1.6 to save a second 37MB download.
Home: time-aware greeting (no fake name) + subtitle (exam countdown if
examDate set in خطتي via new DatePicker card, else rotating motivation);
3 stat cards wired to REAL local data — streak (new activityDays in Store,
recorded on app open/reader/daily-answer/generation; consecutive days ending
today/yesterday), points (existing), إنجاز المنهج ٪ (Σ furthest page reached
÷ Σ page counts of opened books; reader now persists pageCount; 0 honestly
if none opened). أكمل القراءة: most-recently-read downloaded book (new
lastReadAt stamp in setLastPage) with «صفحة N من M» + progress bar, friendly
empty card -> المكتبة. سؤال اليوم hero card: deterministic by epochDay from
cloud approved questions (labelled معتمد) else built-in samples (عيّنة);
inline answer, +10 once/day persisted (dailyQDay/Choice). Quick actions 2x2
(exam/flashcards/notebook/plan, AccentTint icon squares). مهام اليوم (+ real
read-today counter, was all-time total mislabelled), كتب جديدة, تحدي الأسبوع
kept below — nothing removed, diagnostics stays removed.
Generator (الأسئلة tab, new ChipButton tabs بنك الأسئلة | ولّد بالذكاء
الاصطناعي; bank untouched): ui/GeneratorScreen.kt. مرحلة->صف->مادة pickers
from real catalog textbooks only (الكتب الدراسية; every grade has them;
subject parsed from filename), book picker when >1 match. Grounded only:
downloaded book -> local extract/OCR (progress+cancel) -> distributed
excerpt <=20k (buildExcerpt seed rotates sample for «مجموعة جديدة») ->
CloudAi mode=questions, difficulty as instruction in question field
(contract unchanged). Not downloaded -> size shown, «نزّل الكتاب وولّد»
downloads via Drive path first. Count 5/10/15, difficulty سهل/متوسط/صعب.
Interactive practice (tap -> correct/incorrect + explanation, running +
final score), sets saved locally per grade+subject (genSets, cap 30) playable
offline, «إرسال للأدمن للاعتماد» submits pending via maktaba_submit_question
+ local pending copy. Offline/no_key/quota -> clear Arabic message, no fake
questions. versionCode 7 / 1.6, label «بناء 11 ديسمبر 2026 — الواجهة
الجديدة وتوليد الأسئلة», same keystore cert e4f45c93…, catalog 324 zero
Quran, dex free of diagnostics/LLM-key strings, d8 log clean. APK
37,039,678 bytes, MD5 7d50cf93aceda27107fb581ab25c8695. Previous backed up
as app-debug-2026-12-11-cloud-ai.apk. NOT device-tested: Ahmed's HONOR X7c
is the real visual/functional test (generator end-to-end also needs the
maktaba-ai function deployed + his GEMINI_API_KEY secret).

## 2026-12-11 (7): flashcards ذكية + إزالة العيّنات + إصلاح مهلة الذكاء

Ahmed: «باقي لينا البطاقات» then «البطاقات والأسئلة القاعدة دي برضو برا
المقرر — البطاقات خلي المستخدم هو البحددها». Also bug: question generation
(التربية الإسلامية ثاني ابتدائي) failed with generic connectivity message
on strong internet; VM verified function OK (~14s questions, ~25s summary
at 18k chars) -> app 30s timeout too short for Sudan mobile -> Frankfurt.
- Edge Function: new mode=flashcards (count<=40 default 20, temp 0.4,
  2500 tokens, parseFlashcards validation+dedupe+one retry, Arabic
  grounded prompt تعريف/علل/اذكر/ما الفرق, [صفحة N] in back).
  test.mjs 33/33 green (was 19). NOT deployed by agent: Ahmed/parent must
  redeploy via dashboard paste; old modes keep working; app maps old
  function's 400 to a clear «حدّث الدالة» message. DEPLOY-AI.md updated.
- App flashcards (ui/FlashcardsScreen.kt, PlanScreen tab 1): مراجعة اليوم
  (due count badge, cross-deck), «أنشئ مجموعة بنفسك» first-class (name +
  optional subject/grade, multi-line front/back), AI generation by
  مرحلة/صف/مادة (same picker/download-first/extract pattern, count
  10/20/30), decks saved locally per grade+subject (cardDecks, cap 30,
  deletable, offline), full deck editor (rename, subject/grade,
  add/edit/delete cards), flip animation (rotationY), عرفتها/لسه,
  progress, shuffle, restart. Spaced repetition: عرفتها streak+1 ->
  due +1/3/7/14d; لسه -> streak 0, due tomorrow + requeue in session
  (max 2). Store: Flashcard/FlashDeck + dueCards/updateCard/renameDeck/
  addCardToDeck/deleteCard.
- SAMPLES REMOVED entirely: SampleData.kt deleted (12 sample questions +
  6 sample cards), سؤال اليوم cloud-approved only (card hidden when
  none), fake leaderboard rows removed, quiz/exam honest empty states
  guiding to AI generation / add-question-for-approval, legacy
  origin=sample questions filtered, legacy sample-deck purged from
  storage on first read. Weekly challenge kept as generic tasks.
- Cloud AI timeouts: read 30s->90s (connect 15s) for ALL modes incl.
  flashcards; real failure reasons surfaced in Arabic everywhere
  (timeout/offline/no_key/quota/old_function/upstream+code via
  CloudAi.errorMessage; Result.errorKind/httpCode; SocketTimeoutException
  distinguished) in generator/notebook/reader/flashcards, never blaming
  connection when server answered; «حاول تاني» retry in generator +
  flashcards. Excerpt cap verified: buildExcerpt <=20k chars incl.
  [صفحة N] markers, payload text.take(20k), function cap 24k, meta in
  separate fields. المزيد: «اختبار الاتصال بالذكاء» diagnostic (tiny ask
  ping, reports وصل/seconds/reason).
versionCode 8 / 1.7, label «بناء 11 ديسمبر 2026 — البطاقات الذكية», same
keystore cert e4f45c93…, catalog 324 zero Quran files (excluded folder
named in stats only), dex free of diagnostics/sample-content/LLM-key
strings, d8 log clean. APK 37,244,478 bytes, MD5
348dff6a9ffe05130957b9288709b053. Previous backed up as
app-debug-2026-12-11-home-generator.apk. NOT device-tested; flashcards
generation needs function redeploy first.

## 2026-12-11 (8): bottom-nav home bug + new-content notifications

Ahmed (v1.7): «لما ادخل في اي تبويب تاني واضغط زر الرئيسية تحت ما
برجعني للشاشة الرئيسية الا اضغط زر الرجوع». Root cause CONFIRMED in
navigation-runtime 2.7.7 bytecode (executePopOperations): popUpTo("home")
{saveState=true} saves the popped tab's stack in backStackMap keyed by
EVERY destination in the popUpTo hierarchy — including "home" itself.
So go("home") with restoreState=true popped the current tab, saved it
under home's id, then immediately restored it back on top of home:
screen unchanged, only system back worked. Other tabs worked because
their restore lookup found nothing (state was keyed under home).
Fix: saveState/restoreState dropped entirely. go("home") =
popBackStack("home", false) (fallback navigate singleTop); go(other) =
navigate{launchSingleTop; popUpTo("home"){inclusive=false}} with NO
route!=r guard, so re-tapping the current tab recreates it at its root
(internal generator/study state resets; persisted data untouched).
Menu destinations + top logo/hamburger use the same go(); internal
plain pushes (reader, quick actions, MoreScreen cards) unchanged and
are popped correctly by tab taps. Back: tab root -> home, home ->
double-back exit guard, sub-screens pop one level. Tab scroll/form
state now resets on switch (correctness over preservation, per Ahmed).
- New-content notifications (Ahmed picked feature 8; NO Firebase):
  data/NewContent.kt. After each successful cloud sync (app open +
  «تحديث المحتوى»), book/section/approved-question ids diffed against
  persisted snapshot in Store (cloudSeen b:/s:/q: + cloudSnapshotReady).
  First sync snapshots silently. Genuinely new -> unseen badge count on
  المكتبة tab (BadgedBox, cleared on library open), «جديد» chip via
  existing store.setNew (cleared on book open/download; also feeds home
  «كتب جديدة»), and a local notification (channel «محتوى جديد»,
  NotificationCompat + ic_book, tap -> MainActivity extra open_route=
  library, launchMode singleTop + onNewIntent). POST_NOTIFICATIONS was
  already in the manifest; runtime permission requested once at first
  genuinely-new content or when toggling on in المزيد («إشعارات المحتوى
  الجديد» Switch, default on, store.notifyNewContent); denied -> badge
  still works, pending notification posts after a later grant.
  WorkManager NOT in tools/deps -> periodic background check skipped
  (would need new AAR + transitive deps in manual pipeline); open-check
  is the core, as scoped.
versionCode 9 / 1.8, label «بناء 11 ديسمبر 2026 — إصلاح التنقل
والإشعارات», same keystore cert e4f45c93…, catalog 324 zero Quran
files (excluded folder in stats only), dex free of diagnostics/sample/
LLM-key strings, d8 log clean. APK 37,269,054 bytes, MD5
f65882d27dc885ddceb14768af8a8e98. Previous backed up as
app-debug-2026-12-11-flashcards.apk. NOT device-tested: Ahmed's HONOR
X7c is the real test (tab taps from every tab/sub-screen; add a book
from admin -> reopen app -> badge + notification).

## 2026-12-12: FCM push notifications (student v2.1 / admin v1.4)

Ahmed chose true Push (even with app closed). Firebase project
maktaba-alruwad (654581894733, com.maktaba.app); config in
~/workspace/maktaba-cloud/firebase-config.md. NO google-services plugin
/ google-services.json: manual FirebaseApp.initializeApp(FirebaseOptions)
in app/.../push/Push.kt (apiKey = public Android client key, one place;
service-account private key ONLY as Supabase secret FCM_SERVICE_ACCOUNT).
Student subscribes to topic «announcements» on launch + toggle change +
onNewToken, respecting المزيد notifications toggle (off = unsubscribe);
MaktabaMessagingService shows foreground pushes on channel new_content,
tap routes announcement->home / book->library; open-app NewContent check
remains fallback; all push failures silent (no Play services = no push,
app unaffected).

Deps added to tools/deps from dl.google.com/dl/android/maven2 (Central
for the 3 jars), versions aligned to firebase-messaging 24.0.0 POM +
highest transitive requirements:
firebase-messaging 24.0.0, firebase-common(+ktx) 21.0.0,
firebase-components 18.0.0, firebase-annotations 16.2.0,
firebase-datatransport 18.2.0, firebase-encoders 17.0.0,
firebase-encoders-json 18.0.0, firebase-encoders-proto 16.0.0,
firebase-iid-interop 17.1.0, firebase-installations 17.2.0,
firebase-installations-interop 17.1.1,
firebase-measurement-connector 19.0.0, transport-api 3.1.0,
transport-backend-cct 3.1.9, transport-runtime 3.1.9,
play-services-basement 18.3.0, play-services-tasks 18.1.0,
play-services-base 18.0.1, play-services-cloud-messaging 17.2.0,
play-services-stats 17.0.2, fragment 1.1.0, loader 1.0.0,
viewpager 1.0.0, customview 1.0.0, legacy-support-core-utils 1.0.0,
localbroadcastmanager 1.0.0, documentfile 1.0.0, print 1.0.0,
concurrent-futures 1.1.0 (dedupe wins over 1.0.0),
kotlinx-coroutines-play-services 1.6.4, javax.inject 1,
error_prone_annotations 2.26.0.
CRITICAL: manual pipeline does NOT merge library manifests — all
Firebase/GMS/Transport components (FirebaseInitProvider,
ComponentDiscoveryService + 7 registrar meta-data, FirebaseInstanceIdReceiver,
library FirebaseMessagingService @-500, GoogleApiActivity,
gms.version meta, JobInfoSchedulerService, AlarmManager receiver,
TransportBackendDiscovery+cct meta, WAKE_LOCK + c2dm RECEIVE,
default_notification_icon/color/channel meta) are declared by hand in
app AndroidManifest.xml exactly as in the AARs. Dex audit: 0 missing
referenced classes in firebase/gms/datatransport/fragment packages.
Admin tools/deps is a symlink to student deps: admin prepare_inputs.py
DROP list now excludes every FCM artifact above so admin APK stays lean
(dex verified free of com/google/firebase).
Student v2.1/vc12 label «بناء 12 ديسمبر 2026 — إشعارات فورية»,
39,929,227 bytes (+1,823,399 vs v2.0), MD5 ce06ac800253322f7db45f6945f640f6,
same cert e4f45c93…, catalog 324 zero Quran. Previous backed up as
app-debug-2026-12-12-rebrand.apk.
Admin v1.4/vc5 same label: after successful new active announcement,
calls Edge Function maktaba-push (~/workspace/maktaba-cloud/functions/
maktaba-push/, tests 26/26 mocked, DEPLOY-PUSH.md); no_key/404 ->
«الإشعار الفوري لسه ما مفعّل» note, push failure never undoes the
announcement; edits/toggles do not push. 29,299,237 bytes (+4,096),
MD5 c23d59372ebf2ba014d2b0bc717a8e00, same cert, catalog 324.
Previous admin backed up as maktaba-admin-2026-12-12-v1.3.apk.
REMAINING: deploy maktaba-push (dashboard paste, Verify JWT on),
Ahmed pastes FCM_SERVICE_ACCOUNT secret himself, on-phone test
(admin send with student app closed -> push arrives).

## 2026-12-13: usage statistics (student v2.2 / admin v1.5)

Ahmed asked for total users, daily active users and download count in
the admin dashboard. Design: anonymous device ping + GitHub Releases
download_count. Migration
~/workspace/maktaba-admin/supabase/migration-2026-12-13-stats.sql
(NOT yet applied — Ahmed pastes it in Supabase SQL Editor; instructions
~/workspace/maktaba-cloud/APPLY-STATS-MIGRATION-AR.md): table
maktaba_devices (device_id PK, first/last_seen, app_version), RLS on
with NO anon policies + revoke all; RPC maktaba_ping(p_device_id,
p_app_version) security definer upsert, id length 8-64 validated, grant
anon; RPC maktaba_admin_stats(p_code) via maktaba_check_code returns
jsonb total/daily/weekly/new_today, «today» in Africa/Khartoum.
Student: data/UsagePing.kt — random UUID in SharedPreferences
maktaba_usage, POST rpc/maktaba_ping once per process from
MainActivity onCreate (background thread, silent failure pre-migration
/ offline), versionName only, no personal data. v2.2/vc13 label
«بناء 13 ديسمبر 2026 — إحصائيات الاستخدام», 39,933,323 bytes, MD5
e372400f7d5003d090874cae0fe301ad, same cert e4f45c93…, dex has
maktaba_ping, zero Quran folder name. Previous backed up as
app-debug-2026-12-12-push.apk. Copied to
~/workspace/your_files/Maktaba-Alruwad.apk.
Admin: Cloud.usageStats(code) (404 pre-migration -> Arabic
«فعّل الإحصائيات بتطبيق ملف الترحيل في Supabase») +
Cloud.githubDownloads() (public api.github.com releases, sum
download_count, per-release rows; VM-verified shape: v2.1 = 2).
Dashboard «إحصائيات الاستخدام» card: إجمالي المستخدمين / النشطون
اليوم / النشطون هذا الأسبوع / جدد اليوم + عدد التنزيلات (GitHub)
+ per-release + تحديث button; inline CloudCodeEntry when session
code empty (DashboardScreen now takes setCloudCode). v1.5/vc6 same
label, 29,319,717 bytes, MD5 50e665256382cd8657342057ed316f12, same
cert, dex free of firebase. Previous backed up as
maktaba-admin-2026-12-12-v1.4.apk. Copied to
~/workspace/your_files/maktaba-admin.apk.
JDK 17 was wiped AGAIN (VM replacement): Temurin 17.0.21.1+2
reinstalled to /usr/lib/jvm/jdk-17.0.21.1+2, symlink
java-17-openjdk-amd64. NOT device-tested; stats need migration +
student v2.2 opened once + admin code entry.

## 2026-12-13 (2): «المساعد الذكي» NotebookLM-style workspace (student v2.3)

Ahmed: «عايز الai في التطبيق يكون نفس فهم نوت بوك ال ام، يشتغل بتعليمات
الطالب، تبويب خاص بالai زي notebook lm». The «سؤال وجواب» tab became
«المساعد الذكي» (route "qa" kept, glyph NOTEBOOK, still 6 tabs); student
Q&A kept as a section inside it (QaScreen embedded unchanged). Sections:
المحادثة | الاستوديو | ملاحظاتي | سؤال وجواب.
- Sources: up to 5 downloaded books (shared store.sourceIds with the
  notebook, which still uses first 3), catalog search + download-first
  with size/progress in the sources dialog, selection persisted, chips
  with remove. Stage/grade/category shown per source.
- تعليمات الطالب: free text (≤1000) + 5 built-in presets (دارجي سوداني،
  تركيز امتحان، قصير، خطوة بخطوة، فصحى) + saved custom presets (≤12),
  persisted (Store aiInstructions/aiPresets), attached to every request;
  server prompt + composed header both state instructions never override
  grounding in sources.
- Chat: grounded only in selected sources, citations [الكتاب — صفحة N],
  retrieval in ai/WorkspaceAi.kt (page chunks ~1100 chars, Arabic-
  normalized keyword scoring ة/ه ي/ى إ/ا + diacritic strip, distributed
  sampling per source when no query/no match, cited excerpt ≤17k),
  suggested starter questions, history in-session + saved chats
  (Store aiChats ≤20, auto-saved, resumable), save answer as note, share.
- Studio (8 tools): ملخص شامل، دليل مذاكرة، أسئلة شائعة، خط زمني،
  تقرير موجز، خريطة ذهنية (expandable tree, JSON or indented-outline
  parse), أسئلة تدريبية (interactive MCQ + submit-to-admin pending),
  بطاقات ذكية (preview + save deck to existing flashcards). Counts
  5/10/15 questions, 10/20/30 cards. Results savable as notes + share.
- ملاحظاتي: saved AI outputs + own notes (Store aiNotes ≤100), offline,
  view/share/delete, mindmap notes re-render as tree.
- Offline/cloud failure: real Arabic error reason (CloudAi.errorMessage)
  + «حاول تاني» retry + local extractive fallback (GroundedAi.explain/
  summarize/generateQuestions/review) labelled وضع محلي — never blames
  the user's connection.
- Edge Function source updated (~/workspace/maktaba-cloud/functions/
  maktaba-ai/index.ts): new modes chat|study_guide|mindmap|faq|timeline|
  briefing + instructions/history/sources fields, parseMindmap with caps
  + one JSON retry, same auth/rate-limit/error contract; tests 52/52
  (was 33). REDEPLOY PENDING: Supabase dashboard 403-blocks Muse
  browsers, so the app works TODAY against the deployed function —
  WorkspaceAi tries the new mode, on 400/old_function composes the same
  request through ask/summary (instructions+history+task in text header,
  since old function slices question at 1000 chars). Summary/questions/
  flashcards already deployed modes; instructions embedded in text header
  for questions (mode ignores question field).
- CloudAi.call gained extra JSONObject payload merge + Result.mindmapJson.
v2.3/vc14 label «بناء 13 ديسمبر 2026 — المساعد الذكي», 40,289,675 bytes,
MD5 8ac375801f05820b814a124b2b37523e, same cert e4f45c93…88b127, dex has
المساعد الذكي/الاستوديو/ملاحظاتي/خريطة ذهنية + سؤال وجواب بين الطلاب kept,
zero Quran folder name, no GEMINI key (AIza in dex = public Firebase
client key in Push.kt since v2.1), d8 log clean. Previous backed up as
app-debug-2026-12-13-stats.apk. Copied to
~/workspace/your_files/Maktaba-Alruwad.apk. Admin app untouched.
NOT device-tested: Ahmed's HONOR X7c is the real test (sources pick,
instructions, chat citation quality, studio tools, mindmap tree).

## 2026-12-14: v2.4 bot content + media player + native quizzes (student)
All @bsayer6bot content transferred to Drive and catalogued: 324 -> 464
files. Third secondary new categories: حلول الامتحانات 55, المذكرات +19
(39 total, incl ملخص Grammar), أوراق عمل وقوانين 12, القصائد المنشدة 12
audio, صوتيات 9 audio, فيديوهات 26 (21 mp4 + 5 شرح تشغيل الاختبارات
jpg; wrong duplicate «بودكاست ريان هشام 98.3» excluded, correct file
pending), أدلة وجداول 6. First secondary replaced with 11 bot books.
Catalog backup catalog-v2.3.json; zero Quran folder as item (stats.excluded
+ source.note only), no dup drive ids.
Media: mimeType routing (pdf reader unchanged; audio/video MediaScreen
download-then-ExoPlayer media3 1.4.1 AARs copied from ruwad-player,
custom controls, no media3-ui; image viewer). Downloader generalized
(%PDF only for PDFs).
«اختبر نفسك» inside each grade in المكتبة: grade->subject; third
secondary imported sets from assets/quizzes.json (placeholder empty at
first build, real extracted data to be swapped + rebuild), other grades
AI-saved/bank questions by subject, empty states, no external links.
Cloud merge: maktaba_quizzes/questions fetched+cached, cloud replaces/
adds/hides bundled; silent pre-migration.
JDK 17 wiped again; now persistent at tools/jdk/jdk-17.0.21.1+2
(export JAVA_HOME/PATH before build). v2.4/vc15 label «بناء 14 ديسمبر
2026 — محتوى البوت والوسائط», 43,124,172 bytes, MD5
075ddd0d22aca743bb45dd44bcd7005e, same keystore. Previous backed up
app-debug-2026-12-13-v2.3.apk. NOT device-tested; NOT published
(GitHub/سودان ستور await Ahmed approval + quizzes data + correct podcast).
v2.4 FINAL-for-test 2026-12-14: quizzes.json merged 19 sets/405 questions
(physics 4, biology, Treasure Island, islamic 13; source links stripped),
43,140,556 bytes, MD5 eaab56d02fa0c62d300f75bdd19b5147, vc15, same keystore.
Seed SQL ~/workspace/maktaba-cloud/seed-quizzes-so-far.sql (uuid5 stable ids,
idempotent) — run after migration-2026-12-14; future sets added via new seed
or admin app, reach students by cloud merge, no app update. build_apk.sh now
falls back to persistent tools/jdk when /usr/lib/jvm wiped.

## 2026-12-14 v2.4.1/vc16 — library by stage→grade→subject
Ahmed: browse تبويب بالمرحلة ثم الصف ثم المادة, bot-like order.
tools/annotate_subjects.py tags every catalog item subject+materialType
(463/463 mapped, 0 مواد أخرى; الدراسات الإسلامية separate from التربية
الإسلامية; poems→اللغة العربية, سورة النور audio→التربية الإسلامية,
chemistry videos→الكيمياء, motivational+شرح تشغيل الاختبارات→جرعات
تحفيزية, guides→أدلة وجداول المذاكرة last). Catalog.SUBJECT_ORDER/
TYPE_ORDER; LibraryScreen drill-down stage chips→grade chips→subject
cards (counts+type breakdown)→subject screen with type sections;
search flat across stage; اختبر نفسك card stays in grade. LibFile
.subject now annotated subject (AI/search benefit), typeLabel added;
cloud files take subject/materialType fields when present. Ids
unchanged. Build needs LANG=C.UTF-8 JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8.

## 2026-12-14 v2.4.2/vc17 — button screens everywhere
Ahmed: proper buttons/screens per level, harmonious. Library: 3 big
stage buttons → grade buttons → subject buttons (bot order, counts) →
classification buttons (الكتب الدراسية، الامتحانات السابقة وحلولها merged,
المذكرات، المُريحات، أوراق عمل وقوانين، القصائد المنشدة، صوتيات،
فيديوهات) → file list; breadcrumb + BackHandler level-up. «اختبر نفسك»
same flow stage→grade→subject→sets→player. Shared NavBigButton/
Breadcrumb/BookPickerButtons: question generator + flashcards generation
pickers converted from chips to stage→grade→subject→book button steps;
AI assistant source dialog gained stage→grade→subject browse buttons.
Plan screen has no grade division; Notebook sources are downloaded-file
checkboxes (no stage division) — audited, left as-is.
Media: routing verified (mimeType audio 21/video 21/image 5 in catalog,
openRoute media/{id}, MediaScreen ExoPlayer download-then-play «تنزيل
وتشغيل»); media cards now show visible ▶ «تشغيل» chip even before
download. 43,230,668 bytes, MD5 e41e646bbb8bb97cc613e3d219a5b8c5,
same keystore, v2.4.1 backed up. Dex: new strings present, zero
«القرآن الكريم كاملاً», zero QuizBot. NOT device-tested.

## 2026-12-14 v2.4.3/vc18 — category folders then subjects
Ahmed: subject→classification was «بعيدة». Library now: 3 stage buttons →
grade buttons → CATEGORY folders (الكتب الدراسية، الامتحانات السابقة
وحلولها، المذكرات، المُريحات، أوراق عمل وقوانين، القصائد المنشدة،
صوتيات، فيديوهات، أدلة وجداول، جرعات تحفيزية — present only, counts) →
subject folders inside category → files (merged exams keep type
subsections). جرعات تحفيزية matched by subject and excluded from
فيديوهات to avoid duplicates. Fixed catalog: 12 sung poems materialType
was الكتاب الدراسي → القصائد المنشدة. Quizzes flow unchanged
(stage→grade→subject), other pickers unchanged, media ▶ unchanged.
43,230,668 bytes, MD5 f096a0fdc22be62f71039acc33e4c367, same keystore,
v2.4.2 backed up. Dex: new strings present, zero Quran folder, zero
QuizBot. NOT device-tested.

## 2026-12-14 v2.4.4/vc19 — PENDING, do not deliver yet
Ahmed: accumulate edits into one later build. Fix: «اختبر نفسك» subject
list was built from all catalog file subjects, so جرعات تحفيزية and
أدلة وجداول appeared with no questions. Now subjectSets filters to
subjects with ≥1 playable set (bundled/cloud/generated/bank); bundled
sets also playable-filtered. Library categories already present-only.
Built locally app-debug.apk 43,234,764 bytes MD5
b642271b06f367878d1cca24da48140e, same keystore, dex zero Quran/QuizBot.
NOT copied to your_files; awaiting literary-section subjects + باقي
المذكرات content, then finalize one build on Ahmed's go.

## 2026-12-15 v2.5/vc21 — FINAL complete build
All 59 QuizBot quizzes extracted natively (Islamic 22, Arabic 31, Physics 4,
Biology 1, Treasure Island 1) = 1,322 questions merged into assets/quizzes.json
(source links stripped). Catalog 914 files (bot + literary section + معاً لنيل
العلا school content, medical course excluded). APK 43,292,108 bytes MD5
3e7a2c3399d2b1ff13132e9fb240cc4f, same keystore, dex zero Quran folder/QuizBot,
classifications present. Delivered your_files/Maktaba-Alruwad.apk, backup
app-debug-2026-12-15-v2.5.apk. Windows zip rebuilt with new catalog/quizzes:
183,947,389 bytes MD5 0a6bf30f742b893d6e677e5c704b61c4. NOT device-tested.

## 2026-12-15 v2.6.0/vc23 — SAME-VERSION REPLACEMENT (admin-plus wiring)
Ahmed had not downloaded v2.6.0 yet, so version stayed 2.6.0/vc23.
Wired student side of admin v1.8: data/EventTracking.kt fire-and-forget
RPC maktaba_track_event (4s timeout, silent 404 pre-migration, no
device/user ids, no raw search text) — download counted in
Downloader.download only after a real successful download (already-
downloaded valid file not counted); search counted by distinct subjects
of first 20 results (library live search debounced 1.5s + session
dedupe by hash; full-text search on explicit run only). CloudSync now
fetches maktaba_daily_schedule (day>=today Africa/Khartoum, limit 90,
cached in cloud_cache.json daily_schedule); today's row (if approved/
playable) beats pinned daily_question_id, else pin/rotation fallback;
404/offline silent. Combined one-run migration prepared (NOT applied):
~/workspace/maktaba-admin/supabase/migration-2026-12-15-combined.sql
(admin-plus + student-backups) + ~/workspace/maktaba-cloud/
APPLY-COMBINED-2026-12-15-AR.md. APK 43,427,246 bytes MD5
07b115559357a3664004c65801e1233b, same cert e4f45c93…88b127, dex has
maktaba_track_event + maktaba_daily_schedule, zero Quran folder in dex
(catalog 914, phrase only in stats.excluded/source note), d8 clean.
Replaced your_files/Maktaba-Alruwad.apk + app-debug-2026-12-15-v2.6.0.apk.
NOT device-tested; counters/calendar activate only after combined
migration is applied.

## 2026-12-15 v2.7.0/vc25 — mock exam + focus + glossary + bulk download + targeted push
Ahmed approved all suggestions except leaderboard/challenges (NOT built).
Student v2.7.0/vc25, label «الإصدار 2.7.0 — امتحان محاكاة بزمن + وضع
التركيز + قاموس المصطلحات + تنزيل الكل», same keystore cert
e4f45c93…88b127, catalog 914, quizzes 59/1322, dex zero
«القرآن الكريم كاملاً», d8 clean, 43,873,710 bytes, MD5
abdfac8b7151e8fa0b352bdbad8618f4. Delivered
your_files/Maktaba-Alruwad.apk + backup app-debug-2026-12-15-v2.7.0.apk
(v2.6.1 backed up). NO new migration needed from student side.
- امتحان محاكاة كامل بزمن (ui/MockExamScreen.kt, route "exam", old
  ExamScreen deleted): grade (all 12) + subject or كل المواد, count
  10/20/30/50, duration 10–90min; pool = bundled/cloud quizzes +
  generated sets + approved bank, deduped by text, honest empty state
  per grade; countdown + auto-submit on timeout, question-number
  navigator, submit confirm if unanswered; instant correction,
  per-subject + per-topic (set title) error analysis, weak topics,
  per-question review (mine/correct/explanation, أخطائي بس filter),
  WhatsApp share. Records per-subject ExamResult (feeds
  subjectAccuracy/weakSubjects/smart plan) + Store.topicStats
  (recordTopicResult/weakTopics, shown in خطتي المراجعة الذكية).
  Entry: home quick action, الأسئلة chip, top menu, المزيد.
- وضع التركيز (ui/FocusScreen.kt, route "focus", fullscreen):
  Pomodoro 25/5 default, adjustable (chips + ±), task label, ring
  timer (end-timestamp based), pause/resume/reset/skip break,
  sessions today/total + dots (Store focusSessions), keep-awake
  optional (FLAG_KEEP_SCREEN_ON), completion tone + notification
  optional (channel focus_timer). Entry: home quick action, خطتي
  card, top menu, المزيد. Settings persisted + in cloud backup keys.
- قاموس مصطلحات (data/Glossary.kt 176 curriculum terms + ui/
  GlossarySheet.kt): reader bottom-bar «قاموس المصطلحات» button;
  page terms from extracted/cached page text (extract/OCR only on
  explicit tap), tappable page words, free search + suggestions,
  local definition+example offline; not-found -> CloudAi explain
  (maktaba-ai, page context) with honest offline error. Reader is a
  bitmap pager so no native text selection — tappable words are the
  tap-a-term path.
- تنزيل الكل (ui/BulkDownload.kt): card on category-folder screen
  (whole category) + subject-files screen; confirm dialog with
  pending count/total size + mobile-data warning ≥50MB + largest
  file ≥100MB; sequential download, byte-weighted overall progress,
  pause/resume/cancel (Downloader.DownloadControl checks in read
  loop, tmp deleted on cancel), skip already-downloaded, failure
  summary + retry-failed; manager scope survives navigation.
  Downloader.download signature: control param BEFORE onProgress
  (trailing-lambda callers).
- Targeted notifications wiring (admin v1.9): Store.studentStage/
  studentGrade (picker: home prompt card until set + المزيد «صفي
  ومرحلتي»); data/Targeting.kt maps Arabic names/codes to
  stage_primary/middle/secondary + grade_p1..p6/m1..m3/s1..s3;
  Push.syncSubscription subscribes announcements + own stage/grade
  topics and unsubscribes all other targeted topics (old grade on
  change; all off when notifications toggle off); called on startup,
  toggle change, profile change, onNewToken. Announcements parse
  optional target_stage/target_grade (absent pre-migration = empty
  = show all); filtered in home AnnouncementCard, unseen badge
  (MainActivity), NewContent badge/notification, and foreground FCM
  display (data target_*). Values accepted as codes or Arabic names.
NOT device-tested: Ahmed's HONOR X7c is the real test (exam timer,
focus tone/notification/keep-awake, glossary page terms, bulk
pause/cancel on real downloads, topic subscription after setting
grade). Targeted push end-to-end also needs admin-v19 migration +
maktaba-push redeploy (admin side).
