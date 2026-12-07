package com.yingwang.chinesechess

import com.yingwang.chinesechess.ai.MatePattern
import com.yingwang.chinesechess.ai.Opening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Each mate and opening name has its string (NameText): the one named after it, whose Chinese is
 * the name the code knows it by, and an English one no longer than a short line.
 */
class NameTextTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "$folder/strings.xml")).documentElement.childNodes
        return (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>()
            .filter { it.tagName == "string" }.associate { it.getAttribute("name") to it.textContent }
    }

    private fun id(name: String): Int = R.string::class.java.getField(name).getInt(null)

    @Test
    fun everyMateHasItsString() {
        val zh = strings("values-zh")
        val en = strings("values")
        for (pattern in MatePattern.values()) {
            val name = "mate_" + pattern.name.lowercase()
            assertEquals(name, id(name), NameText.mate(pattern))
            assertEquals(name, pattern.chinese, zh[name])
            assertTrue("$name: ${en[name]}", en[name].orEmpty().length in 1..24)
        }
    }

    @Test
    fun everyOpeningHasItsString() {
        val zh = strings("values-zh")
        val en = strings("values")
        for (opening in Opening.values()) {
            val name = "opening_" + opening.name.lowercase()
            assertEquals(name, id(name), NameText.opening(opening))
            assertEquals(name, opening.chinese, zh[name])
            assertTrue("$name: ${en[name]}", en[name].orEmpty().length in 1..32)
        }
    }
}
