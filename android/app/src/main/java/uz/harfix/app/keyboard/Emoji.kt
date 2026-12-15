package uz.harfix.app.keyboard

import android.content.Context
import android.graphics.Paint

/**
 * The emoji panel's emoji (long press on the comma opens it): every Unicode emoji, by group, in the
 * order Telegram's emoji panel shows them (assets/emoji.txt, built by android/tools/build_emoji.py).
 * The first tab holds the recently used ones. Emoji the phone's font cannot draw are left out.
 */
object Emoji {
    /** Tab icons, one per group; group 0 is "recent". */
    val ICONS = listOf("🕘", "😀", "🐻", "🍔", "⚽", "🚗", "💡", "❤️", "🏳️")

    @Volatile private var available: List<List<String>>? = null

    /** Groups from the emoji.txt format: "name<TAB>emoji emoji ..." per line. */
    fun parse(lines: Sequence<String>): List<List<String>> =
        lines.filter { it.isNotEmpty() && !it.startsWith("#") && '\t' in it }
            .map { line -> line.substringAfter('\t').split(' ').filter { it.isNotEmpty() } }
            .toList()

    /**
     * The groups the phone can draw, read once per process. Checking every emoji takes a moment:
     * call it off the main thread.
     */
    fun available(context: Context): List<List<String>> {
        available?.let { return it }
        val all = try {
            context.applicationContext.assets.open("emoji.txt").bufferedReader(Charsets.UTF_8).useLines { parse(it) }
        } catch (_: Exception) {
            emptyList()
        }
        val paint = Paint()
        val drawable = all.map { group -> group.filter { paint.hasGlyph(it) } }
        available = drawable
        return drawable
    }

    /** The groups with [recent] first. */
    fun groups(recent: List<String>, all: List<List<String>>): List<List<String>> = listOf(recent) + all

    /** [emoji] at the front of [recent], at most [max] kept. */
    fun remember(recent: List<String>, emoji: String, max: Int = 32): List<String> =
        (listOf(emoji) + recent.filter { it != emoji }).take(max)
}
