// maktaba-ai — Supabase Edge Function: ذكاء اصطناعي سحابي حقيقي لمكتبة الشهادة.
//
// التطبيق يرسل مقتطفاً من نص الكتاب (المستخرج محلياً على جهاز الطالب)،
// والدالة تستدعي نموذجاً لغوياً (Google Gemini افتراضياً عبر واجهة
// OpenAI-compatible) بمفتاح محفوظ في أسرار Supabase فقط — لا مفتاح
// أبداً داخل التطبيق. عند غياب المفتاح تعيد error:"no_key" فيرجع
// التطبيق بصمت للوضع المحلي.
//
// الأسرار (Supabase Dashboard → Edge Functions → Secrets):
//   GEMINI_API_KEY  (إلزامي للتفعيل) — مفتاح مجاني من aistudio.google.com/apikey
//   GEMINI_MODEL    (اختياري) — افتراضياً gemini-3.5-flash-lite
//   LLM_BASE_URL    (اختياري) — لتبديل المزوّد (Groq/OpenRouter) دون تغيير كود
//   LLM_API_KEY / LLM_MODEL (اختياري) — بدائل عامة للمفتاح/النموذج
//
// العقد: POST JSON { mode, text, question?, bookTitle?, subject?, grade?, count?,
//                    instructions?, history?, sources? }
//   mode: summary|explain|questions|ask|flashcards (منشورة)
//         chat|study_guide|mindmap|faq|timeline|briefing (مساحة «المساعد الذكي»
//         على نمط NotebookLM — تحتاج إعادة نشر هذه النسخة؛ التطبيق يركّب
//         الطلب نفسه عبر ask/summary حتى تُعاد إعادة النشر)
//   instructions: تعليمات الطالب عن أسلوب الإجابة (لا تتجاوز قاعدة المصادر)
//   history: [{role:"user"|"assistant", content}] لسجل المحادثة (chat)
//   sources: أسماء الكتب المحددة كمصادر
// الرد:  { ok:true, mode, result } أو { ok:true, mode:"questions", questions:[...] }
//        أو { ok:true, mode:"flashcards", cards:[{front, back}] }
//        أو { ok:true, mode:"mindmap", result, mindmap:{title, children:[...]} }
// الخطأ: { ok:false, error:"no_key"|"quota"|"bad_request"|"upstream", message }

export interface AiEnv {
  apiKey?: string;
  model?: string;
  baseUrl?: string;
}

export interface AiQuestion {
  question: string;
  options: string[];
  correctIndex: number;
  explanation: string;
}

export interface AiFlashcard {
  front: string;
  back: string;
}

type Mode =
  | "summary" | "explain" | "questions" | "ask" | "flashcards"
  | "chat" | "study_guide" | "mindmap" | "faq" | "timeline" | "briefing";
const MODES: Mode[] = [
  "summary", "explain", "questions", "ask", "flashcards",
  "chat", "study_guide", "mindmap", "faq", "timeline", "briefing",
];

export interface AiMindNode {
  title: string;
  children: AiMindNode[];
}

export interface AiHistoryMessage {
  role: string;
  content: string;
}
const MAX_TEXT_CHARS = 24000;
const DEFAULT_MODEL = "gemini-3.5-flash-lite";
const DEFAULT_BASE_URL =
  "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";

const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS, "Content-Type": "application/json; charset=utf-8" },
  });
}

function fail(error: string, status: number, message: string): Response {
  return json({ ok: false, error, message }, status);
}

// ---------- حدّ معدل بسيط لكل IP (أفضل جهد داخل Edge runtime) ----------
const RATE_LIMIT = 30;
const RATE_WINDOW_MS = 10 * 60 * 1000;
const hits = new Map<string, number[]>();

export function rateLimited(ip: string, now: number = Date.now()): boolean {
  const arr = (hits.get(ip) ?? []).filter((t) => now - t < RATE_WINDOW_MS);
  if (arr.length >= RATE_LIMIT) {
    hits.set(ip, arr);
    return true;
  }
  arr.push(now);
  hits.set(ip, arr);
  if (hits.size > 5000) hits.clear(); // حماية ذاكرة بسيطة
  return false;
}

