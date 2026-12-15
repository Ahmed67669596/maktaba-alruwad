// maktaba-push — Supabase Edge Function: إشعارات فورية (FCM Push) لمكتبة الروّاد.
//
// تطبيق الأدمن يرسل الإعلان أولاً عبر RPC الإعلانات (maktaba_admin_upsert_announcement)،
// ثم يستدعي هذه الدالة لتدفع إشعاراً فورياً لكل الطلاب المشتركين في موضوع
// «announcements» حتى والتطبيق مقفول. الدالة تتحقق من رمز الأدمن على الخادم
// قبل أي إرسال، ومفتاح حساب خدمة Firebase يعيش في أسرار Supabase فقط —
// لا مفتاح أبداً داخل التطبيق أو المحادثة.
//
// الأسرار (Supabase Dashboard → Edge Functions → Secrets):
//   FCM_SERVICE_ACCOUNT (إلزامي للتفعيل) — JSON حساب خدمة Firebase كاملاً
//     في سر واحد. يُنشأ من Firebase Console → Project settings →
//     Service accounts → Generate new private key، ويلصقه أحمد بنفسه.
//   SUPABASE_URL / SUPABASE_ANON_KEY — يحقنهما Supabase تلقائياً في الدوال.
//
// التحقق من الرمز: دالة maktaba_check_code نفسها غير ممنوحة لـ anon
// (revoke في الترحيل)، لذا نتحقق عبر RPC أدمن قراءة-فقط ممنوحة لـ anon
// وتستدعي maktaba_check_code داخلياً: maktaba_admin_list_announcements.
// رمز خاطئ => خطأ من PostgREST => نرفض ولا نرسل شيئاً أبداً.
//
// العقد: POST JSON { adminCode, title, body?, type?: "announcement"|"book" }
// الرد:  { ok:true, messageId }
// الخطأ: { ok:false, error:"no_key"|"bad_code"|"bad_request"|"quota"|"upstream", message }

export interface PushEnv {
  serviceAccountJson?: string;
  supabaseUrl?: string;
  anonKey?: string;
}

const TOPIC = "announcements";
// مواضيع الاستهداف المسموحة فقط (v1.9): مرحلة أو صف — أي قيمة
// أخرى تُرفض حتى لا يُدفع لموضوع عشوائي.
const TOPIC_PATTERN =
  /^(announcements|stage_(primary|middle|secondary)|grade_[pms][1-6])$/;
export function validTopic(topic: string): boolean {
  return TOPIC_PATTERN.test(topic);
}
const PROJECT_ID = "maktaba-alruwad";
const CHANNEL_ID = "new_content"; // قناة «محتوى جديد» في تطبيق الطلاب
const TYPES = ["announcement", "book"];
const MAX_TITLE = 120;
const MAX_BODY = 500;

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
const RATE_LIMIT = 20;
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

// ---------- التحقق من رمز الأدمن على الخادم ----------

/**
 * يعيد true إن كان الرمز صحيحاً. يستدعي RPC أدمن قراءة-فقط تتحقق من
 * الرمز داخلياً (maktaba_check_code غير ممنوحة لـ anon مباشرة).
 * أي فشل غير «رمز خاطئ» يُرمى كخطأ upstream حتى لا نرسل على الشك.
 */
export async function verifyAdminCode(
  env: PushEnv,
  adminCode: string,
  fetchFn: typeof fetch,
): Promise<boolean> {
  const base = (env.supabaseUrl ?? "").replace(/\/+$/, "");
  const res = await fetchFn(`${base}/rest/v1/rpc/maktaba_admin_list_announcements`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      apikey: env.anonKey ?? "",
      Authorization: `Bearer ${env.anonKey ?? ""}`,
    },
    body: JSON.stringify({ p_code: adminCode }),
  });
  if (res.ok) return true;
  let msg = "";
  try {
    msg = String((await res.json())?.message ?? "");
  } catch { /* جسم غير JSON */ }
  if (/invalid admin code|admin code not set/i.test(msg)) return false;
  throw new Error(`verify rpc ${res.status}`);
}

// ---------- OAuth2 من حساب الخدمة (JWT RS256 عبر WebCrypto) ----------

interface ServiceAccount {
  client_email: string;
  private_key: string;
  project_id?: string;
  token_uri?: string;
}

export function parseServiceAccount(raw: string): ServiceAccount | null {
  try {
    const o = JSON.parse(raw);
    if (!o || typeof o !== "object") return null;
    const email = String(o.client_email ?? "").trim();
    const key = String(o.private_key ?? "").trim();
    if (!email || !key.includes("PRIVATE KEY")) return null;
    return {
      client_email: email,
      private_key: key,
      project_id: typeof o.project_id === "string" && o.project_id ? o.project_id : PROJECT_ID,
      token_uri: typeof o.token_uri === "string" && o.token_uri
        ? o.token_uri
        : "https://oauth2.googleapis.com/token",
    };
  } catch {
    return null;
  }
}

function b64url(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64urlText(text: string): string {
  return b64url(new TextEncoder().encode(text));
}

/** توقيع JWT لحساب الخدمة (RS256) — يُختبر محلياً بمفتاح مولّد. */
export async function signServiceJwt(
  sa: ServiceAccount,
  nowSec: number = Math.floor(Date.now() / 1000),
): Promise<string> {
  const header = b64urlText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64urlText(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: sa.token_uri,
    iat: nowSec,
    exp: nowSec + 3600,
  }));
  const pem = sa.private_key
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8",
    der.buffer as ArrayBuffer,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(`${header}.${claims}`),
  );
  return `${header}.${claims}.${b64url(new Uint8Array(sig))}`;
}

