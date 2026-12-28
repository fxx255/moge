package com.moge.app.data.parse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StreamingPartialJsonTest {
    private fun assertPreview(prefix: String, expected: String) =
        assertEquals(prefix, Json.parseToJsonElement(expected), StreamingPartialJson.objectOrNull(prefix))

    @Test fun preservesEveryCompleteValueAndDropsOnlyDanglingKeysOrCommas() {
        assertPreview("""  { "x":{"min": -2,"max":2}, "series":[{"points":[[1,2],[3,""",
            """{"x":{"min":-2,"max":2},"series":[{"points":[[1,2],[3]]}]}""")
        for (tail in listOf("", ",", ", ", ",\"se", ",\"series\"", ",\"series\":", ",\"series\": n", ",}")) {
            assertPreview("""{"type":"plot"""" + tail, """{"type":"plot"}""")
        }
        assertPreview("""{"series":[true,false,null,fa""", """{"series":[true,false,null]}""")
        assertPreview("""{"v":[1,2,],"b":true""", """{"v":[1,2],"b":true}""")
    }

    @Test fun danglingEscapeOrUnicodeDoesNotCorruptThePreviousFormula() {
        val raw = """{"expr":"\\frac{x}{y} \"a,}[]\" """
        for (tail in listOf("\\", "\\u", "\\u4", "\\u4E0", "\\uD83C", "\\uD83C\\uDF", "\uD83C")) {
            assertEquals("\\frac{x}{y} \"a,}[]\" ", StreamingPartialJson.objectOrNull(raw + tail)
                ?.get("expr")?.jsonPrimitive?.content)
        }
        assertEquals("一🍃", StreamingPartialJson.objectOrNull("""{"a":"\u4E00\uD83C\uDF43""")
            ?.get("a")?.jsonPrimitive?.content)
    }

    @Test fun partialSignsFractionsAndExponentsKeepOnlyFiniteMantissas() {
        for ((tail, value) in mapOf("-" to "[]", "-3." to "[-3]", "1e" to "[1]",
            "9.05E-" to "[9.05]", "4e+" to "[4]", "-1.0e-2" to "[-1.0e-2]")) {
            assertPreview("""{"v":[""" + tail, """{"v":$value}""")
        }
    }

    @Test fun everySplitOfANestedToolArgumentCanBeReadWithoutChangingTheFinalObject() {
        val complete = """{"figure_id":2,"type":"plot","spec":{"x":{"min":-2.1e-3,"max":3},"title":"x, [\"\\pi\"] 一🍃","series":[{"expr":"sin(x)","fill":true},{"points":[[0,1],[3,2]]}],"legend":false}}"""
        for (end in 1..complete.length) {
            assertNotNull("cut at $end", StreamingPartialJson.objectOrNull(complete.take(end)))
        }
        assertEquals(Json.parseToJsonElement(complete).jsonObject, StreamingPartialJson.objectOrNull(complete))
    }

    @Test fun malformedInteriorExcessDepthAndOversizeDoNotReachRendering() {
        for (bad in listOf("", "{}", "true", "[]", """{"k":1 "x":2}""",
            """{"a":01,"b":2}""", """{"a":1e999""", """{"a":"\q""", """{"a":"\u43x""",
            """{"a":[,]}""", """{"a":"\uDD00"}""", """{"a":"\uD83Cfoo"}""",
            """{"a":[1}""", """{"a":-,"b":0}""", """{"a":truee""", """{"a":1,,2""",
            """{"a":""" + "[".repeat(41), """{"a":"""" + " ".repeat(82_000))) {
            if (bad == "{}") assertPreview(bad, bad)
            else assertNull(bad.take(48), StreamingPartialJson.objectOrNull(bad))
        }
    }
}
