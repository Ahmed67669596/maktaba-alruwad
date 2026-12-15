// اختبار محلي لدالة maktaba-push بمحاكاة كاملة — node test.mjs
// لا مفتاح حقيقي: نولّد زوج مفاتيح RSA للاختبار ونحاكي PostgREST + OAuth + FCM.
import { handleRequest, buildFcmPayload, parseServiceAccount, signServiceJwt } from "./index.ts";

let pass = 0, fail = 0;
const ok = (name, cond) => { cond ? pass++ : fail++; console.log((cond ? "PASS" : "FAIL") + " " + name); };
let ipSeq = 0;
const req = (body) => new Request("http://x/maktaba-push", {
  method: "POST",
  headers: { "content-type": "application/json", "x-forwarded-for": `10.0.0.${++ipSeq}` },
  body: JSON.stringify(body),
});

// مفتاح RSA اختباري بصيغة PEM مثل حسابات خدمة Firebase
const pair = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true, ["sign", "verify"],
);
const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
const pemBody = Buffer.from(pkcs8).toString("base64").replace(/(.{64})/g, "$1\n");
const SA = {
  type: "service_account",
  project_id: "maktaba-alruwad",
  private_key: `-----BEGIN PRIVATE KEY-----\n${pemBody}\n-----END PRIVATE KEY-----\n`,
  client_email: "firebase-adminsdk@test.iam.gserviceaccount.com",
  token_uri: "https://oauth2.googleapis.com/token",
};
const ENV = {
  serviceAccountJson: JSON.stringify(SA),
  supabaseUrl: "https://kxnezhunnairckpjdtzg.supabase.co",
  anonKey: "anon-test",
};

// محاكاة الشبكة: تسجّل كل نداء وترد حسب الرابط
function mockNet({ codeOk = true, fcmStatus = 200 } = {}) {
  const calls = [];
  const fn = async (url, init = {}) => {
    calls.push({ url: String(url), init });
    const u = String(url);
    if (u.includes("/rest/v1/rpc/maktaba_admin_list_announcements")) {
      return codeOk
        ? new Response("[]", { status: 200 })
        : new Response(JSON.stringify({ message: "invalid admin code" }), { status: 400 });
    }
    if (u.includes("oauth2.googleapis.com/token")) {
      return new Response(JSON.stringify({ access_token: "tok-123", expires_in: 3600 }), { status: 200 });
    }
    if (u.includes("fcm.googleapis.com")) {
      return new Response(
        JSON.stringify(fcmStatus === 200 ? { name: "projects/maktaba-alruwad/messages/abc" } : { error: { status: "INVALID_ARGUMENT" } }),
        { status: fcmStatus },
      );
    }
    return new Response("?", { status: 500 });
  };
  fn.calls = calls;
  return fn;
}
const GOOD = { adminCode: "correct-code", title: "إعلان جديد", body: "نص الإعلان", type: "announcement" };

// parseServiceAccount
ok("parse SA ok", parseServiceAccount(JSON.stringify(SA))?.client_email === SA.client_email);
ok("parse SA garbage", parseServiceAccount("not json") === null);
ok("parse SA missing key", parseServiceAccount('{"client_email":"a@b"}') === null);
ok("parse SA default project", parseServiceAccount(JSON.stringify({ ...SA, project_id: "" }))?.project_id === "maktaba-alruwad");

// payload shape
const p = buildFcmPayload("عنوان", "نص", "book");
ok("payload topic", p.message.topic === "announcements");
ok("payload notification", p.message.notification.title === "عنوان" && p.message.notification.body === "نص");
ok("payload data type", p.message.data.type === "book");
ok("payload android high+channel", p.message.android.priority === "high" &&
  p.message.android.notification.channel_id === "new_content" &&
  p.message.android.notification.icon === "ic_book");

