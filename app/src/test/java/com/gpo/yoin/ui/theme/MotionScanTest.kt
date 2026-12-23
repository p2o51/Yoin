package com.gpo.yoin.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionScanTest {

    private fun rules(source: String) = MotionScan.scan(source.trimIndent()).map { it.rule }

    @Test
    fun a_spec_made_in_place_is_found_typed_or_not() {
        assertEquals(listOf("spring"), rules("val s = spring<Float>(0.6f, 260f)"))
        assertEquals(listOf("spring"), rules("val s = spring<Map<Int, Float>>(0.6f)"))
        assertEquals(listOf("tween"), rules("x.animateTo(1f, tween(90))"))
        assertEquals(listOf("keyframes"), rules("val k = keyframes<Float> { 1f at 20 }"))
        assertEquals(listOf("fadeIn", "expandVertically"), rules("enter = fadeIn() + expandVertically(),"))
    }

    @Test
    fun yoinMotion_and_names_that_only_look_alike_are_not() {
        assertEquals(emptyList<String>(), rules("enter = YoinMotion.fadeIn(role) + YoinMotion.expandVertically(role)"))
        assertEquals(emptyList<String>(), rules("private fun <T> spring(): Spec<T> = YoinMotion.spatialSpring<T>()"))
        assertEquals(emptyList<String>(), rules("animateTo(1f, spring)"))
    }

    @Test
    fun a_call_that_names_no_spec_is_found_over_any_number_of_lines() {
        assertEquals(listOf("animateContentSize"), rules("Modifier.animateContentSize()"))
        assertEquals(
            listOf("animateColorAsState"),
            rules(
                """
                val color by animateColorAsState(
                    targetValue = lerp(a, b, if (on) 1f else 0f),
                    label = "a (b",
                )
                """,
            ),
        )
        assertEquals(listOf("AnimatedVisibility"), rules("AnimatedVisibility(visible = open, enter = YoinMotion.fadeIn(role)) { }"))
        assertEquals(listOf("AnimatedContent"), rules("AnimatedContent(targetState = state, label = \"x\") { }"))
        assertEquals(listOf("Crossfade"), rules("Crossfade(state) { }"))
    }

    @Test
    fun a_spec_by_name_or_in_its_place_is_enough() {
        assertEquals(emptyList<String>(), rules("val a by animateFloatAsState(if (on) 1f else 0f, YoinMotion.defaultEffectsSpec(), label = \"a\")"))
        assertEquals(emptyList<String>(), rules("Modifier.animateContentSize(YoinMotion.defaultSpatialSpec())"))
        assertEquals(
            emptyList<String>(),
            rules(
                """
                AnimatedVisibility(
                    visible = open, // a remark, with a comma
                    enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                ) { }
                """,
            ),
        )
    }

    @Test
    fun comments_and_strings_are_not_code() {
        assertEquals(emptyList<String>(), rules("// tween(90)\n/* a /* nested */ spring( */\nval s = \"tween(\${f(\"fadeIn(\")}) spring(\"\nval c = '\"'"))
        assertEquals(listOf("tween"), rules("val q = '\"'; val t = tween(90)"))
    }

    @Test
    fun a_reason_lets_a_clock_be_and_only_a_reason() {
        assertEquals(emptyList<String>(), rules("// motion-allow: a loop\nval t = tween(90)"))
        assertEquals(emptyList<String>(), rules("val t = tween(90) // motion-allow: a loop"))
        assertEquals(listOf("tween"), rules("// motion-allow:\nval t = tween(90)"))
        assertEquals(listOf("tween"), rules("// motion-allow: a loop\n\nval t = tween(90)"))
    }

    @Test
    fun a_hit_says_where_and_what() {
        val hit = MotionScan.scan("val a = 1\n    val t = tween(90)\n").single()
        assertEquals(2 to "val t = tween(90)", hit.line to hit.code)
    }
}
