package com.maktaba.admin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

// ---------- Catalog (bundled copy of the student app's catalog.json) ----------

data class LibFile(
    val id: String, val name: String, val size: Long,
    val stage: String, val grade: String, val category: String, val path: String,
)

object Catalog {
    var files: List<LibFile> = emptyList()
    var totalFilesStat: Int = 0

    fun load(context: Context) {
        if (files.isNotEmpty()) return
        val root = JSONObject(context.assets.open("catalog.json").bufferedReader().readText())
        totalFilesStat = root.optJSONObject("stats")?.optInt("total_files", 0) ?: 0
        val out = mutableListOf<LibFile>()
        val stages = root.optJSONArray("stages") ?: JSONArray()
        for (i in 0 until stages.length()) {
            val s = stages.getJSONObject(i)
            val grades = s.optJSONArray("grades") ?: JSONArray()
            for (j in 0 until grades.length()) {
                val g = grades.getJSONObject(j)
                val cats = g.optJSONArray("categories") ?: JSONArray()
                for (k in 0 until cats.length()) {
                    val c = cats.getJSONObject(k)
                    walk(c.optJSONArray("items") ?: JSONArray(),
                        s.getString("name"), g.getString("name"), c.getString("name"),
                        "${s.getString("name")} / ${g.getString("name")} / ${c.getString("name")}", out)
                }
            }
        }
        // ملفات جذر المكتبة (ملف واحد) حتى يكتمل العدد 324 في التصفح أيضاً.
        val rootFiles = root.optJSONArray("root_files") ?: JSONArray()
        for (i in 0 until rootFiles.length()) {
            val f = rootFiles.getJSONObject(i)
            if (f.optString("kind") == "file") out.add(
                LibFile(f.getString("id"), f.getString("name"), f.optLong("size", 0),
                    "ملفات عامة", "—", "عام", "ملفات عامة / ${f.getString("name")}")
            )
        }
        files = out
    }

    private fun walk(items: JSONArray, stage: String, grade: String, category: String,
                     prefix: String, out: MutableList<LibFile>) {
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            when (it.optString("kind")) {
                "file" -> out.add(LibFile(it.getString("id"), it.getString("name"),
                    it.optLong("size", 0), stage, grade, category, "$prefix / ${it.getString("name")}"))
                "folder" -> walk(it.optJSONArray("children") ?: JSONArray(),
                    stage, grade, category, "$prefix / ${it.getString("name")}", out)
            }
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.2f غيغابايت".format(bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> "%.1f ميغابايت".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.0f كيلوبايت".format(bytes / 1_000.0)
        else -> "$bytes بايت"
    }
}

// ---------- Questions ----------

data class Question(
    val id: String, val text: String, val options: List<String>, val answer: Int,
    val explanation: String, val subject: String, val grade: String = "",
    val kind: String = "mcq", val origin: String = "admin",
    val status: String = "approved", // approved | pending | rejected
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("text", text); put("options", JSONArray(options))
        put("answer", answer); put("explanation", explanation); put("subject", subject)
        put("grade", grade); put("kind", kind); put("origin", origin); put("status", status)
        put("sourceFile", ""); put("sourcePage", 0)
    }
    companion object {
        fun fromJson(o: JSONObject): Question? {
            val text = o.optString("text").trim()
            if (text.isEmpty()) return null
            val opts = o.optJSONArray("options")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            } ?: emptyList()
            return Question(
                id = o.optString("id").ifBlank { "q${System.nanoTime()}" },
                text = text, options = opts,
                answer = o.optInt("answer", if (opts.isEmpty()) -1 else 0),
                explanation = o.optString("explanation"), subject = o.optString("subject"),
                grade = o.optString("grade"), kind = o.optString("kind", "mcq"),
                origin = o.optString("origin", "admin"),
                status = o.optString("status", "approved").let {
                    if (it in listOf("approved", "pending", "rejected")) it else "pending"
                },
            )
        }
    }
}

// ---------- Local admin store ----------

class AdminStore(private val context: Context) {
    private val file get() = File(context.filesDir, "admin_state.json")
    private var root: JSONObject = try {
        if (file.exists()) JSONObject(file.readText()) else JSONObject()
    } catch (_: Throwable) { JSONObject() }

    init {
        // إزالة أي أسئلة عيّنة مخزّنة من نسخ سابقة (برا المقرر — قرار أحمد).
        val stored = questions()
        val cleaned = stored.filter { it.origin != "sample" }
        if (cleaned.size != stored.size) putQuestions(cleaned)
        if (!root.optBoolean("seeded", false)) {
            root.put("seeded", true)
            save()
        }
    }

    private fun save() { try { file.writeText(root.toString()) } catch (_: Throwable) { } }

