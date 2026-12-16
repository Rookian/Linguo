package app.linguo.core

/**
 * One translation pair from the user's dict.cc download.
 *
 * The raw strings keep dict.cc's annotations: `{f}` grammar, `[...]` comments,
 * `(...)` optional parts and `<...>` abbreviations.
 */
data class DictEntry(
    val en: String,
    val de: String,
    val enKey: String,
    val deKey: String,
    val gender: String?,      // "der", "die", "das", "die (pl)" or null
    val wordClass: String,    // e.g. "noun", "verb", "adj"
    val subjects: String,     // e.g. "[fin.] [geogr.]"
    val rank: Int,            // lower is shown first
)

object DictCc {
    private val bracket = Regex("\\[[^\\]]*\\]")
    private val curly = Regex("\\{[^\\}]*\\}")
    private val angle = Regex("<[^>]*>")
    private val paren = Regex("\\([^)]*\\)")
    private val genderMark = Regex("\\{(m|f|n|pl)\\}")
    private val placeholderEn = Regex("\\b(sb\\.|sth\\.|sb's|sth's|one's|oneself|so\\.)", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")
    private val placeholderDe = Regex("\\b(etw\\.|jdn\\.|jdm\\.|jds\\.|jd\\.|etw\\b)", RegexOption.IGNORE_CASE)

    /** Which column (0 or 1) holds German, judged by gender markers like `{f}`. */
    fun detectGermanColumn(sample: Sequence<String>): Int {
        var c0 = 0; var c1 = 0
        for (line in sample) {
            if (line.isBlank() || line.startsWith("#")) continue
            val cols = line.split('\t')
            if (cols.size < 2) continue
            c0 += genderMark.findAll(cols[0]).count()
            c1 += genderMark.findAll(cols[1]).count()
        }
        return if (c0 > c1) 0 else 1
    }

    fun parse(line: String, germanColumn: Int): DictEntry? {
        if (line.isBlank() || line.startsWith("#")) return null
        val cols = line.trimEnd('\r', '\n').split('\t')
        if (cols.size < 2) return null
        val de = cols[germanColumn].trim()
        val en = cols[1 - germanColumn].trim()
        if (de.isEmpty() || en.isEmpty()) return null
        val wordClass = cols.getOrNull(2)?.trim().orEmpty()
        val subjects = cols.getOrNull(3)?.trim().orEmpty()
        val enKey = key(en, Lang.EN)
        val deKey = key(de, Lang.DE)
        if (enKey.isEmpty() || deKey.isEmpty()) return null
        val gender = genderOf(de)
        val words = maxOf(enKey.count { it == ' ' }, deKey.count { it == ' ' }) + 1
        val rank = words * 1000 + minOf(999, en.length + de.length)
        return DictEntry(en, de, enKey, deKey, gender, wordClass, subjects, rank)
    }

    fun genderOf(de: String): String? {
        val m = genderMark.find(de) ?: return null
        return when (m.groupValues[1]) {
            "m" -> "der"; "f" -> "die"; "n" -> "das"; "pl" -> "die (pl)"; else -> null
        }
    }

    /** Search key: the bare phrase without annotations, "to"/"sich" and sb./etw. placeholders, folded. */
    fun key(raw: String, lang: Lang): String {
        var s = raw.replace(bracket, " ").replace(curly, " ").replace(angle, " ").replace(paren, " ")
        s = if (lang == Lang.EN) s.replace(placeholderEn, " ") else s.replace(placeholderDe, " ")
        s = s.replace(spaces, " ").trim()
        if (lang == Lang.EN && s.startsWith("to ", ignoreCase = true) && s.length > 3) s = s.substring(3)
        if (lang == Lang.DE && s.startsWith("sich ", ignoreCase = true) && s.length > 5) s = s.substring(5)
        return Text.fold(s).trim(' ', '.', '-')
    }

    /** Text for display: drops grammar braces and abbreviations, keeps comments and optional parts. */
    fun display(raw: String): String =
        raw.replace(curly, " ").replace(angle, " ").replace(Regex("\\s+"), " ").trim()

    /** Text of the word only, without any annotation (for card fronts and headings). */
    fun bare(raw: String): String =
        raw.replace(bracket, " ").replace(curly, " ").replace(angle, " ").replace(Regex("\\s+"), " ").trim()

    /** The hints that tell senses apart: `[...]` and `(...)` contents of a side. */
    fun hints(raw: String): List<String> {
        val out = mutableListOf<String>()
        bracket.findAll(raw).forEach { out += it.value.trim('[', ']').trim() }
        paren.findAll(raw).forEach { out += it.value.trim('(', ')').trim() }
        return out.filter { it.isNotEmpty() }
    }

    /** "[fin.] [geogr.]" -> "finance, geography" with the common dict.cc subject codes spelled out. */
    fun subjectNames(subjects: String): List<String> =
        bracket.findAll(subjects).map { it.value.trim('[', ']').trim() }.map { subjectName(it) }.toList()

    private val subjectMap = mapOf(
        "fin." to "finance", "geogr." to "geography", "econ." to "economics", "law" to "law", "med." to "medicine",
        "comp." to "computing", "tech." to "technology", "biol." to "biology", "chem." to "chemistry",
        "phys." to "physics", "math." to "maths", "mus." to "music", "sports" to "sports", "zool." to "zoology",
        "bot." to "botany", "gastr." to "food", "cook." to "cooking", "mil." to "military", "pol." to "politics",
        "relig." to "religion", "hist." to "history", "ling." to "linguistics", "naut." to "nautical",
        "aviat." to "aviation", "electr." to "electrical", "constr." to "construction", "agr." to "agriculture",
        "art" to "art", "lit." to "literature", "philos." to "philosophy", "psych." to "psychology",
        "transp." to "transport", "automot." to "cars", "telecom." to "telecoms", "jobs" to "jobs",
        "insur." to "insurance", "stocks" to "stocks", "acc." to "accounting", "admin." to "admin",
        "educ." to "education", "games" to "games", "film" to "film", "Internet" to "internet",
        "weapons" to "weapons", "textil." to "textiles", "geol." to "geology", "astron." to "astronomy",
        "archi." to "architecture", "mineral." to "minerals", "spec." to "specialist", "hunting" to "hunting",
        "theatre" to "theatre", "unit" to "unit", "print" to "printing", "RadioTV" to "radio/TV",
        "photo." to "photography", "rail" to "rail", "anat." to "anatomy", "pharm." to "pharmacy",
    )

    fun subjectName(code: String): String = subjectMap[code] ?: code.trimEnd('.')
}
