package uz.harfix.app.keyboard

import android.service.textservice.SpellCheckerService
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import java.io.File

/**
 * Harfix as the phone's spell checker (Settings → Languages → Spell checker). The usual checkers
 * do not know the new alphabet and underline ö ğ ş ç words in red. This one knows the keyboard's
 * dictionary, Uzbek endings, English and the user's words, and marks a word only when it is a
 * typo the keyboard would correct, offering the corrections.
 */
class HarfixSpellChecker : SpellCheckerService() {
    override fun createSession(): Session = object : Session() {
        private var user: UserWords? = null

        override fun onCreate() {
            val u = UserWords(File(filesDir, UserWords.FILE), File(filesDir, UserWords.DICT_FILE))
            try {
                u.load()
                u.loadDictionary()
            } catch (_: Exception) {
            }
            user = u
        }

        override fun onGetSuggestions(textInfo: TextInfo, suggestionsLimit: Int): SuggestionsInfo {
            val dict = Lexicon.get(this@HarfixSpellChecker) ?: return ok()
            val typo = SpellCheck.check(dict, user, textInfo.text ?: "", maxOf(1, suggestionsLimit))
                ?: return ok()
            return SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO, typo.toTypedArray())
        }

        private fun ok() = SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, emptyArray())
    }
}

/** What the spell checker says about a word (pure, so it is tested). */
object SpellCheck {
    /** Corrections when [word] is a typo the keyboard is sure about, else null (the word is fine). */
    fun check(dict: Dictionary, user: UserWords?, word: String, limit: Int): List<String>? {
        val w = word.trim()
        if (w.length < 2 || w.any { !(it.isLetter() || Dictionary.normalize(it.toString()) == "'") }) return null
        // Cyrillic and other scripts: not ours to judge
        if (w.any { it.isLetter() && it.code > 0x24F }) return null
        val r = Suggest.forWord(dict, user, w)
        val fix = r.autocorrect ?: return null
        if (fix == w) return null
        return (listOf(fix) + r.words.filter { !it.startsWith(Suggest.ADD) && it != w && it != fix }).take(limit)
    }
}