// ---------- البرومبتات (عربي، مقيّدة بنص الكتاب فقط) ----------

const SYSTEM =
  "أنت مساعد مذاكرة لطالب شهادة سودانية. أجب بالعربية الفصحى البسيطة الواضحة. " +
  "اعتمد فقط وفقط على نص الكتاب المرفق — لا تضف معلومات من خارج النص أبداً. " +
  "إذا وردت علامات صفحات مثل [صفحة 12] في النص، اذكر رقم الصفحة عند الاستشهاد. " +
  "إن لم تجد الإجابة في النص قل ذلك صراحة بدل التخمين.";

export function buildMessages(
  mode: Mode,
  text: string,
  question: string,
  meta: { bookTitle?: string; subject?: string; grade?: string },
  count: number,
  opts: { instructions?: string; history?: AiHistoryMessage[]; sources?: string[] } = {},
): { role: string; content: string }[] {
  const ctx = [
    meta.bookTitle ? `الكتاب: ${meta.bookTitle}` : "",
    meta.subject ? `المادة: ${meta.subject}` : "",
    meta.grade ? `الصف: ${meta.grade}` : "",
    opts.sources && opts.sources.length
      ? `المصادر المحددة: ${opts.sources.join("، ")}`
      : "",
  ].filter(Boolean).join(" | ");
  const head = (ctx ? ctx + "\n\n" : "") +
    "مقاطع المصادر (كل مقطع مسبوق بـ[اسم الكتاب — صفحة N]):\n\"\"\"\n" + text + "\n\"\"\"\n\n";
  const cite = "استشهد بصيغة [اسم الكتاب — صفحة N] عند كل معلومة. ";
  let task: string;
  switch (mode) {
    case "summary":
      task = question
        ? `المطلوب: ${question}\nاعتمد على النص أعلاه فقط، ونظّم النتيجة بعناوين ونقاط واضحة، واختم بـ«أهم النقاط» و«مصطلحات مهمة» إن وُجدت في النص.`
        : "المطلوب: ملخص منظّم للنص أعلاه بعناوين فرعية ونقاط، ثم قسم «أهم النقاط» (٣–٦ نقاط)، ثم «مصطلحات مهمة» مع تعريف موجز لكل مصطلح من النص نفسه. لا تضف شيئاً من خارج النص.";
      break;
    case "explain":
      task = question
        ? `المطلوب: اشرح «${question}» شرحاً مبسطاً خطوة بخطوة اعتماداً على النص أعلاه فقط، مع مثال واحد من النص أو قريب منه، واذكر الصفحة إن وردت علامتها. إن لم يرد الموضوع في النص فقل ذلك صراحة.`
        : "المطلوب: اشرح النص أعلاه شرحاً مبسطاً خطوة بخطوة كأنك تشرح لطالب أول مرة يقرأ الدرس، مع أمثلة من النص نفسه، واذكر الصفحة إن وردت علامتها.";
      break;
    case "ask":
      task = `سؤال الطالب: ${question}\nأجب من النص أعلاه فقط إجابة مباشرة ومختصرة، واذكر رقم الصفحة إن وردت علامتها. إن لم تكن الإجابة في النص فقل صراحة: «هذا غير مذكور في النص المحدد».`;
      break;
    case "questions":
      task =
        `المطلوب: أنشئ ${count} سؤال اختيار من متعدد من النص أعلاه فقط، أسئلة متماسكة ومتنوعة الصعوبة تقيس الفهم لا الحفظ الحرفي. ` +
        "لكل سؤال ٤ خيارات معقولة متقاربة، واحد منها صحيح فقط، وشرح قصير لسبب صحة الإجابة من النص. " +
        "أعد JSON فقط دون أي نص قبله أو بعده، بهذا الشكل بالضبط:\n" +
        '{"questions":[{"question":"...","options":["...","...","...","..."],"correctIndex":0,"explanation":"..."}]}';
      break;
    case "chat":
      task = `سؤال الطالب: ${question}\nأجب من مقاطع المصادر أعلاه فقط، و${cite}` +
        "إن لم تكن الإجابة في المقاطع فقل صراحة: «هذا غير مذكور في مصادرك المحددة». " +
        "راعِ سجل المحادثة السابق إن وُجد (الضمائر والمتابعات).";
      break;
    case "study_guide":
      task = "المطلوب: دليل مذاكرة من المقاطع أعلاه فقط: ١) المفاهيم الأساسية وشرحها، " +
        "٢) التعريفات المهمة كما وردت، ٣) العلاقات والمقارنات، " +
        "٤) نقاط يُحتمل أن تأتي في الامتحان مع سبب أهميتها من النص، " +
        `٥) أسئلة مراجعة سريعة بإجاباتها. نظّمه بعناوين ونقاط، و${cite}`;
      break;
    case "mindmap":
      task = "المطلوب: خريطة ذهنية من المقاطع أعلاه فقط. " +
        "أعد JSON فقط دون أي نص قبله أو بعده، بهذا الشكل بالضبط:\n" +
        '{"title":"الموضوع الرئيسي","children":[{"title":"فرع","children":[{"title":"نقطة"}]}]}\n' +
        "٤–٧ فروع رئيسية، ولكل فرع ٢–٥ نقاط قصيرة من النص، واذكر الصفحة داخل " +
        "عنوان النقطة إن أمكن مثل «النقطة [صفحة 12]».";
      break;
    case "faq":
      task = "المطلوب: قائمة أسئلة شائعة (٨–١٢ سؤالاً) كما يسألها الطلاب عن هذا " +
        `المحتوى، كل سؤال بصيغة «س:» وإجابته «ج:» من المقاطع أعلاه فقط، و${cite}`;
      break;
    case "timeline":
      task = "المطلوب: خط زمني من المقاطع أعلاه فقط: كل حدث أو تاريخ مذكور مرتباً " +
        `من الأقدم للأحدث بصيغة «التاريخ/الفترة — الحدث»، و${cite}` +
        "إن لم توجد تواريخ أو أحداث مرتبة فقل ذلك صراحة واذكر تسلسل الموضوعات كما وردت.";
      break;
    case "briefing":
      task = "المطلوب: تقرير موجز من المقاطع أعلاه فقط: «الخلاصة في سطرين»، ثم " +
        `«أهم الأفكار والأدلة» بنقاط، و${cite}` +
        "ثم «ما يجب أن يتذكره الطالب» و«نقاط تحتاج مراجعة».";
      break;
    case "flashcards":
      task =
        `المطلوب: أنشئ ${count} بطاقة حفظ (flashcards) من النص أعلاه فقط، تغطي أهم المصطلحات والحقائق والعلاقات في النص. ` +
        (question ? `${question}\n` : "") +
        "وجه البطاقة (front): سؤال قصير أو مصطلح واحد فقط، بصيغ متنوعة مثل: «عرّف: …»، «علّل: …»، «اذكر …»، «ما الفرق بين … و…؟». " +
        "ظهر البطاقة (back): إجابة أو تعريف موجز من النص نفسه في سطر أو سطرين، واذكر رقم الصفحة إن وردت علامتها مثل [صفحة 12]. " +
        "لا تكرر البطاقات ولا تضف شيئاً من خارج النص. " +
        "أعد JSON فقط دون أي نص قبله أو بعده، بهذا الشكل بالضبط:\n" +
        '{"cards":[{"front":"...","back":"..."}]}';
      break;
  }
  // تعليمات الطالب عن الأسلوب فقط — لا تتجاوز أبداً قاعدة الاعتماد على المصادر.
  const system = opts.instructions
    ? SYSTEM + " تعليمات الطالب عن أسلوب الإجابة (التزم بها ما لم تتعارض مع " +
      "الاعتماد على النص فقط): " + opts.instructions
    : SYSTEM;
  const history = (opts.history ?? [])
    .filter((m) => (m.role === "user" || m.role === "assistant") && m.content)
    .slice(-12)
    .map((m) => ({ role: m.role, content: m.content.slice(0, 2000) }));
  return [
    { role: "system", content: system },
    ...history,
    { role: "user", content: head + task },
  ];
}

