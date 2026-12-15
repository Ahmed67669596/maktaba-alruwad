import * as pdfjs from '../node_modules/pdfjs-dist/build/pdf.min.mjs';
pdfjs.GlobalWorkerOptions.workerSrc = '../node_modules/pdfjs-dist/build/pdf.worker.min.mjs';

const SUPA = 'https://kxnezhunnairckpjdtzg.supabase.co';
const ANON = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imt4bmV6aHVubmFpcmNrcGpkdHpnIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY5OTYxNTYsImV4cCI6MjExMjU3MjE1Nn0.rF4JZTMPJoCEmUb9DV0G130CwcA8J_lvBZ5UeaoNwMI';
const $ = s => document.querySelector(s);
const esc = s => (s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const fmtSize = b => !b ? '' : b > 1048576 ? (b / 1048576).toFixed(1) + ' MB' : Math.round(b / 1024) + ' KB';
const icon = it => it.mimeType?.startsWith('audio') ? '🎧' : it.mimeType?.startsWith('video') ? '🎬' : it.mimeType?.startsWith('image') ? '🖼️' : '📕';
const toast = m => { const t = $('#toast'); t.textContent = m; t.style.display = 'block'; setTimeout(() => t.style.display = 'none', 3500); };

let catalog, quizzes = [], announcements = [], cached = new Set();
let cur = { stage: null, grade: null, subject: null };
const SUBJECT_ORDER = ['التربية الإسلامية','اللغة العربية','اللغة الإنجليزية','الرياضيات المتخصصة','الرياضيات الأساسية','الرياضيات','الفيزياء','الكيمياء','الأحياء','علوم الحاسوب','العلوم الهندسية','التاريخ','الجغرافيا','الدراسات الإسلامية'];
const TYPE_ORDER = ['الكتاب الدراسي','المذكرات','المُريحات','الامتحانات السابقة','حلول الامتحانات','حلول تمارين الكتاب','أوراق عمل وقوانين','القصائد المنشدة','صوتيات','فيديوهات'];

function flatten(grade) {
  const out = [];
  const rec = (items, cat) => items.forEach(it => it.children ? rec(it.children, cat) : out.push({ ...it, category: cat }));
  grade.categories.forEach(c => rec(c.items, c.name));
  return out;
}
const allItems = () => catalog.stages.flatMap(s => s.grades.flatMap(g => flatten(g).map(it => ({ ...it, stage: s.name, grade: g.name }))));

async function init() {
  catalog = await (await fetch('catalog.json')).json();
  quizzes = (await (await fetch('quizzes.json')).json()).quizzes || [];
  try { cached = new Set(await window.api.cachedIds(allItems().map(i => i.id))); } catch {}
  buildNav(); home();
  fetch(`${SUPA}/rest/v1/maktaba_announcements?select=title,body&is_active=eq.true&order=created_at.desc&limit=3`,
    { headers: { apikey: ANON, Authorization: 'Bearer ' + ANON } })
    .then(r => r.ok ? r.json() : []).then(a => { announcements = a; if (!cur.grade) home(); }).catch(() => {});
}
function buildNav() {
  const nav = $('#nav'); nav.innerHTML = '';
  const mk = (label, fn) => { const b = document.createElement('button'); b.className = 'navbtn'; b.textContent = label; b.onclick = fn; nav.appendChild(b); };
  mk('🏠 الرئيسية', home); mk('📚 المكتبة', home);
  mk('✏️ اختبر نفسك', () => quizHome()); mk('🤖 المساعد الذكي', () => aiHome());
}
function setHead(title, crumbs = '') { $('#title').textContent = title; $('#crumbs').innerHTML = crumbs; $('#content').scrollTop = 0; }

function home() {
  cur = { stage: null, grade: null, subject: null }; setHead('المكتبة', 'اختر المرحلة');
  const icons = ['🧒', '🧑‍🎓', '🎓'];
  $('#content').innerHTML =
    announcements.map(a => `<div class="ann"><b>📢 ${esc(a.title)}</b><br>${esc(a.body)}</div>`).join('') +
    '<div class="stagegrid">' + catalog.stages.map((s, i) => {
      const n = s.grades.reduce((a, g) => a + flatten(g).length, 0);
      return `<div class="bigbtn" data-st="${i}"><div class="ic">${icons[i] || '📚'}</div><h3>${esc(s.name.replace('المرحلة ', ''))}</h3><p>${s.grades.length} صفوف • ${n} ملفاً</p></div>`;
    }).join('') + '</div>';
  document.querySelectorAll('[data-st]').forEach(el => el.onclick = () => stageView(catalog.stages[+el.dataset.st]));
}
function stageView(stage) {
  cur = { stage, grade: null, subject: null };
  setHead(stage.name, `<b id="cr-h">المكتبة</b> ← ${esc(stage.name)} — اختر الصف`);
  $('#cr-h').onclick = home;
  $('#content').innerHTML = '<div class="stagegrid">' + stage.grades.map(g =>
    `<div class="bigbtn" data-g="${g.id}"><div class="ic">🎓</div><h3>${esc(g.name)}</h3><p>${flatten(g).length} ملفاً</p></div>`).join('') + '</div>';
  document.querySelectorAll('[data-g]').forEach(el => el.onclick = () =>
    gradeView(stage, stage.grades.find(g => g.id === el.dataset.g)));
}
function gradeView(stage, grade) {
  cur = { stage, grade, subject: null };
  setHead(grade.name, `<b id="cr-h">المكتبة</b> ← <b id="cr-s">${esc(stage.name)}</b> ← ${esc(grade.name)} — اختر المادة`);
  $('#cr-h').onclick = home; $('#cr-s').onclick = () => stageView(stage);
  const items = flatten(grade);
  const bySub = {};
  items.forEach(it => (bySub[it.subject || 'مواد أخرى'] ??= []).push(it));
  const subs = Object.keys(bySub).sort((a, b) => {
    const ia = SUBJECT_ORDER.indexOf(a), ib = SUBJECT_ORDER.indexOf(b);
    return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib);
  });
  const qz = quizzes.filter(q => q.grade === grade.name);
  $('#content').innerHTML =
    (qz.length ? `<div class="row" id="goquiz"><span class="ic">✏️</span><div class="t"><b>اختبر نفسك</b><span>${qz.length} اختباراً حسب المادة</span></div><span class="badge">ابدأ</span></div>` : '') +
    '<div class="stagegrid">' + subs.map(s =>
      `<div class="bigbtn" data-s="${esc(s)}" style="min-height:130px"><div class="ic" style="font-size:38px">📚</div><h3 style="font-size:19px">${esc(s)}</h3><p>${bySub[s].length} ملفاً</p></div>`).join('') + '</div>';
  document.querySelectorAll('[data-s]').forEach(el => el.onclick = () => subjectView(el.dataset.s, bySub[el.dataset.s]));
  const gq = $('#goquiz'); if (gq) gq.onclick = () => quizHome(grade.name);
}
function itemRow(it) {
  return `<div class="row" data-id="${it.id}"><span class="ic">${icon(it)}</span>
    <div class="t"><b>${esc(it.name.replace(/\.pdf$/i, ''))}</b><span>${esc(it.materialType || it.category || '')} ${it.size ? '• ' + fmtSize(it.size) : ''}</span></div>
    ${cached.has(it.id) ? '<span class="badge">منزّل ✓</span>' : '<span class="badge" style="background:rgba(34,211,238,.15);color:var(--cyan)">تنزيل ⬇</span>'}</div>`;
}
function bindRows(items) {
  document.querySelectorAll('.row[data-id]').forEach(el => el.onclick = () => openItem(items.find(i => i.id === el.dataset.id)));
}
function subjectView(subject, items) {
  cur.subject = subject;
  setHead(subject, `<b id="cr-h">المكتبة</b> ← <b id="cr-s">${esc(cur.stage.name)}</b> ← <b id="cr-g">${esc(cur.grade.name)}</b> ← ${esc(subject)} — اختر التصنيف`);
  $('#cr-h').onclick = home; $('#cr-s').onclick = () => stageView(cur.stage);
  $('#cr-g').onclick = () => gradeView(cur.stage, cur.grade);
  const byType = {};
  items.forEach(it => (byType[it.materialType || it.category || 'ملفات'] ??= []).push(it));
  const types = Object.keys(byType).sort((a, b) => {
    const ia = TYPE_ORDER.indexOf(a), ib = TYPE_ORDER.indexOf(b);
    return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib);
  });
  const tIcon = t => t.includes('امتحان') ? '📝' : t.includes('مذكر') ? '📒' : t.includes('مُريحة') || t.includes('مريحة') ? '⭐' : t.includes('قصائد') || t.includes('صوتيات') ? '🎧' : t.includes('فيديو') ? '🎬' : t.includes('أوراق') ? '🗂️' : '📕';
  $('#content').innerHTML = '<div class="stagegrid">' + types.map(t =>
    `<div class="bigbtn" data-t="${esc(t)}" style="min-height:130px"><div class="ic" style="font-size:38px">${tIcon(t)}</div><h3 style="font-size:19px">${esc(t)}</h3><p>${byType[t].length} ملفاً</p></div>`).join('') + '</div>';
  document.querySelectorAll('[data-t]').forEach(el => el.onclick = () => typeView(subject, el.dataset.t, byType[el.dataset.t], items));
}
function typeView(subject, type, items, allSubjectItems) {
  setHead(type, `<b id="cr-g">${esc(cur.grade.name)}</b> ← <b id="cr-sub">${esc(subject)}</b> ← ${esc(type)}`);
  $('#cr-g').onclick = () => gradeView(cur.stage, cur.grade);
  $('#cr-sub').onclick = () => subjectView(subject, allSubjectItems);
  $('#content').innerHTML = items.map(itemRow).join('');
  bindRows(items);
}
$('#search').addEventListener('input', e => {
  const q = e.target.value.trim(); if (q.length < 2) return;
  const norm = s => s.replace(/[ً-ٰٟ]/g, '').replace(/[إأآ]/g, 'ا').replace(/ة/g, 'ه').replace(/ى/g, 'ي');
  const hits = allItems().filter(it => norm(it.name).includes(norm(q))).slice(0, 80);
  setHead('نتائج البحث', `عن «${esc(q)}» — ${hits.length} نتيجة`);
  $('#content').innerHTML = hits.length ? hits.map(it => itemRow(it)).join('') : '<div class="empty">لا نتائج</div>';
  bindRows(hits);
});

