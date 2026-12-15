package uz.harfix.app.keyboard

import java.io.InputStream

/**
 * Next-word suggestions: after "assalomu " the strip offers "alaykum". Built-in pairs come from
 * assets/dict/uz-next.txt (android/tools/next_words.txt); the pairs the user types most come
 * first (kept by [UserWords], on the phone only).
 */
class NextWords(private val pairs: Map<String, List<Pair<String, Int>>>) {

    /** Up to [limit] words that may follow [prev], the user's own habits first. */
    fun predict(prev: String, user: UserWords?, limit: Int = 3): List<String> {
        val key = Dictionary.normalize(prev)
        val out = LinkedHashSet<String>()
        user?.nextAfter(key)?.forEach { if (out.size < limit) out.add(it) }
        pairs[key]?.forEach { (w, _) -> if (out.size < limit) out.add(w) }
        return out.toList()
    }

    companion object {
        fun parse(lines: Sequence<String>): NextWords {
            val map = HashMap<String, ArrayList<Pair<String, Int>>>()
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val p = line.split('\t')
                if (p.size < 3) continue
                val n = p[2].trim().toIntOrNull() ?: continue
                map.getOrPut(Dictionary.normalize(p[0])) { ArrayList() }.add(p[1] to n)
            }
            for (list in map.values) list.sortByDescending { it.second }
            return NextWords(map)
        }

        fun load(input: InputStream): NextWords = input.bufferedReader(Charsets.UTF_8).useLines { parse(it) }

        /**
         * The word right before the cursor when only spaces follow it ("Assalomu " → "Assalomu");
         * null after punctuation, a new line or at the start, where a new thought begins.
         */
        fun previousWord(before: CharSequence): String? {
            var end = before.length
            if (end == 0 || before[end - 1] != ' ') return null
            while (end > 0 && before[end - 1] == ' ') end--
            val word = Suggest.wordBefore(before.subSequence(0, end))
            return word.takeIf { it.length >= 2 }
        }
    }
}