// ---------- تحقق أسئلة JSON ----------

export function parseQuestions(raw: string): AiQuestion[] | null {
  if (!raw) return null;
  let s = raw.trim();
  // إزالة أسوار markdown إن وُجدت
  s = s.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "");
  const start = s.indexOf("{");
  const end = s.lastIndexOf("}");
  if (start < 0 || end <= start) return null;
  let obj: any;
  try {
    obj = JSON.parse(s.slice(start, end + 1));
  } catch {
    return null;
  }
  const arr = Array.isArray(obj) ? obj : obj.questions;
  if (!Array.isArray(arr) || arr.length === 0) return null;
  const out: AiQuestion[] = [];
  for (const q of arr) {
    if (!q || typeof q !== "object") return null;
    const question = String(q.question ?? q.text ?? "").trim();
    const options = Array.isArray(q.options)
      ? q.options.map((o: any) => String(o ?? "").trim())
      : [];
    const ci = q.correctIndex ?? q.correct_index ?? q.answer;
    const correctIndex = typeof ci === "number" ? ci : parseInt(String(ci), 10);
    const explanation = String(q.explanation ?? "").trim();
    if (!question) return null;
    if (options.length !== 4 || options.some((o: string) => !o)) return null;
    if (new Set(options).size !== 4) return null;
    if (!Number.isInteger(correctIndex) || correctIndex < 0 || correctIndex > 3) return null;
    out.push({ question, options, correctIndex, explanation });
  }
  return out.length ? out : null;
}

