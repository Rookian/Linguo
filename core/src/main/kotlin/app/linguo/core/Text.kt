package app.linguo.core

/** Language side of a dictionary entry or a lookup. */
enum class Lang { EN, DE;
    val other: Lang get() = if (this == EN) DE else EN
}

object Text {
    private val spaces = Regex("\\s+")
    private val umlautChars = Regex("[äöüÄÖÜß]")

    /**
     * Search key used on both the stored side and the query, so that
     * "Strasse" finds "Straße", "uber" and "ueber" find "über".
     */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s.lowercase()) {
            when (ch) {
                'ä', 'à', 'á', 'â' -> sb.append('a')
                'ö', 'ó', 'ò', 'ô' -> sb.append('o')
                'ü', 'ú', 'ù', 'û' -> sb.append('u')
                'é', 'è', 'ê' -> sb.append('e')
                'ß' -> sb.append("ss")
                '’', '\'' -> sb.append('\'')
                else -> if (ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '.') sb.append(ch) else sb.append(' ')
            }
        }
        var r = sb.toString()
        // German transliterations ae/oe/ue -> a/o/u (applied on both sides, so it stays consistent)
        r = r.replace("ae", "a").replace("oe", "o").replace("ue", "u")
        return r.replace(spaces, " ").trim()
    }

    fun looksGerman(query: String): Boolean = umlautChars.containsMatchIn(query)

    fun levenshtein(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > max) return max + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private val irregularEn = mapOf(
        "went" to "go", "gone" to "go", "was" to "be", "were" to "be", "been" to "be", "is" to "be", "are" to "be",
        "had" to "have", "has" to "have", "did" to "do", "done" to "do", "said" to "say", "made" to "make",
        "took" to "take", "taken" to "take", "came" to "come", "saw" to "see", "seen" to "see", "knew" to "know",
        "known" to "know", "got" to "get", "gotten" to "get", "gave" to "give", "given" to "give", "found" to "find",
        "thought" to "think", "told" to "tell", "became" to "become", "left" to "leave", "felt" to "feel",
        "brought" to "bring", "began" to "begin", "begun" to "begin", "kept" to "keep", "held" to "hold",
        "wrote" to "write", "written" to "write", "stood" to "stand", "heard" to "hear", "meant" to "mean",
        "met" to "meet", "ran" to "run", "paid" to "pay", "sat" to "sit", "spoke" to "speak", "spoken" to "speak",
        "lay" to "lie", "led" to "lead", "grew" to "grow", "grown" to "grow", "lost" to "lose", "fell" to "fall",
        "fallen" to "fall", "sent" to "send", "built" to "build", "understood" to "understand", "drew" to "draw",
        "drawn" to "draw", "broke" to "break", "broken" to "break", "spent" to "spend", "rose" to "rise",
        "risen" to "rise", "drove" to "drive", "driven" to "drive", "bought" to "buy", "wore" to "wear",
        "worn" to "wear", "chose" to "choose", "chosen" to "choose", "sought" to "seek", "threw" to "throw",
        "thrown" to "throw", "caught" to "catch", "dealt" to "deal", "won" to "win", "forgot" to "forget",
        "forgotten" to "forget", "taught" to "teach", "ate" to "eat", "eaten" to "eat", "fought" to "fight",
        "flew" to "fly", "flown" to "fly", "slept" to "sleep", "sold" to "sell", "struck" to "strike",
        "men" to "man", "women" to "woman", "children" to "child", "feet" to "foot", "teeth" to "tooth",
        "mice" to "mouse", "people" to "person", "better" to "good", "best" to "good", "worse" to "bad", "worst" to "bad",
    )

    /**
     * Possible base forms of an inflected word, best guess first. Used only when the
     * exact word has no entry ("went" -> go, "Häuser" -> Haus).
     */
    fun baseForms(word: String, lang: Lang): List<String> {
        val w = word.lowercase().trim()
        val out = LinkedHashSet<String>()
        if (lang == Lang.EN) {
            irregularEn[w]?.let { out += it }
            if (w.endsWith("ies") && w.length > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("ied") && w.length > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("es") && w.length > 3) out += w.dropLast(2)
            if (w.endsWith("s") && w.length > 2 && !w.endsWith("ss")) out += w.dropLast(1)
            if (w.endsWith("ing") && w.length > 5) {
                val stem = w.dropLast(3)
                out += stem; out += stem + "e"
                if (stem.length > 2 && stem.last() == stem[stem.length - 2]) out += stem.dropLast(1)
            }
            if (w.endsWith("ed") && w.length > 4) {
                val stem = w.dropLast(2)
                out += stem; out += w.dropLast(1)
                if (stem.length > 2 && stem.last() == stem[stem.length - 2]) out += stem.dropLast(1)
            }
            if (w.endsWith("er") && w.length > 4) { out += w.dropLast(2); out += w.dropLast(1) }
            if (w.endsWith("est") && w.length > 5) { out += w.dropLast(3); out += w.dropLast(2) }
            if (w.endsWith("ly") && w.length > 4) out += w.dropLast(2)
        } else {
            // Common German plural/case endings, and umlaut plural (Häuser -> Haus)
            val endings = listOf("ern", "er", "en", "nen", "n", "e", "es", "s")
            for (e in endings) if (w.endsWith(e) && w.length > e.length + 2) {
                val stem = w.dropLast(e.length)
                out += stem
                out += deUmlaut(stem)
            }
            out += deUmlaut(w)
            // verbs: ging/gegangen are rare enough to skip; strip ge- participles
            if (w.startsWith("ge") && (w.endsWith("t") || w.endsWith("en")) && w.length > 5) {
                val core = w.removePrefix("ge")
                out += core.removeSuffix("t") + "en"
                out += core
            }
            if (w.endsWith("st") || w.endsWith("te")) out += w.dropLast(2) + "en"
            if (w.endsWith("t") && w.length > 3) out += w.dropLast(1) + "en"
        }
        out.remove(w)
        return out.filter { it.length >= 2 }
    }

    private fun deUmlaut(s: String): String {
        val i = s.lastIndexOfAny(charArrayOf('ä', 'ö', 'ü'))
        if (i < 0) return s
        val repl = when (s[i]) { 'ä' -> 'a'; 'ö' -> 'o'; else -> 'u' }
        return s.substring(0, i) + repl + s.substring(i + 1)
    }
}
