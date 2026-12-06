package com.yingwang.chinesechess

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * English is the default (values/), Chinese is in values-zh, and values-b+zh+Hant is an identical
 * copy of it for Traditional Chinese systems, which since Android 7 do not match values-zh. An
 * entry only a Chinese folder has would be missing on every other phone and crash there, so the
 * folders are checked against each other here.
 */
class ResourceLocalesTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val chineseFolders = listOf("values-zh", "values-b+zh+Hant")
    private val textTypes = setOf("string", "string-array", "plurals")

    /** One resource: its type (string, string-array, bool, ...), name, and items for an array. */
    private data class Entry(val type: String, val name: String, val translatable: Boolean, val items: Int)

    private fun entries(folder: String): List<Entry> {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = File(res, folder).listFiles().orEmpty().filter { it.name.endsWith(".xml") }.sortedBy { it.name }
        return files.flatMap { file ->
            val nodes = builder.parse(file).documentElement.childNodes
            (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>().map { e ->
                Entry(
                    e.tagName, e.getAttribute("name"), e.getAttribute("translatable") != "false",
                    e.getElementsByTagName("item").length
                )
            }
        }
    }

    @Test
    fun everyChineseEntryHasAnEnglishDefault() {
        val defaults = entries("values").associateBy { it.type to it.name }
        for (folder in chineseFolders) {
            val localized = entries(folder)
            assertTrue("$folder has no resources", localized.isNotEmpty())
            for (entry in localized) {
                val default = defaults[entry.type to entry.name]
                assertNotNull("$folder has ${entry.type} ${entry.name}, values/ does not", default)
                // An untranslatable string (games-ids.xml) belongs in values/ only.
                assertTrue("${entry.name} is untranslatable but in $folder", entry.translatable && default!!.translatable)
                // The arrays are indexed by enum ordinals; a shorter one would throw.
                if (entry.type == "string-array") {
                    assertEquals("${entry.name} has a different length in $folder", default!!.items, entry.items)
                }
            }
        }
    }

    @Test
    fun everyEnglishStringHasAChineseOne() {
        val chinese = entries("values-zh").map { it.type to it.name }.toSet()
        val missing = entries("values").filter { it.translatable && it.type in textTypes }
            .map { it.type to it.name }.filter { it !in chinese }
        assertEquals("Strings with no Chinese in values-zh", emptyList<Pair<String, String>>(), missing)
    }

    @Test
    fun traditionalChineseIsAnExactCopyOfValuesZh() {
        val zh = File(res, "values-zh")
        val hant = File(res, "values-b+zh+Hant")
        val names = zh.list().orEmpty().sorted()
        assertTrue("values-zh is empty", names.isNotEmpty())
        assertEquals(names, hant.list().orEmpty().sorted())
        for (name in names) {
            assertArrayEquals(
                "$name differs between values-zh and values-b+zh+Hant",
                File(zh, name).readBytes(), File(hant, name).readBytes()
            )
        }
    }
}