// ---------- تحقق بطاقات JSON ----------

export function parseFlashcards(raw: string): AiFlashcard[] | null {
  if (!raw) return null;
  let s = raw.trim();
  s = s.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "");
  const start = s.indexOf("{");
  const end = s.lastIndexOf("}");
  const arrStart = s.indexOf("[");
  let obj: any;
  try {
    // نقبل {"cards":[...]} أو مصفوفة مباشرة [...]
    obj = start >= 0 && (arrStart < 0 || start < arrStart)
      ? JSON.parse(s.slice(start, end + 1))
      : JSON.parse(s.slice(arrStart, s.lastIndexOf("]") + 1));
  } catch {
    return null;
  }
  const arr = Array.isArray(obj) ? obj : obj.cards;
  if (!Array.isArray(arr) || arr.length === 0) return null;
  const out: AiFlashcard[] = [];
  const seen = new Set<string>();
  for (const c of arr) {
    if (!c || typeof c !== "object") continue;
    const front = String(c.front ?? c.question ?? c.term ?? "").trim();
    const back = String(c.back ?? c.answer ?? c.definition ?? "").trim();
    if (!front || !back) continue;
    const key = front.replace(/\s+/g, " ");
    if (seen.has(key)) continue; // إزالة تكرار الوجوه
    seen.add(key);
    out.push({ front, back });
  }
  return out.length ? out : null;
}

// ---------- تحقق شجرة الخريطة الذهنية ----------

function mindNodeFrom(raw: any, depth: number): AiMindNode | null {
  if (!raw || typeof raw !== "object" || depth > 5) return null;
  const title = String(raw.title ?? raw.name ?? raw.label ?? "").trim().slice(0, 160);
  if (!title) return null;
  const kidsRaw = Array.isArray(raw.children) ? raw.children
    : Array.isArray(raw.nodes) ? raw.nodes : [];
  const children: AiMindNode[] = [];
  for (const c of kidsRaw.slice(0, 12)) {
    const node = mindNodeFrom(c, depth + 1);
    if (node) children.push(node);
  }
  return { title, children };
}

export function parseMindmap(raw: string): AiMindNode | null {
  if (!raw) return null;
  let s = raw.trim();
  s = s.replace(/^```(?:json)?\s*/i, "").replace(/\s*```$/, "");
  const start = s.indexOf("{");
  const end = s.lastIndexOf("}");
  if (start < 0 || end <= start) return null;
  let obj: any;
  try {
    obj = JSON.parse(s.slice(start, end + 1));
  } catch {
    return null;
  }
  const tree = mindNodeFrom(obj?.mindmap ?? obj, 0);
  return tree && tree.children.length ? tree : null;
}

// ---------- استدعاء النموذج ----------

