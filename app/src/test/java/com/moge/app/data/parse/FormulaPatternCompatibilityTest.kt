package com.moge.app.data.parse

import java.lang.reflect.Modifier
import java.util.regex.Pattern
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JDK accepts an unmatched '}' which fails class initialization on Android.
 * Check the *expanded* patterns, including Kotlin constants interpolated in them.
 * FormulaPreparationDeviceTest additionally exercises the real Android compiler. */
class FormulaPatternCompatibilityTest {
    @Test fun formulaInitializersEscapeLiteralClosingBraces() {
        val patterns = listOf(
            "com.moge.app.data.parse.JsonEscapeAmbiguityKt",
            "com.moge.app.data.parse.MarkdownPreparationKt",
            "com.moge.app.ui.figure.PlotLabelLayoutKt",
        ).flatMap { name ->
            Class.forName(name).declaredFields.mapNotNull { field ->
                if (!Modifier.isStatic(field.modifiers) || field.type !in listOf(Regex::class.java, Pattern::class.java)) {
                    return@mapNotNull null
                }
                field.isAccessible = true
                field.get(null)?.toString()
            }
        }
        assertTrue("Both wire and Markdown forms must be covered", patterns.count { "aligned" in it } >= 2)
        patterns.forEach { assertFalse("ICU rejects a bare closing brace in $it", hasUnmatchedBrace(it)) }
    }

    @Test fun distinguishesLiteralBracesFromCharacterClassesAndQuantifiers() {
        assertTrue(hasUnmatchedBrace("""\\begin\{aligned}"""))
        assertTrue(hasUnmatchedBrace("""\\{1,2}begin\{aligned}"""))
        assertTrue(hasUnmatchedBrace("""\\}"""))
        assertFalse(hasUnmatchedBrace("""\\{1,2}begin\{aligned\}"""))
        assertFalse(hasUnmatchedBrace("""[{}]\p{L}{1,}"""))
    }

    private fun hasUnmatchedBrace(pattern: String): Boolean {
        var escaped = false
        var inClass = false
        var open = false
        for (ch in pattern) {
            when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == ']' -> inClass = false
                inClass -> continue
                ch == '[' -> inClass = true
                ch == '{' -> open = true
                ch == '}' -> if (!open) return true else open = false
            }
        }
        return false
    }
}