// ---------- viewer ----------
let pdfDoc = null, pdfPage = 1, pdfItem = null;
async function openItem(it) {
  if (!it) return;
  const v = $('#viewer'); v.style.display = 'flex';
  $('#vtitle').textContent = it.name.replace(/\.pdf$/i, '');
  $('#vtools').innerHTML = '';
  $('#vbody').innerHTML = '<div class="empty">⏳ جاري التنزيل... <span id="vp"></span></div>';
  const prog = d => { if (d.id === it.id) { const el = $('#vp'); if (el) el.textContent = Math.round(d.p * 100) + '%'; } };
  window.api.onProgress(prog);
  let filePath;
  try { filePath = (await window.api.ensureFile(it)).path; cached.add(it.id); }
  catch (err) { $('#vbody').innerHTML = `<div class="empty">⚠️ فشل التنزيل: ${esc(err.message)}<br><br><button class="btn" onclick="document.querySelector('#vclose').click()">إغلاق</button></div>`; return; }
  const url = 'file://' + filePath.replace(/\\/g, '/');
  if (it.mimeType?.startsWith('video')) $('#vbody').innerHTML = `<video src="${url}" controls autoplay style="max-height:100%"></video>`;
  else if (it.mimeType?.startsWith('audio')) $('#vbody').innerHTML = `<audio src="${url}" controls autoplay></audio>`;
  else if (it.mimeType?.startsWith('image')) $('#vbody').innerHTML = `<img src="${url}" style="max-width:100%;height:fit-content">`;
  else {
    pdfItem = it;
    $('#vtools').innerHTML = `<button class="btn ghost" id="pprev">السابق</button>
      <span id="pinfo" style="margin:0 8px"></span>
      <button class="btn ghost" id="pnext">التالي</button>
      <button class="btn" id="pai">🤖 اسأل الذكاء عن الكتاب</button>`;
    const data = await (await fetch(url)).arrayBuffer();
    pdfDoc = await pdfjs.getDocument({ data }).promise;
    pdfPage = parseInt(localStorage.getItem('page:' + it.id) || '1', 10);
    if (pdfPage > pdfDoc.numPages) pdfPage = 1;
    renderPage();
    $('#pprev').onclick = () => { if (pdfPage > 1) { pdfPage--; renderPage(); } };
    $('#pnext').onclick = () => { if (pdfPage < pdfDoc.numPages) { pdfPage++; renderPage(); } };
    $('#pai').onclick = () => { closeViewer(); aiHome(it); };
  }
}
async function renderPage() {
  const page = await pdfDoc.getPage(pdfPage);
  const vp = page.getViewport({ scale: 1.6 });
  $('#vbody').innerHTML = '<canvas></canvas>';
  const canvas = $('#vbody canvas'); canvas.width = vp.width; canvas.height = vp.height;
  await page.render({ canvasContext: canvas.getContext('2d'), viewport: vp }).promise;
  $('#pinfo').textContent = `صفحة ${pdfPage} من ${pdfDoc.numPages}`;
  localStorage.setItem('page:' + pdfItem.id, pdfPage);
  $('#vbody').scrollTop = 0;
}
function closeViewer() { $('#viewer').style.display = 'none'; $('#vbody').innerHTML = ''; pdfDoc = null; }
$('#vclose').onclick = closeViewer;
document.addEventListener('keydown', e => {
  if ($('#viewer').style.display !== 'flex' || !pdfDoc) return;
  if (e.key === 'ArrowLeft' && pdfPage < pdfDoc.numPages) { pdfPage++; renderPage(); }
  if (e.key === 'ArrowRight' && pdfPage > 1) { pdfPage--; renderPage(); }
  if (e.key === 'Escape') closeViewer();
});