async function callModel(
  env: Required<AiEnv>,
  messages: { role: string; content: string }[],
  temperature: number,
  maxTokens: number,
  fetchFn: typeof fetch,
): Promise<{ text?: string; error?: Response }> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 55000);
  let res: Response;
  try {
    res = await fetchFn(env.baseUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${env.apiKey}`,
      },
      body: JSON.stringify({
        model: env.model,
        messages,
        temperature,
        max_tokens: maxTokens,
      }),
      signal: ctrl.signal,
    });
  } catch {
    return { error: fail("upstream", 502, "تعذّر الاتصال بخدمة الذكاء الاصطناعي — حاول لاحقاً.") };
  } finally {
    clearTimeout(timer);
  }
  if (res.status === 429) {
    return { error: fail("quota", 429, "انتهت حصة الذكاء الاصطناعي مؤقتاً — حاول بعد قليل.") };
  }
  if (!res.ok) {
    return { error: fail("upstream", 502, `خطأ من خدمة الذكاء الاصطناعي (${res.status}).`) };
  }
  let data: any;
  try {
    data = await res.json();
  } catch {
    return { error: fail("upstream", 502, "رد غير مفهوم من خدمة الذكاء الاصطناعي.") };
  }
  const text = data?.choices?.[0]?.message?.content;
  if (typeof text !== "string" || !text.trim()) {
    return { error: fail("upstream", 502, "رد فارغ من خدمة الذكاء الاصطناعي.") };
  }
  return { text: text.trim() };
}

// ---------- المعالج الرئيسي ----------

export async function handleRequest(
  req: Request,
  envIn: AiEnv,
  fetchFn: typeof fetch = fetch,
): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { headers: CORS });
  if (req.method !== "POST") {
    return fail("bad_request", 405, "POST فقط.");
  }
  const ip = (req.headers.get("x-forwarded-for") ?? "unknown").split(",")[0].trim();
  if (rateLimited(ip)) {
    return fail("quota", 429, "طلبات كثيرة — انتظر قليلاً ثم حاول.");
  }

  let body: any;
  try {
    body = await req.json();
  } catch {
    return fail("bad_request", 400, "JSON غير صالح.");
  }
  const mode = body?.mode as Mode;
  if (!MODES.includes(mode)) {
    return fail("bad_request", 400, "mode غير معروف.");
  }
  const text = typeof body?.text === "string" ? body.text.trim() : "";
  if (!text) return fail("bad_request", 400, "text فارغ.");
  if (text.length > MAX_TEXT_CHARS) {
    return fail("bad_request", 400, `النص أطول من الحد المسموح (${MAX_TEXT_CHARS} حرف).`);
  }
  const question = typeof body?.question === "string" ? body.question.trim().slice(0, 1000) : "";
  if ((mode === "ask" || mode === "chat") && !question) {
    return fail("bad_request", 400, "question مطلوب في وضع ask/chat.");
  }
  const instructions = typeof body?.instructions === "string"
    ? body.instructions.trim().slice(0, 1000) : "";
  const history: AiHistoryMessage[] = Array.isArray(body?.history)
    ? body.history.slice(-12).map((m: any) => ({
        role: String(m?.role ?? ""),
        content: String(m?.content ?? "").slice(0, 2000),
      }))
    : [];
  const sources: string[] = Array.isArray(body?.sources)
    ? body.sources.slice(0, 10).map((x: any) => String(x ?? "").slice(0, 200)).filter(Boolean)
    : [];
  const countRaw = parseInt(String(body?.count ?? (mode === "flashcards" ? 20 : 5)), 10);
  const maxCount = mode === "flashcards" ? 40 : 20;
  const count = Number.isFinite(countRaw) ? Math.min(maxCount, Math.max(1, countRaw)) : 5;
  const meta = {
    bookTitle: typeof body?.bookTitle === "string" ? body.bookTitle.slice(0, 200) : undefined,
    subject: typeof body?.subject === "string" ? body.subject.slice(0, 100) : undefined,
    grade: typeof body?.grade === "string" ? body.grade.slice(0, 100) : undefined,
  };

  const env: Required<AiEnv> = {
    apiKey: envIn.apiKey ?? "",
    model: envIn.model || DEFAULT_MODEL,
    baseUrl: envIn.baseUrl || DEFAULT_BASE_URL,
  };
  if (!env.apiKey) {
    return fail("no_key", 503, "الذكاء السحابي غير مفعّل بعد (لا مفتاح API).");
  }

  const temperature =
    mode === "questions" || mode === "ask" || mode === "flashcards" || mode === "mindmap"
      ? 0.4 : 0.6;
  const maxTokens = mode === "questions" ? 3000
    : mode === "flashcards" || mode === "study_guide" ? 2500
    : mode === "summary" || mode === "briefing" ? 2000
    : mode === "explain" || mode === "faq" || mode === "timeline" ? 1600
    : mode === "mindmap" ? 1500
    : 1200; // ask | chat
  const messages = buildMessages(mode, text, question, meta, count,
    { instructions, history, sources });

  const first = await callModel(env, messages, temperature, maxTokens, fetchFn);
  if (first.error) return first.error;

  if (mode === "mindmap") {
    let tree = parseMindmap(first.text ?? "");
    if (!tree) {
      const retry = await callModel(
        env,
        [...messages, { role: "user", content: "الرد السابق لم يكن JSON صالحاً. أعد JSON فقط بالشكل المطلوب تماماً: {\"title\":\"...\",\"children\":[{\"title\":\"...\",\"children\":[{\"title\":\"...\"}]}]} دون أي نص إضافي." }],
        0.3,
        maxTokens,
        fetchFn,
      );
      if (retry.error) return retry.error;
      tree = parseMindmap(retry.text ?? "");
    }
    if (!tree) {
      return fail("upstream", 502, "تعذّر توليد خريطة ذهنية صالحة — حاول مرة أخرى.");
    }
    return json({ ok: true, mode, result: JSON.stringify(tree), mindmap: tree });
  }

  if (mode !== "questions" && mode !== "flashcards") {
    return json({ ok: true, mode, result: first.text });
  }

  if (mode === "flashcards") {
    let cards = parseFlashcards(first.text ?? "");
    if (!cards) {
      const retry = await callModel(
        env,
        [...messages, { role: "user", content: "الرد السابق لم يكن JSON صالحاً. أعد JSON فقط بالشكل المطلوب تماماً: {\"cards\":[{\"front\":\"...\",\"back\":\"...\"}]} دون أي نص إضافي." }],
        0.3,
        maxTokens,
        fetchFn,
      );
      if (retry.error) return retry.error;
      cards = parseFlashcards(retry.text ?? "");
    }
    if (!cards) {
      return fail("upstream", 502, "تعذّر توليد بطاقات صالحة — حاول مرة أخرى.");
    }
    return json({ ok: true, mode, cards: cards.slice(0, count) });
  }

  let questions = parseQuestions(first.text ?? "");
  if (!questions) {
    // إعادة واحدة مع تذكير صارم بصيغة JSON
    const retry = await callModel(
      env,
      [...messages, { role: "user", content: "الرد السابق لم يكن JSON صالحاً. أعد JSON فقط بالشكل المطلوب تماماً، ٤ خيارات لكل سؤال وcorrectIndex من ٠ إلى ٣." }],
      0.3,
      maxTokens,
      fetchFn,
    );
    if (retry.error) return retry.error;
    questions = parseQuestions(retry.text ?? "");
  }
  if (!questions) {
    return fail("upstream", 502, "تعذّر توليد أسئلة صالحة — حاول مرة أخرى.");
  }
  return json({ ok: true, mode, questions: questions.slice(0, count) });
}

// نقطة دخول Supabase Edge Runtime (تُتجاهل عند الاختبار في Node)
const deno = (globalThis as any).Deno;
if (deno?.serve && deno?.env?.get) {
  deno.serve((req: Request) =>
    handleRequest(req, {
      apiKey: deno.env.get("GEMINI_API_KEY") || deno.env.get("LLM_API_KEY") || "",
      model: deno.env.get("GEMINI_MODEL") || deno.env.get("LLM_MODEL") || "",
      baseUrl: deno.env.get("LLM_BASE_URL") || "",
    })
  );
}
