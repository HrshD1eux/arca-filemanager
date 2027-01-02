package com.Hrshd1eux.filemanager.core.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.regex.Pattern
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Hardened i18n audit across all 13 resource catalogs:
 * - Key parity (missing & dangling keys)
 * - Duplicate key detection inside every strings.xml
 * - Non-blank translation enforcement
 * - Format placeholder parity (%s, %1$s, %d, etc.)
 * - <plurals> parity check
 * - Unescaped apostrophe detection (causes AAPT/runtime failures)
 */
class LocaleConsistencyTest {

    private val supportedLocales = listOf(
        "values-es",
        "values-pt",
        "values-pt-rBR",
        "values-de",
        "values-ru",
        "values-fr",
        "values-hi",
        "values-bn",
        "values-mr",
        "values-te",
        "values-ta",
        "values-gu"
    )

    private val formatPattern = Pattern.compile("%(?:\\d+\\$)?[\\-+#, 0\\(<]*\\d*(?:\\.\\d+)?[a-zA-Z%]")

    private fun findResDir(): File {
        val candidates = listOf(
            File("app/src/main/res"),
            File("src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: throw IllegalStateException("Cannot locate app/src/main/res directory")
    }

    private data class ParsedResources(
        val strings: Map<String, String>,
        val duplicates: List<String>,
        val pluralNames: Set<String>
    )

    private fun parseStringsXml(file: File): ParsedResources {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val doc = builder.parse(file)
        val stringNodes = doc.getElementsByTagName("string")

        val result = mutableMapOf<String, String>()
        val duplicates = mutableListOf<String>()
        for (i in 0 until stringNodes.length) {
            val element = stringNodes.item(i) as Element
            val name = element.getAttribute("name")
            if (result.containsKey(name)) {
                duplicates += name
            }
            result[name] = element.textContent
        }

        val pluralNodes = doc.getElementsByTagName("plurals")
        val pluralNames = mutableSetOf<String>()
        for (i in 0 until pluralNodes.length) {
            val element = pluralNodes.item(i) as Element
            pluralNames += element.getAttribute("name")
        }
        return ParsedResources(result, duplicates, pluralNames)
    }

    private fun extractPlaceholders(text: String): List<String> {
        val matcher = formatPattern.matcher(text)
        val list = mutableListOf<String>()
        while (matcher.find()) {
            val token = matcher.group()
            if (token != "%%") list.add(token)
        }
        return list.sorted()
    }

    @Test
    fun defaultStrings_hasValidUniqueNonBlankKeys() {
        val defaultFile = File(findResDir(), "values/strings.xml")
        assertTrue("Default strings.xml must exist", defaultFile.exists())
        val parsed = parseStringsXml(defaultFile)
        assertTrue("Default strings.xml should contain entries", parsed.strings.isNotEmpty())
        assertTrue("Duplicate keys in values/strings.xml: ${parsed.duplicates}", parsed.duplicates.isEmpty())

        val blankKeys = parsed.strings.filterValues { it.isBlank() }.keys
        assertTrue("Blank string entries in values/strings.xml: $blankKeys", blankKeys.isEmpty())
    }

    @Test
    fun allLocales_haveCompleteKeyPlaceholderPluralAndEscapingParity() {
        val resDir = findResDir()
        val defaultParsed = parseStringsXml(File(resDir, "values/strings.xml"))
        val defaultKeys = defaultParsed.strings.keys

        val unescapedErrors = mutableListOf<String>()

        for (localeDirName in supportedLocales) {
            val localeFile = File(resDir, "$localeDirName/strings.xml")
            assertTrue("Locale file must exist: $localeDirName/strings.xml", localeFile.exists())

            val parsed = parseStringsXml(localeFile)
            assertTrue("Duplicate keys in $localeDirName: ${parsed.duplicates}", parsed.duplicates.isEmpty())

            val missingKeys = defaultKeys - parsed.strings.keys
            val extraKeys = parsed.strings.keys - defaultKeys
            assertTrue("Missing keys in $localeDirName: $missingKeys", missingKeys.isEmpty())
            assertTrue("Extra dangling keys in $localeDirName: $extraKeys", extraKeys.isEmpty())
            assertEquals("Key count mismatch in $localeDirName", defaultKeys.size, parsed.strings.size)

            val missingPlurals = defaultParsed.pluralNames - parsed.pluralNames
            assertTrue("Missing plurals in $localeDirName: $missingPlurals", missingPlurals.isEmpty())

            for ((key, defaultText) in defaultParsed.strings) {
                val translated = parsed.strings.getValue(key)
                if (defaultText.isNotBlank()) {
                    assertTrue("Blank translation for '$key' in $localeDirName", translated.isNotBlank())
                }
                assertEquals(
                    "Format placeholder mismatch for '$key' in $localeDirName",
                    extractPlaceholders(defaultText),
                    extractPlaceholders(translated)
                )

                // Check unescaped straight apostrophe outside quoted strings
                val trimmed = translated.trim()
                if (!(trimmed.startsWith("\"") && trimmed.endsWith("\""))) {
                    val badApostrophe = Regex("""(?<!\\)'""").containsMatchIn(translated)
                    if (badApostrophe) {
                        unescapedErrors += "$localeDirName:$key"
                    }
                }
            }
        }

        assertTrue(
            "Unescaped apostrophes found (may break AAPT or Android runtime): $unescapedErrors",
            unescapedErrors.isEmpty()
        )
    }

    @Test
    fun noExtraUndocumentedValuesLocaleFoldersExist() {
        val resDir = findResDir()
        val found = resDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("values-") }
            ?.map { it.name }
            ?.filter { File(resDir, "$it/strings.xml").exists() }
            ?.toSet()
            .orEmpty()
        assertEquals(
            "supportedLocales list in LocaleConsistencyTest is out of sync with res/values-*/strings.xml",
            supportedLocales.toSet(),
            found
        )
    }
}
