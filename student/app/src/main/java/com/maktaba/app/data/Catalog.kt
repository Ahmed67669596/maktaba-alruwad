package com.maktaba.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** ملف واحد من فهرس Drive. القرآن الكريم مستبعد من الفهرس أصلاً ولن يظهر هنا. */
data class LibFile(
    val id: String,
    val name: String,
    val size: Long,
    val webViewLink: String,
    val stage: String,
    val grade: String,
    val category: String,
    val path: String, // المسار الكامل داخل المكتبة
    val mimeType: String = "", // من عقدة الفهرس؛ فارغ لملفات السحابة القديمة
    val subjectName: String = "", // المادة (من annotate_subjects.py)؛ فارغ = اشتقاق قديم
    val materialType: String = "", // كتاب/مذكرة/مُريحة/امتحانات/حلول…
) {
    /** النوع الفعلي: mimeType من الفهرس أولاً، وإلا يُستنتج من الامتداد. */
    val effectiveMime: String
        get() {
            val m = mimeType.substringBefore(";").trim().lowercase()
            if (m.isNotEmpty()) return m
            return when (name.substringAfterLast(".", "").lowercase()) {
                "pdf" -> "application/pdf"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "ogg" -> "audio/ogg"
                "wav" -> "audio/wav"
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> ""
            }
        }
    val isPdf get() = effectiveMime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
    val isAudio get() = effectiveMime.startsWith("audio/")
    val isVideo get() = effectiveMime.startsWith("video/")
    val isImage get() = effectiveMime.startsWith("image/")
    val isMedia get() = isAudio || isVideo
    /** وجهة الفتح حسب النوع: PDF للقارئ، صوت/فيديو للمشغّل، صورة للعارض. */
    val openRoute: String
        get() = when {
            isMedia -> "media/$id"
            isImage -> "image/$id"
            else -> "reader/$id"
        }
    /** العنوان المعروض في المشغّل/العارض بدون الامتداد. */
    val displayName: String
        get() = name.replace(Regex("(?i)\\.(pdf|mp3|m4a|ogg|wav|mp4|mkv|webm|jpe?g|png|webp)$"), "").trim()
            .ifBlank { name }
    /**
     * رابط تنزيل مباشر — يعمل فقط للملفات المشارَكة "أي شخص لديه الرابط".
     * confirm=t ضروري: بدونه يعيد Drive صفحة HTML (تحذير فحص الفيروسات)
     * للملفات الكبيرة بدل ملف PDF نفسه، فتُحفظ الصفحة كأنها كتاب ويعجز
     * القارئ عن فتحها. تم التحقق عملياً 2026-12-11 على ملف 139 ميغابايت.
     */
    val downloadUrl get() =
        "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
    val subject: String get() = subjectName.ifBlank {
        name.substringBefore(" - ").substringBefore("-").trim()
    }
    /** نوع المادة المعروض؛ ملفات السحابة بلا نوع تأخذ فئتها. */
    val typeLabel: String get() = materialType.ifBlank { category }
}

data class Grade(val id: String, val name: String, val files: List<LibFile>)
data class Stage(val id: String, val name: String, val grades: List<Grade>)

/**
 * قاعدة مادة سحابية من الأدمن لصف معيّن: إعادة تسمية مادة مدمجة
 * (renamedFrom -> name) و/أو إخفاؤها بملفاتها عن الطلاب.
 */
data class SubjectRule(
    val grade: String, val name: String,
    val renamedFrom: String = "", val visible: Boolean = true,
)