// ---------- quizzes ----------
function quizHome(gradeName) {
  setHead('اختبر نفسك', 'أسئلة حسب الصف والمادة');
  const grades = [...new Set(quizzes.map(q => q.grade))];
  const list = gradeName ? quizzes.filter(q => q.grade === gradeName) : quizzes;
  $('#content').innerHTML =
    `<div style="margin-bottom:14px"><select id="qgrade"><option value="">كل الصفوف</option>${grades.map(g => `<option ${g === gradeName ? 'selected' : ''}>${esc(g)}</option>`).join('')}</select></div>` +
    (list.length ? list.map((q, i) => `<div class="row" data-q="${quizzes.indexOf(q)}"><span class="ic">✏️</span>
      <div class="t"><b>${esc(q.title)}</b><span>${esc(q.grade)} • ${esc(q.subject)} • ${q.questions.length} سؤالاً</span></div></div>`).join('')
      : '<div class="empty">لا اختبارات بعد لهذا الصف</div>');
  $('#qgrade').onchange = e => quizHome(e.target.value || undefined);
  document.querySelectorAll('[data-q]').forEach(el => el.onclick = () => runQuiz(quizzes[+el.dataset.q]));
}
function runQuiz(q) {
  let i = 0, score = 0;
  const draw = () => {
    if (i >= q.questions.length) {
      setHead(q.title);
      $('#content').innerHTML = `<div class="empty">🎉 نتيجتك: <b style="color:var(--green);font-size:26px">${score} من ${q.questions.length}</b><br><br>
        <button class="btn" id="again">إعادة الاختبار</button> <button class="btn ghost" id="back">كل الاختبارات</button></div>`;
      $('#again').onclick = () => runQuiz(q); $('#back').onclick = () => quizHome(q.grade); return;
    }
    const qu = q.questions[i];
    setHead(q.title, `${esc(q.subject)} • سؤال ${i + 1} من ${q.questions.length} • نتيجتك حتى الآن ${score}`);
    $('#content').innerHTML = `<div style="max-width:820px;margin:auto">
      <div class="progress"><i style="width:${i / q.questions.length * 100}%"></i></div>
      <h3 style="line-height:1.9">${esc(qu.q)}</h3>
      ${qu.options.map((o, j) => `<button class="opt" data-j="${j}">${esc(o)}</button>`).join('')}
      <div id="qfb"></div></div>`;
    document.querySelectorAll('.opt').forEach(b => b.onclick = () => {
      const j = +b.dataset.j, ok = j === qu.correct; if (ok) score++;
      document.querySelectorAll('.opt').forEach((x, k) => { x.disabled = true; if (k === qu.correct) x.classList.add('right'); else if (k === j) x.classList.add('wrong'); });
      $('#qfb').innerHTML = `<p style="line-height:1.9">${ok ? '✅ أحسنت!' : '❌ الإجابة الصحيحة مظللة بالأخضر'} ${qu.explanation ? '<br>💡 ' + esc(qu.explanation) : ''}</p>
        <button class="btn" id="qnext">${i + 1 === q.questions.length ? 'النتيجة' : 'السؤال التالي ←'}</button>`;
      $('#qnext').onclick = () => { i++; draw(); };
    });
  };
  draw();
}

