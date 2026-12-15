package uz.harfix.app.keyboard

import android.content.Context

/**
 * The dictionary, loaded once per process and shared by the keyboard and the spell checker
 * (both run in ":keyboard"). [get] reads the assets the first time: call it off the main thread.
 */
object Lexicon {
    @Volatile private var dict: Dictionary? = null

    /** Next-word pairs, loaded with the dictionary; null until then. */
    @Volatile var next: NextWords? = null
        private set

    /** Already loaded, or null. */
    fun now(): Dictionary? = dict

    fun get(context: Context): Dictionary? {
        dict?.let { return it }
        synchronized(this) {
            dict?.let { return it }
            val a = context.applicationContext.assets
            val loaded = try {
                a.open("dict/uz.txt").use { main ->
                    a.open("dict/uz-extra.txt").use { extra ->
                        a.open("dict/en.txt").use { en -> Dictionary.load(main, extra, en) }
                    }
                }
            } catch (_: Exception) {
                null
            }
            next = try {
                a.open("dict/uz-next.txt").use { NextWords.load(it) }
            } catch (_: Exception) {
                null
            }
            dict = loaded
            return loaded
        }
    }
}