object Catalog {
    /** ترتيب المواد قريب من ترتيب بوت رواد الشهادة؛ غير المذكورة بعده أبجدياً،
     *  والأقسام العامة (تحفيزية/أدلة) أخيراً. */
    val SUBJECT_ORDER = listOf(
        "التربية الإسلامية", "اللغة العربية", "اللغة الإنجليزية",
        "الرياضيات المتخصصة", "الرياضيات الأساسية", "الرياضيات",
        "الفيزياء", "الكيمياء", "الأحياء", "العلوم", "علوم الحاسوب",
        "العلوم الهندسية", "التاريخ", "الجغرافيا", "الدراسات الإسلامية",
        "الفنون والتصميم", "التربية الوطنية", "ريادة الأعمال",
        "العلوم التجارية", "إنتاج زراعي وحيواني", "العلوم الأسرية",
        "العلوم العسكرية", "التربية التقنية", "مواد أخرى",
        "جرعات تحفيزية", "أدلة وجداول المذاكرة",
    )
    val TYPE_ORDER = listOf(
        "الكتاب الدراسي", "المذكرات", "المُريحات", "الامتحانات السابقة",
        "حلول الامتحانات", "حلول تمارين الكتاب", "أوراق عمل وقوانين",
        "امتحانات تجريبية", "مراجعات ختامية",
        "القصائد المنشدة", "حصص", "صوتيات", "فيديوهات", "أدلة وجداول",
    )
    fun subjectRank(s: String): Int = SUBJECT_ORDER.indexOf(s).let { if (it < 0) 500 else it }
    fun typeRank(t: String): Int = TYPE_ORDER.indexOf(t).let { if (it < 0) 500 else it }
    /** مواد صف واحد مرتبة، كل مادة بملفاتها. */
    fun subjectsOf(files: List<LibFile>): List<Pair<String, List<LibFile>>> =
        files.groupBy { it.subject }
            .entries.sortedWith(compareBy({ subjectRank(it.key) }, { it.key }))
            .map { it.key to it.value }

    var stages: List<Stage> = emptyList()
        private set
    private var bundledStages: List<Stage> = emptyList()
    val allFiles: List<LibFile> get() = stages.flatMap { s -> s.grades.flatMap { it.files } }
    fun fileById(id: String) = allFiles.find { it.id == id }

    /**
     * يدمج مراحل/كتب السحابة مع الفهرس المدمج: كتب السحابة تظهر في
     * «المكتبة» بجانب المدمجة (نفس مسار تنزيل Drive)، مع إزالة التكرار
     * بـ drive_file_id. قسم سحابي بنفس اسم مرحلة مدمجة يُدمج فيها،
     * وغيره يظهر كمرحلة إضافية. الفهرس المدمج نفسه لا يتغير أبداً.
     */
    fun applyCloud(cloudStages: List<Stage>, subjectRules: List<SubjectRule> = emptyList()) {
        if (bundledStages.isEmpty()) return
        val bundledIds = bundledStages.flatMap { s -> s.grades.flatMap { g -> g.files.map { it.id } } }.toSet()
        // قواعد المواد: إخفاء مادة بملفاتها، أو إعادة تسميتها، لكل صف.
        fun applyRules(gradeName: String, files: List<LibFile>): List<LibFile> {
            val rules = subjectRules.filter { it.grade == gradeName }
            if (rules.isEmpty()) return files
            val hidden = rules.filter { !it.visible }
                .flatMap { listOf(it.name, it.renamedFrom) }
                .filter { it.isNotBlank() }.toSet()
            val renames = rules.filter {
                it.visible && it.renamedFrom.isNotBlank() && it.renamedFrom != it.name
            }.associate { it.renamedFrom to it.name }
            return files.filter { it.subject !in hidden }.map { f ->
                renames[f.subject]?.let { f.copy(subjectName = it) } ?: f
            }
        }
        val merged = bundledStages.map { s ->
            Stage(s.id, s.name, s.grades.map { g ->
                Grade(g.id, g.name, applyRules(g.name, g.files.toList()))
            }.toMutableList())
        }.toMutableList()
        for (cs in cloudStages) {
            val cloudFiles = cs.grades.flatMap { it.files }.filter { it.id !in bundledIds }
            if (cloudFiles.isEmpty()) continue
            val targetIdx = merged.indexOfFirst { it.name == cs.name }
            if (targetIdx >= 0) {
                val target = merged[targetIdx]
                val grades = target.grades.toMutableList()
                for ((gradeName, gf0) in cloudFiles.groupBy { it.grade }) {
                    val gf = applyRules(gradeName, gf0)
                    val gi = grades.indexOfFirst { it.name == gradeName }
                    if (gi >= 0) grades[gi] = Grade(grades[gi].id, gradeName, grades[gi].files + gf)
                    else grades.add(Grade("cloud-${cs.name}-$gradeName", gradeName, gf))
                }
                merged[targetIdx] = Stage(target.id, target.name, grades)
            } else {
                val grades = cloudFiles.groupBy { it.grade }.map { (gradeName, gf) ->
                    Grade("cloud-${cs.name}-$gradeName", gradeName, applyRules(gradeName, gf))
                }
                merged.add(Stage(cs.id, cs.name, grades))
            }
        }
        stages = merged
    }

