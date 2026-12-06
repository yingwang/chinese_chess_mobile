package com.yingwang.chinesechess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Each translation of a string takes the same format arguments as the English one: the code
 * passes the same arguments whatever the language, and a translation that asks for one more
 * (about_body did, before its last line was dropped) throws when it is shown.
 */
class StringArgumentsTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val translations = listOf("values-zh", "values-b+zh+Hant")
    /** A format argument such as %1$s or %2$d; %% is a percent sign and is taken out first. */
    private val argument = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z]""")

    /** Every string in [folder] with the format arguments it takes. */
    private fun arguments(folder: String): Map<String, Set<String>> {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = File(res, folder).listFiles().orEmpty().filter { it.name.endsWith(".xml") }
        return files.flatMap { file ->
            val nodes = builder.parse(file).documentElement.childNodes
            (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>()
                .filter { it.tagName == "string" }
                .map { e -> e.getAttribute("name") to argument.findAll(e.textContent.replace("%%", "")).map { it.value }.toSet() }
        }.toMap()
    }

    @Test
    fun translationsTakeTheArgumentsTheEnglishDoes() {
        val english = arguments("values")
        assertTrue("no strings in values/", english.isNotEmpty())
        for (folder in translations) {
            for ((name, args) in arguments(folder)) {
                val default = english[name] ?: continue
                assertEquals("$name in $folder", default, args)
            }
        }
    }

    @Test
    fun aboutTakesTheVersionAlone() {
        // MainActivity.showAboutDialog passes the version name and nothing else.
        assertEquals(setOf("%1\$s"), arguments("values")["about_body"])
    }
}
