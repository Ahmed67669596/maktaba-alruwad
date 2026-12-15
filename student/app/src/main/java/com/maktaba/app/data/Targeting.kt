package com.maktaba.app.data

/**
 * استهداف الإعلانات والإشعارات حسب مرحلة الطالب وصفه (admin v1.9).
 *
 * مواضيع FCM: stage_primary / stage_middle / stage_secondary
 * وgrade_p1..p6 / grade_m1..m3 / grade_s1..s3، إضافة لموضوع
 * «announcements» العام الموجود أصلاً.
 *
 * أعمدة السحابة target_stage / target_grade اختيارية: قبل ترحيل
 * admin-v19 لا وجود لها فتصل فارغة = الإعلان للجميع كما كان،
 * بلا أي كسر. القيم المقبولة: رموز المواضيع نفسها
 * (primary/stage_primary/p1/grade_p1/s3…) أو الأسماء العربية
 * (المرحلة الثانوية/الصف الثالث ثانوي) — تُطابَق كلها.
 */
object Targeting {

    val ALL_STAGE_TOPICS = listOf("stage_primary", "stage_middle", "stage_secondary")
    val ALL_GRADE_TOPICS =
        (1..6).map { "grade_p$it" } + (1..3).map { "grade_m$it" } +
            (1..3).map { "grade_s$it" }

    private fun norm(s: String): String =
        s.trim().lowercase()
            .replace('ة', 'ه').replace('ى', 'ي')
            .replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
            .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
            .replace(Regex("\\s+"), " ")

    /** رمز المرحلة من اسمها العربي أو رمز جاهز: primary|middle|secondary. */
    fun stageCode(stageOrCode: String): String? {
        val s = norm(stageOrCode)
        return when {
            s.isBlank() || s == "null" -> null
            s.contains("primary") || s.contains("ابتدائي") -> "primary"
            s.contains("middle") || s.contains("متوسط") -> "middle"
            s.contains("secondary") || s.contains("ثانوي") -> "secondary"
            else -> null
        }
    }

    private val ordinals = listOf(
        listOf("الاول", "أول", "اول", "1"), listOf("الثاني", "ثاني", "2"),
        listOf("الثالث", "ثالث", "3"), listOf("الرابع", "رابع", "4"),
        listOf("الخامس", "خامس", "5"), listOf("السادس", "سادس", "6"),
    )

    /**
     * رمز الصف: p1..p6 ابتدائي، m1..m3 متوسط، s1..s3 ثانوي.
     * يقبل الاسم العربي الكامل أو الرمز (s3 / grade_s3).
     */
    fun gradeCode(gradeOrCode: String, stageHint: String = ""): String? {
        val s = norm(gradeOrCode)
        if (s.isBlank() || s == "null") return null
        Regex("(?:grade_)?([pms])([1-6])").matchEntire(s)?.let {
            return it.groupValues[1] + it.groupValues[2]
        }
        val stage = stageCode(s) ?: stageCode(stageHint) ?: return null
        val num = ordinals.indexOfFirst { words -> words.any { w -> s.contains(w) } } + 1
        if (num <= 0) return null
        return when (stage) {
            "primary" -> if (num in 1..6) "p$num" else null
            "middle" -> if (num in 1..3) "m$num" else null
            else -> if (num in 1..3) "s$num" else null
        }
    }

    fun stageTopic(stageName: String): String? =
        stageCode(stageName)?.let { "stage_$it" }

    fun gradeTopic(gradeName: String, stageName: String = ""): String? =
        gradeCode(gradeName, stageName)?.let { "grade_$it" }

    /** مواضيع FCM المستهدفة لطالب بمرحلة/صف معينين (فارغة إن لم يحددهما). */
    fun topicsFor(stageName: String, gradeName: String): List<String> =
        listOfNotNull(stageTopic(stageName), gradeTopic(gradeName, stageName))

    private fun isForAll(target: String): Boolean {
        val t = norm(target)
        return t.isBlank() || t == "null" || t == "all" ||
            t == "الكل" || t == "الجميع" || t == "كل الطلاب"
    }

    /**
     * هل يظهر إعلان مستهدف لهذا الطالب؟
     * target فارغ/null/للكل = يظهر للجميع (سلوك ما قبل الترحيل).
     * target محدد = يظهر فقط إن طابق مرحلة/صف الطالب المحددين.
     * قيمة هدف غير مفهومة = تُعامل كـ«للكل» حتى لا يختفي إعلان
     * بسبب خطأ إدخال في لوحة الأدمن.
     */
    fun matches(
        targetStage: String,
        targetGrade: String,
        studentStage: String,
        studentGrade: String,
    ): Boolean {
        if (!isForAll(targetStage)) {
            val want = stageCode(targetStage)
            if (want != null && want != stageCode(studentStage)) return false
        }
        if (!isForAll(targetGrade)) {
            val want = gradeCode(targetGrade, targetStage)
            if (want != null && want != gradeCode(studentGrade, studentStage)) return false
        }
        return true
    }
}