// JWT: claims + signature verifies with the public key
const jwt = await signServiceJwt(parseServiceAccount(JSON.stringify(SA)), 1700000000);
const [h, c, s] = jwt.split(".");
const claims = JSON.parse(Buffer.from(c, "base64url").toString());
ok("jwt claims", claims.iss === SA.client_email &&
  claims.scope === "https://www.googleapis.com/auth/firebase.messaging" &&
  claims.aud === "https://oauth2.googleapis.com/token" && claims.exp - claims.iat === 3600);
ok("jwt header", JSON.parse(Buffer.from(h, "base64url").toString()).alg === "RS256");
ok("jwt signature", await crypto.subtle.verify(
  "RSASSA-PKCS1-v1_5", pair.publicKey,
  Buffer.from(s, "base64url"), new TextEncoder().encode(`${h}.${c}`),
));

// happy path: verify -> token -> fcm, in order, correct URLs/headers
let net = mockNet();
let r = await handleRequest(req(GOOD), ENV, net);
let j = await r.json();
ok("happy ok", r.status === 200 && j.ok && j.messageId.includes("messages/abc"));
ok("happy call order", net.calls.length === 3 &&
  net.calls[0].url.includes("rpc/maktaba_admin_list_announcements") &&
  net.calls[1].url.includes("oauth2.googleapis.com") &&
  net.calls[2].url === "https://fcm.googleapis.com/v1/projects/maktaba-alruwad/messages:send");
ok("verify sends p_code + anon", JSON.parse(net.calls[0].init.body).p_code === "correct-code" &&
  net.calls[0].init.headers.apikey === "anon-test");
ok("fcm bearer + payload", net.calls[2].init.headers.Authorization === "Bearer tok-123" &&
  JSON.parse(net.calls[2].init.body).message.topic === "announcements");

// wrong code: rejected, token/FCM never called
net = mockNet({ codeOk: false });
r = await handleRequest(req({ ...GOOD, adminCode: "wrong" }), ENV, net);
ok("bad_code 403", r.status === 403 && (await r.json()).error === "bad_code");
ok("bad_code never sends", net.calls.length === 1);

// missing code / title / bad type / oversized
r = await handleRequest(req({ title: "x" }), ENV, mockNet());
ok("no code 403", r.status === 403 && (await r.json()).error === "bad_code");
r = await handleRequest(req({ adminCode: "c", title: "  " }), ENV, mockNet());
ok("empty title 400", r.status === 400);
r = await handleRequest(req({ ...GOOD, type: "spam" }), ENV, mockNet());
ok("bad type 400", r.status === 400);
r = await handleRequest(req({ ...GOOD, title: "x".repeat(121) }), ENV, mockNet());
ok("oversized title 400", r.status === 400);

// no_key: code verified first, then 503, FCM never called
net = mockNet();
r = await handleRequest(req(GOOD), { ...ENV, serviceAccountJson: "" }, net);
ok("no_key 503", r.status === 503 && (await r.json()).error === "no_key");
ok("no_key verified code, no send", net.calls.length === 1);

// malformed service account -> upstream, no send
net = mockNet();
r = await handleRequest(req(GOOD), { ...ENV, serviceAccountJson: "{oops" }, net);
ok("malformed SA 502", r.status === 502 && (await r.json()).error === "upstream" && net.calls.length === 1);

// FCM upstream failure -> 502
net = mockNet({ fcmStatus: 400 });
r = await handleRequest(req(GOOD), ENV, net);
ok("fcm error 502", r.status === 502 && (await r.json()).error === "upstream");

// default type = announcement (token cached from earlier call: verify + fcm only)
net = mockNet();
r = await handleRequest(req({ adminCode: "correct-code", title: "t" }), ENV, net);
const fcmCall = net.calls.find((x) => x.url.includes("fcm.googleapis.com"));
ok("default type", r.status === 200 &&
  JSON.parse(fcmCall.init.body).message.data.type === "announcement");

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
