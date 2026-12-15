package uz.harfix.app.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NextWordsTest {
    private val next = File("src/main/assets/dict/uz-next.txt").inputStream().use { NextWords.load(it) }

    @Test
    fun commonPairs() {
        assertEquals("alaykum", next.predict("Assalomu", null).first())
        assertTrue(next.predict("xayrli", null).containsAll(listOf("tun", "kun")))
        assertTrue(next.predict("katta", null).contains("rahmat"))
        assertTrue(next.predict("tuğilgan", null).first().startsWith("kun"))
        assertTrue(next.predict("qwerty", null).isEmpty())
        assertTrue(next.predict("assalomu", null).size <= 3)
    }

    @Test
    fun previousWordOnlyAfterSpaces() {
        assertEquals("Assalomu", NextWords.previousWord("Assalomu "))
        assertEquals("katta", NextWords.previousWord("Salom, katta  "))
        assertNull(NextWords.previousWord("Assalomu")) // still typing it
        assertNull(NextWords.previousWord("Salom, ")) // after punctuation a new thought begins
        assertNull(NextWords.previousWord("Salom.\n"))
        assertNull(NextWords.previousWord(""))
    }

    @Test
    fun usersOwnPairsComeFirstAndAreKept() {
        val dir = Files.createTempDirectory("words").toFile()
        val user = UserWords(File(dir, "w.txt"), File(dir, "d.txt"), File(dir, "p.txt"))
        user.learnPair("Assalomu", "aleykum")
        assertEquals("alaykum", next.predict("assalomu", user).first()) // once is not a habit yet
        user.learnPair("assalomu", "aleykum")
        assertEquals("aleykum", next.predict("assalomu", user).first())
        assertTrue(next.predict("assalomu", user).contains("alaykum"))
        user.save()
        val again = UserWords(File(dir, "w.txt"), File(dir, "d.txt"), File(dir, "p.txt"))
        again.load()
        assertEquals(listOf("aleykum"), again.nextAfter("assalomu"))
        again.clear()
        assertTrue(again.nextAfter("assalomu").isEmpty())
        assertTrue(!File(dir, "p.txt").exists())
    }
}
