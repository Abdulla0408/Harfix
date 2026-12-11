package uz.harfix.app.keyboard

/**
 * Uzbek endings: a word the dictionary lacks is still a word when it is a known stem plus endings
 * (kitoblarimizni, ketyapmanmi, işlaganmiz). Used to leave such words alone, to correct a typo in
 * the stem and keep the ending (kitbolarni → kitoblarni), and to finish an ending (ketyap → ketyapman).
 *
 * Endings are written with three letters that depend on the end of the stem:
 * I = i after a consonant, nothing after a vowel (kitob-im, ona-m);
 * S = nothing after a consonant, s after a vowel (kitob-i, ona-si);
 * A = a after a consonant, y after a vowel (kel-aman, işla-yman).
 * A g at the start becomes k after k and q after q (yurak-ka, qişloq-qa, ek-kan).
 */
object Morph {
    private const val VOWELS = "aeiouö"

    /** Most common first: completions offer them in this order. */
    private val NOUN = (
        "lar ni ga da dan ning Si Im Ing lari larni larga larda lardan larning dagi Imiz Ingiz " +
            "Imni Imga Imda Imdan Imning Ingni Ingga Ingda Ingdan Ingning Sini Siga Sida Sidan Sining Sidagi " +
            "Imizni Imizga Imizda Imizdan Imizning Ingizni Ingizga Ingizda Ingizdan Ingizning " +
            "larim laring larimiz laringiz larini lariga larida laridan larining laridagi " +
            "larimni larimga larimda larimdan laringni laringga laringda laringdan " +
            "larimizni larimizga larimizda larimizdan laringizni laringizga laringizda laringizdan " +
            "dagilar dagini dagiga niki day dek ça çi lik ligi likni likka likda likdan li siz lab çalik " +
            "dir man san miz larçi lardir dagidek gaça dagiday"
        ).split(' ')

    private val VERB = (
        "di dim ding dik dingiz dilar yapti yapman yapsan yapmiz yapsiz yaptilar " +
            "Adi Aman Asan Amiz Asiz Adilar Adigan Adiganlar moq moqçi moqçiman moqçimiz moqçisiz moqda moqdamiz " +
            "gan ganman gansan ganmiz gansiz ganlar gani ganim ganing ganimiz ganingiz ganini ganda gandan " +
            "ganligi ganligini ganlik ganidan ganiga ganidek guncha gach gani " +
            "Ib Ibdi Ibman Ibsan Ibmiz Ibsiz Ibdilar Ibdimi Ibmi " +
            "sa sam sang sak sangiz salar sin sinlar gin Ing Ingiz Ingizlar Ay Aylik " +
            "ma madi madim mading madik madingiz madilar mayapti mayapman mayapsan mayapmiz mayapsiz " +
            "maydi mayman maysan maymiz maysiz maydilar may mang mangiz magan maganman magansan maganmiz " +
            "masdan mas maslik masa masam masang masak masangiz " +
            "Iş Işni Işga Işda Işdan Işim Işing Işi Işimiz Işingiz Işdi Işadi Işyapti Işgan Işmoqda Işib Işsa " +
            "Işdim Işdik Işamiz Işaman Işing Işingiz Işmadi Işmaydi " +
            "vor vordim vording vordi vordik vordingiz voring voringiz vorgan voraman vorasiz vorsang " +
            "dimi dingmi dingizmi yaptimi yapsanmi yapsizmi Adimi Asanmi Asizmi ganmi madimi maydimi " +
            "sammi sangmi salarmi"
        ).split(' ')

    /** A little word that can follow any ending: kelyapsanmi, uyda-ku, sengina. */
    private val PARTICLES = listOf("mi", "ku", "çi", "gina", "dir", "da", "yu")

    private fun surface(ending: String, afterVowel: Boolean): String {
        val b = StringBuilder(ending.length)
        for (ch in ending) when (ch) {
            'I' -> if (!afterVowel) b.append('i')
            'S' -> if (afterVowel) b.append('s')
            'A' -> b.append(if (afterVowel) 'y' else 'a')
            else -> b.append(ch)
        }
        return b.toString()
    }

    private val ALL = (NOUN + VERB).filter { it.isNotEmpty() }.distinct()

    /** Endings as written after a vowel / a consonant, most common first. */
    private val AFTER_VOWEL: List<String> = ALL.map { surface(it, true) }.filter { it.isNotEmpty() }.distinct()
    private val AFTER_CONSONANT: List<String> = ALL.map { surface(it, false) }.filter { it.isNotEmpty() }.distinct()
    private val VOWEL_SET = AFTER_VOWEL.toHashSet()
    private val CONSONANT_SET = AFTER_CONSONANT.toHashSet()
    private val ANY_SET = VOWEL_SET + CONSONANT_SET + PARTICLES

    private fun isVowel(c: Char) = VOWELS.indexOf(c) >= 0

    /** The ending as it would be written without the k/q assimilation (yurak-ka → ga). */
    private fun plain(stem: String, rest: String): String {
        if (rest.isEmpty()) return rest
        val last = stem.last()
        return if ((last == 'k' && rest[0] == 'k') || (last == 'q' && rest[0] == 'q')) "g" + rest.substring(1) else rest
    }