// كاش توكن الوصول داخل عمر الدالة (يُجدَّد قبل الانتهاء بدقيقة)
let tokenCache: { token: string; expMs: number; email: string } | null = null;

async function accessToken(
  sa: ServiceAccount,
  fetchFn: typeof fetch,
): Promise<string> {
  const now = Date.now();
  if (tokenCache && tokenCache.email === sa.client_email && tokenCache.expMs > now + 60000) {
    return tokenCache.token;
  }
  const assertion = await signServiceJwt(sa);
  const res = await fetchFn(sa.token_uri as string, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }).toString(),
  });
  if (!res.ok) throw new Error(`token ${res.status}`);
  const data: any = await res.json().catch(() => null);
  const token = String(data?.access_token ?? "");
  if (!token) throw new Error("token empty");
  const ttl = Number(data?.expires_in ?? 3600);
  tokenCache = { token, expMs: now + ttl * 1000, email: sa.client_email };
  return token;
}

// ---------- رسالة FCM HTTP v1 ----------

export function buildFcmPayload(
  title: string, body: string, type: string, topic: string = TOPIC,
): unknown {
  return {
    message: {
      topic,
      notification: { title, body },
      data: { type },
      android: {
        priority: "high",
        notification: {
          channel_id: CHANNEL_ID,
          icon: "ic_book",
          color: "#2EE66B",
        },
      },
    },
  };
}

// ---------- المعالج الرئيسي ----------

export async function handleRequest(
  req: Request,
  env: PushEnv,
  fetchFn: typeof fetch = fetch,
): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { headers: CORS });
  if (req.method !== "POST") return fail("bad_request", 405, "POST فقط.");
  const ip = (req.headers.get("x-forwarded-for") ?? "unknown").split(",")[0].trim();
  if (rateLimited(ip)) return fail("quota", 429, "طلبات كثيرة — انتظر قليلاً ثم حاول.");

  let bodyIn: any;
  try {
    bodyIn = await req.json();
  } catch {
    return fail("bad_request", 400, "JSON غير صالح.");
  }
  const adminCode = typeof bodyIn?.adminCode === "string" ? bodyIn.adminCode : "";
  const title = typeof bodyIn?.title === "string" ? bodyIn.title.trim() : "";
  const body = typeof bodyIn?.body === "string" ? bodyIn.body.trim() : "";
  const type = typeof bodyIn?.type === "string" && bodyIn.type ? bodyIn.type : "announcement";
  const topic = typeof bodyIn?.topic === "string" && bodyIn.topic
    ? bodyIn.topic : TOPIC;
  if (!adminCode) return fail("bad_code", 403, "رمز الأدمن مطلوب.");
  if (!title) return fail("bad_request", 400, "title فارغ.");
  if (title.length > MAX_TITLE || body.length > MAX_BODY) {
    return fail("bad_request", 400, "العنوان أو النص أطول من المسموح.");
  }
  if (!TYPES.includes(type)) return fail("bad_request", 400, "type غير معروف.");
  if (!validTopic(topic)) return fail("bad_request", 400, "topic غير مسموح.");

  if (!env.supabaseUrl || !env.anonKey) {
    return fail("upstream", 502, "إعدادات الدالة ناقصة — حاول لاحقاً.");
  }

  // ١) التحقق من رمز الأدمن قبل أي شيء آخر — رمز خاطئ لا يرسل أبداً.
  let codeOk = false;
  try {
    codeOk = await verifyAdminCode(env, adminCode, fetchFn);
  } catch {
    return fail("upstream", 502, "تعذّر التحقق من رمز الأدمن — حاول لاحقاً.");
  }
  if (!codeOk) return fail("bad_code", 403, "رمز الأدمن غير صحيح.");

  // ٢) مفتاح FCM: غائب حتى يلصقه أحمد في أسرار Supabase بنفسه.
  const rawSa = (env.serviceAccountJson ?? "").trim();
  if (!rawSa) {
    return fail("no_key", 503, "الإشعارات الفورية غير مفعّلة بعد (لا مفتاح FCM).");
  }
  const sa = parseServiceAccount(rawSa);
  if (!sa) return fail("upstream", 502, "إعدادات FCM غير صالحة — راجع سر حساب الخدمة.");

  // ٣) توكن OAuth ثم إرسال FCM v1 لموضوع announcements.
  let token: string;
  try {
    token = await accessToken(sa, fetchFn);
  } catch {
    return fail("upstream", 502, "تعذّر الحصول على توكن Firebase — راجع مفتاح حساب الخدمة.");
  }
  let res: Response;
  try {
    res = await fetchFn(
      `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify(buildFcmPayload(title, body, type, topic)),
      },
    );
  } catch {
    return fail("upstream", 502, "تعذّر الاتصال بخدمة الإشعارات — حاول لاحقاً.");
  }
  if (!res.ok) {
    return fail("upstream", 502, `خطأ من خدمة الإشعارات (${res.status}).`);
  }
  const data: any = await res.json().catch(() => null);
  return json({ ok: true, messageId: String(data?.name ?? ""), topic });
}

// نقطة دخول Supabase Edge Runtime (تُتجاهل عند الاختبار في Node)
const deno = (globalThis as any).Deno;
if (deno?.serve && deno?.env?.get) {
  deno.serve((req: Request) =>
    handleRequest(req, {
      serviceAccountJson: deno.env.get("FCM_SERVICE_ACCOUNT") || "",
      supabaseUrl: deno.env.get("SUPABASE_URL") || "",
      anonKey: deno.env.get("SUPABASE_ANON_KEY") || "",
    })
  );
}