// ---------- AI ----------
let aiBook = null, aiText = '';
async function extractText(it, maxPages = 40) {
  const { path: p } = await window.api.ensureFile(it);
  const data = await (await fetch('file://' + p.replace(/\\/g, '/'))).arrayBuffer();
  const doc = await pdfjs.getDocument({ data }).promise;
  let text = '';
  for (let n = 1; n <= Math.min(doc.numPages, maxPages) && text.length < 20000; n++) {
    const page = await doc.getPage(n);
    const tc = await page.getTextContent();
    text += `\n[صفحة ${n}] ` + tc.items.map(x => x.str).join(' ');
  }
  return text.slice(0, 20000);
}
function aiHome(book) {
  setHead('المساعد الذكي', 'إجابات من كتبك مع ذكر الصفحة');
  const pdfs = allItems().filter(i => i.mimeType === 'application/pdf');
  $('#content').innerHTML = `<div class="chat">
    <div class="msg">🤖 اختر كتاباً منزّلاً واسألني عنه، أو اطلب ملخصاً. الإجابة من نص الكتاب نفسه مع [صفحة N].</div>
    <div style="display:flex;gap:10px;margin:12px 0">
      <select id="aibook" style="flex:1"><option value="">— اختر الكتاب —</option>
      ${pdfs.map(i => `<option value="${i.id}" ${book?.id === i.id ? 'selected' : ''}>${esc(i.grade)} • ${esc(i.name.replace(/\.pdf$/i, ''))}</option>`).join('')}</select>
      <button class="btn ghost" id="aisum">📝 ملخص</button></div>
    <div id="aimsgs"></div>
    <div style="display:flex;gap:10px;margin-top:12px">
      <input type="text" id="aiq" placeholder="اكتب سؤالك عن الكتاب..." style="flex:1">
      <button class="btn" id="aisend">اسأل</button></div></div>`;
  const ask = async (mode, question) => {
    const id = $('#aibook').value;
    if (!id) return toast('اختر الكتاب أولاً');
    const it = pdfs.find(i => i.id === id);
    const box = $('#aimsgs');
    if (question) box.innerHTML += `<div class="msg me">${esc(question)}</div>`;
    const wait = document.createElement('div'); wait.className = 'msg'; wait.textContent = '⏳ جاري قراءة الكتاب والتفكير...'; box.appendChild(wait);
    try {
      if (aiBook?.id !== id) { aiText = await extractText(it); aiBook = it; }
      if (!aiText.trim()) throw new Error('لم أجد نصاً قابلاً للقراءة في هذا الكتاب (قد يكون مصوراً)');
      const r = await fetch(`${SUPA}/functions/v1/maktaba-ai`, {
        method: 'POST', headers: { apikey: ANON, Authorization: 'Bearer ' + ANON, 'Content-Type': 'application/json' },
        body: JSON.stringify({ mode, text: aiText, question, bookTitle: it.name, subject: it.subject, grade: it.grade })
      });
      const d = await r.json();
      if (!d.ok) throw new Error(d.message || d.error || 'خطأ في الخدمة');
      wait.textContent = d.result;
    } catch (err) { wait.textContent = '⚠️ ' + err.message; }
    wait.scrollIntoView({ behavior: 'smooth' });
  };
  $('#aisend').onclick = () => { const q = $('#aiq').value.trim(); if (q) { $('#aiq').value = ''; ask('ask', q); } };
  $('#aiq').addEventListener('keydown', e => { if (e.key === 'Enter') $('#aisend').click(); });
  $('#aisum').onclick = () => ask('summary');
  if (book) toast('الكتاب جاهز — اسأل عنه');
}
init();
