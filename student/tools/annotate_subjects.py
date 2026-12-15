#!/usr/bin/env python3
"""Annotate catalog.json items with subject + materialType (stage→grade→subject browse).
Ids unchanged. Re-runnable."""
import json, re, unicodedata, collections, sys

PATH = "/home/hatch/workspace/maktaba-app/app/src/main/assets/catalog.json"

def norm(s):
    s = unicodedata.normalize("NFKC", s or "")
    s = re.sub(r"[ً-ٰٟـ‎‏⁨⁩]", "", s)
    s = s.replace("إ", "ا").replace("أ", "ا").replace("آ", "ا").replace("ة", "ه").replace("ى", "ي").replace("ؤ", "و").replace("ئ", "ي")
    return s.lower()

# (subject, keywords) — first match wins; checked against folder path + filename
RULES = [
    ("الرياضيات المتخصصة", ["رياضيات المتخصصه", "رياضيات متخصصه", "المتحصصه", "متخصصه", "الكتاب الاول متخصص"]),
    ("الرياضيات الأساسية", ["رياضيات الاساسيه", "رياضيات اساسيه", "رياضيات الاسياسيه"]),
    ("الدراسات الإسلامية", ["دراسات اسلاميه", "دراسات الاسلاميه"]),
    ("التربية الإسلامية", ["تربيه الاسلاميه", "الاسلاميه", "سوره النور", "التجويد", "احكام المدود", "احكام النسل", "المواريث", "ميراث", "الاحكام الفقهيه", "من القائل", "الانسانيه", "الوسطيه", "الغلو", "الاعجاز العلمي", "دعاء تيسير", "القران الكريم - ثاني"]),
    ("اللغة العربية", ["لغه العربيه", "العربي", "البلاغه", "الادب", "المطالعه", "قواعد النحو", "قواعد نحو", "النحو", "الشافعي", "العرندس", "الكشاف", "علم البيان", "علم البديع", "علم المعاني", "اللبديع", "قصيده", "الموسوعه في اللغه"]),
    ("اللغة الإنجليزية", ["انجليزي", "english", "grammar", "treasure island", "جزيره الكنز", "things fall apart", "our mutual friend", "spine", "smile"]),
    ("الفيزياء", ["فيزياء", "الفزياء"]),
    ("الكيمياء", ["كيمياء", "الكشف عن", "ايون", "السلسله الكهروكيميائيه", "تجربه كشف اللهب"]),
    ("الأحياء", ["احياء", "الاحياء"]),
    ("علوم الحاسوب", ["حاسوب", "تكنولوجيا معلومات", "تكنولوجيا المعلومات"]),
    ("العلوم الهندسية", ["هندسيه", "الهندسيه", "بكرات", "المساقط", "المسقط"]),
    ("التاريخ", ["تاريخ"]),
    ("الجغرافيا", ["جغرافيا"]),
    ("الفنون والتصميم", ["فنون والتصميم", "تربيه الفنيه"]),
    ("العلوم", ["علوم الطبيعيه", "العلوم -", "العلوم الطبيعيه"]),
    ("الرياضيات", ["رياضيات"]),
    ("التربية الوطنية", ["تربيه الوطنيه"]),
    ("ريادة الأعمال", ["رياده الاعمال"]),
    ("العلوم التجارية", ["علوم التجاريه"]),
    ("إنتاج زراعي وحيواني", ["انتاج زراعي"]),
    ("العلوم الأسرية", ["علوم الاسريه"]),
    ("العلوم العسكرية", ["علوم العسكريه"]),
    ("التربية التقنية", ["تربيه التقنيه"]),
]

SPECIAL = {  # grade-level sections after subjects
    "أدلة وجداول": "أدلة وجداول المذاكرة",
}
MOTIVATIONAL = ["بودكاست", "عاوز تكون ناجح", "القرايه الفعاله", "خليك عارف", "السوشيال ميديا", "ضيعت زمن", "شرح تشغيل الاختبارات"]

def subject_for(grade, category, folder_path, name):
    n = norm(name); p = norm(folder_path)
    if category in SPECIAL:
        return SPECIAL[category]
    if any(norm(k) in n for k in MOTIVATIONAL):
        return "جرعات تحفيزية"
    # folder subject (exam subfolders) is strongest signal, but filename wins
    # for known misfiles (e.g. Arabic answers inside English exam folder)
    for subj, kws in RULES:
        if any(norm(k) in n for k in kws):
            return subj
    for subj, kws in RULES:
        if any(norm(k) in p for k in kws):
            return subj
    return "مواد أخرى"

def material_for(category, folder_path, name):
    c = norm(category); p = norm(folder_path); n = norm(name)
    if "حلول تمارين" in p: return "حلول تمارين الكتاب"
    if "حلول" in c: return "حلول الامتحانات"
    if "مريح" in c: return "المُريحات"
    if "مذكرات" in c: return "المذكرات"
    if "امتحانات" in c: return "الامتحانات السابقة"
    if "قصائد" in c: return "القصائد المنشدة"
    if "صوتيات" in c: return "صوتيات"
    if "فيديوهات" in c: return "فيديوهات"
    if "اوراق عمل" in c: return "أوراق عمل وقوانين"
    if "ادله" in c: return "أدلة وجداول"
    return "الكتاب الدراسي"

def main():
    c = json.load(open(PATH))
    counts = collections.Counter(); unmapped = []
    def walk(items, grade, category, folder):
        for i in items:
            if i.get("kind") == "file":
                s = subject_for(grade, category, folder, i["name"])
                i["subject"] = s
                i["materialType"] = material_for(category, folder, i["name"])
                counts[(grade, s)] += 1
                if s == "مواد أخرى": unmapped.append(f"{grade}/{category}/{folder} || {i['name']}")
            else:
                walk(i.get("children", []), grade, category, folder + "/" + i.get("name", ""))
    for st in c["stages"]:
        for g in st["grades"]:
            for cat in g["categories"]:
                walk(cat["items"], g["name"], cat["name"], "")
    json.dump(c, open(PATH, "w"), ensure_ascii=False)
    total = sum(counts.values())
    print("total annotated:", total)
    for (g, s), n in sorted(counts.items()):
        if "الثالث ثانوي" in g: print(f"  {s}: {n}")
    print("unmapped:", len(unmapped))
    for u in unmapped: print("  ?", u)

if __name__ == "__main__":
    main()