    private fun idSet(key: String): MutableSet<String> {
        val a = root.optJSONArray(key) ?: return mutableSetOf()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }.toMutableSet()
    }
    private fun putIdSet(key: String, set: Set<String>) { root.put(key, JSONArray(set.toList())); save() }

    fun featured(): Set<String> = idSet("featured")
    fun hidden(): Set<String> = idSet("hidden")
    fun toggleFeatured(id: String) { val s = idSet("featured"); if (!s.add(id)) s.remove(id); putIdSet("featured", s) }
    fun toggleHidden(id: String) { val s = idSet("hidden"); if (!s.add(id)) s.remove(id); putIdSet("hidden", s) }

    fun questions(): List<Question> {
        val a = root.optJSONArray("questions") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Question.fromJson(o) } }
            .filter { it.origin != "sample" }
    }
    private fun putQuestions(list: List<Question>) {
        val a = JSONArray(); list.forEach { a.put(it.toJson()) }
        root.put("questions", a); save()
    }
    fun addQuestion(q: Question) = putQuestions(questions() + q)
    fun updateQuestion(q: Question) = putQuestions(questions().map { if (it.id == q.id) q else it })
    fun deleteQuestion(id: String) = putQuestions(questions().filter { it.id != id })

    /** تصدير بنك الأسئلة المحلي كاملاً (المعتمد + المعلّق + المرفوض) كـ JSON. */
    fun exportJson(): String {
        val all = questions()
        val arr = JSONArray(); all.forEach { arr.put(it.toJson()) }
        return JSONObject().apply {
            put("app", "maktaba-admin"); put("kind", "question-bank")
            put("exported_at", System.currentTimeMillis()); put("questions", arr)
        }.toString(2)
    }

    /** استيراد: يقبل {"questions":[...]} أو مصفوفة مباشرة. يدمج بالمعرّف. يعيد عدد المستورد. */
    fun importJson(text: String): Int {
        val incoming: List<Question> = try {
            val t = text.trim()
            val arr = if (t.startsWith("[")) JSONArray(t)
                      else JSONObject(t).optJSONArray("questions") ?: JSONArray()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { o -> Question.fromJson(o) } }
        } catch (_: Throwable) { return -1 }
        if (incoming.isEmpty()) return 0
        val current = questions().toMutableList()
        var count = 0
        for (q in incoming) {
            if (q.origin == "sample") continue
            val idx = current.indexOfFirst { it.id == q.id }
            if (idx >= 0) current[idx] = q else current.add(q)
            count++
        }
        putQuestions(current)
        return count
    }
}

// ---------- Admin code (PIN) ----------

object AdminAuth {
    private fun file(context: Context) = File(context.filesDir, "admin_auth.json")

    private fun load(context: Context): JSONObject = try {
        val f = file(context)
        if (f.exists()) JSONObject(f.readText()) else JSONObject()
    } catch (_: Throwable) { JSONObject() }

    private fun save(context: Context, o: JSONObject) {
        try { file(context).writeText(o.toString()) } catch (_: Throwable) { }
    }

    fun isSet(context: Context): Boolean = load(context).optString("hash").isNotEmpty()

    private fun hash(code: String, saltHex: String): String {
        var bytes = (saltHex + ":" + code).toByteArray(Charsets.UTF_8)
        val md = MessageDigest.getInstance("SHA-256")
        repeat(10_000) { bytes = md.digest(bytes) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun setCode(context: Context, code: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        save(context, JSONObject().apply {
            put("salt", salt); put("hash", hash(code, salt))
            put("attempts", 0); put("lockUntil", 0L)
        })
    }

    /** مللي ثانية متبقية من القفل المؤقت، أو 0 إن لم يكن مقفلاً. */
    fun lockRemainingMs(context: Context): Long {
        val until = load(context).optLong("lockUntil", 0L)
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** true عند نجاح الدخول. المحاولات الخاطئة تفرض تأخيراً متصاعداً محفوظاً. */
    fun verify(context: Context, code: String): Boolean {
        val o = load(context)
        if (lockRemainingMs(context) > 0) return false
        val ok = o.optString("hash") == hash(code, o.optString("salt"))
        if (ok) {
            o.put("attempts", 0); o.put("lockUntil", 0L); save(context, o)
        } else {
            val attempts = o.optInt("attempts", 0) + 1
            o.put("attempts", attempts)
            if (attempts >= 3) {
                // 30 ثانية ثم تتضاعف مع كل محاولة، بحد أقصى 15 دقيقة.
                val delaySec = minOf(30L shl minOf(attempts - 3, 5), 900L)
                o.put("lockUntil", System.currentTimeMillis() + delaySec * 1000)
            }
            save(context, o)
        }
        return ok
    }
}