    /** Can [rest] follow [stem]: an ending, an ending and a particle, or a particle? */
    fun fits(stem: String, rest: String): Boolean {
        if (stem.isEmpty() || rest.isEmpty()) return false
        val set = if (isVowel(stem.last())) VOWEL_SET else CONSONANT_SET
        val r = plain(stem, rest)
        if (r in set || rest in PARTICLES) return true
        for (p in PARTICLES) {
            if (r.length > p.length && r.endsWith(p) && r.substring(0, r.length - p.length) in set) return true
        }
        return false
    }

    /** Could [rest] be an ending of some stem (for splitting a word before its stem is known)? */
    fun looksLikeEnding(rest: String): Boolean {
        if (rest in ANY_SET) return true
        if (rest.isNotEmpty() && (rest[0] == 'k' || rest[0] == 'q') && "g" + rest.substring(1) in ANY_SET) return true
        for (p in PARTICLES) {
            if (rest.length > p.length && rest.endsWith(p) && rest.substring(0, rest.length - p.length) in ANY_SET) return true
        }
        return false
    }

    /** A stem the dictionary knows well enough to carry endings. */
    private fun stemEntry(dict: Dictionary, stem: String): Entry? {
        val e = dict.lookup(stem) ?: return null
        if (e.english || e.isName) return null
        if (stem.length >= 3 && e.weight >= 30) return e
        if (stem.length == 2 && e.weight >= 100) return e
        return null
    }

    /** The stems [stem] may stand for: itself, or k/q before a vowel (yuragi → yurak, qişloği → qişloq). */
    private fun stems(stem: String, rest: String): List<String> {
        if (rest.isEmpty() || !isVowel(rest[0])) return listOf(stem)
        return when (stem.last()) {
            'g' -> listOf(stem, stem.dropLast(1) + "k")
            'ğ' -> listOf(stem, stem.dropLast(1) + "q")
            else -> listOf(stem)
        }
    }

    /** A word read as a known [stem] (its dictionary entry) and the endings [rest]. */
    class Split(val stem: Entry, val rest: String)

    /** [key] (a search form) as a known stem and endings, or null. */
    fun split(dict: Dictionary, key: String): Split? {
        for (split in key.length - 1 downTo 2) {
            val rest = key.substring(split)
            if (!looksLikeEnding(rest)) continue
            for (s in stems(key.substring(0, split), rest)) {
                val e = stemEntry(dict, s) ?: continue
                if (fits(s, rest)) return Split(e, rest)
            }
        }
        return null
    }

    /** The known stem of [key] when the rest is endings, or null. */
    fun stemOf(dict: Dictionary, key: String): Entry? = split(dict, key)?.stem

    /**
     * The same word with a new letter in the stem, when that stem is more common: "sozlar" reads
     * as soz + lar, but people mean söz + lar.
     */
    fun twinFix(dict: Dictionary, s: Split): String? {
        val stem = s.stem.key
        val best = dict.corrections(stem, Typing.twins(stem[0]), 3, 0.5f, minWeight = 30).firstOrNull {
            it.entry.weight > s.stem.weight && !it.entry.isName && onlyTwins(stem, it.entry.key) && fits(it.entry.key, s.rest)
        } ?: return null
        return best.entry.word + s.rest
    }

    /** [a] and [b] differ only by new letters written plain (soz / söz). */
    private fun onlyTwins(a: String, b: String): Boolean {
        if (a.length != b.length || a == b) return false
        for (i in a.indices) if (a[i] != b[i] && Typing.base(a[i]) != Typing.base(b[i])) return false
        return true
    }

    /**
     * Corrections of a typo in the stem that keep the ending: kitbolarni → kitoblarni. Each is an
     * [Entry] for the whole word with the stem's weight.
     */
    fun corrections(dict: Dictionary, key: String, maxCost: (Int) -> Float, limit: Int): List<Scored> {
        val out = ArrayList<Scored>()
        var tried = 0
        for (split in key.length - 1 downTo 3) {
            val rest = key.substring(split)
            if (!looksLikeEnding(rest)) continue
            val stem = key.substring(0, split)
            if (dict.lookup(stem) != null) continue // the stem is fine: the ending is the odd part
            if (++tried > 4) break
            val found = dict.corrections(stem, Typing.twins(stem[0]), 3, maxCost(stem.length), minWeight = 30)
            for (c in found) {
                if (c.entry.isName || !fits(c.entry.key, rest)) continue
                val word = c.entry.word + rest
                out.add(Scored(Entry(word, Dictionary.normalize(word), c.entry.weight), c.cost + 0.05f))
            }
        }
        out.sortBy { it.score }
        return out.distinctBy { it.entry.key }.take(limit)
    }

    /** Words that finish the ending being typed: ketyap → ketyapti, ketyapman, ketyapsan. */
    fun completions(dict: Dictionary, key: String, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        for (split in key.length - 1 downTo 2) {
            val stem = key.substring(0, split)
            val e = stemEntry(dict, stem) ?: continue
            val typed = plain(stem, key.substring(split))
            val endings = if (isVowel(stem.last())) AFTER_VOWEL else AFTER_CONSONANT
            for (end in endings) {
                if (end.length <= typed.length || !end.startsWith(typed)) continue
                val written = if (end[0] == 'g' && (stem.last() == 'k' || stem.last() == 'q')) stem.last().toString() + end.substring(1) else end
                out.add(e.word + written)
                if (out.size >= limit) return out.toList()
            }
        }
        return out.toList()
    }
}