    fun load(context: Context) {
        if (bundledStages.isNotEmpty()) return
        val text = context.assets.open("catalog.json").bufferedReader().readText()
        val root = JSONObject(text)
        val out = mutableListOf<Stage>()
        val stagesJson = root.optJSONArray("stages") ?: JSONArray()
        for (i in 0 until stagesJson.length()) {
            val s = stagesJson.getJSONObject(i)
            val grades = mutableListOf<Grade>()
            val gradesJson = s.optJSONArray("grades") ?: JSONArray()
            for (j in 0 until gradesJson.length()) {
                val g = gradesJson.getJSONObject(j)
                val files = mutableListOf<LibFile>()
                val cats = g.optJSONArray("categories") ?: JSONArray()
                for (k in 0 until cats.length()) {
                    val cat = cats.getJSONObject(k)
                    walkItems(
                        cat.optJSONArray("items") ?: JSONArray(),
                        s.getString("name"), g.getString("name"), cat.getString("name"),
                        "${s.getString("name")} / ${g.getString("name")} / ${cat.getString("name")}",
                        files,
                    )
                }
                grades.add(Grade(g.getString("id"), g.getString("name"), files))
            }
            out.add(Stage(s.getString("id"), s.getString("name"), grades))
        }
        bundledStages = out
        stages = out
    }

    private fun walkItems(
        items: JSONArray, stage: String, grade: String, category: String,
        prefix: String, out: MutableList<LibFile>,
    ) {
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val kind = it.optString("kind")
            if (kind == "file") {
                out.add(
                    LibFile(
                        id = it.getString("id"),
                        name = it.getString("name"),
                        size = it.optLong("size", 0),
                        webViewLink = it.optString("webViewLink", ""),
                        stage = stage, grade = grade, category = category,
                        path = "$prefix / ${it.getString("name")}",
                        mimeType = it.optString("mimeType", ""),
                        subjectName = it.optString("subject", ""),
                        materialType = it.optString("materialType", ""),
                    )
                )
            } else if (kind == "folder") {
                walkItems(
                    it.optJSONArray("children") ?: JSONArray(),
                    stage, grade, category,
                    "$prefix / ${it.getString("name")}", out,
                )
            }
        }
    }

    fun search(query: String, subject: String?, gradeName: String?): List<LibFile> {
        val q = query.trim()
        return allFiles.filter { f ->
            (q.isEmpty() || f.name.contains(q, ignoreCase = true) || f.path.contains(q, ignoreCase = true)) &&
                (subject.isNullOrBlank() || f.subject.contains(subject, ignoreCase = true)) &&
                (gradeName.isNullOrBlank() || f.grade == gradeName)
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.2f غيغابايت".format(bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> "%.1f ميغابايت".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.0f كيلوبايت".format(bytes / 1_000.0)
        else -> "$bytes بايت"
    }
}
