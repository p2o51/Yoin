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
    fun a_transition_called_with_a_lambda_alone_is_found() {
        assertEquals(
            listOf("slideInVertically", "slideOutVertically"),
            rules("AnimatedVisibility(visible = open, enter = slideInVertically { it }, exit = slideOutVertically { it }) { }"),
        )
        assertEquals(listOf("expandVertically"), rules("enter = expandVertically { 0 },"))
        assertEquals(emptyList<String>(), rules("enter = YoinMotion.slideInVertically(role) { it }"))
    }

    @Test
    fun a_spec_by_its_class_or_under_another_name_is_found() {
        assertEquals(listOf("SpringSpec"), rules("val s = SpringSpec<Float>(0.3f, 90f)"))
        assertEquals(listOf("FloatTweenSpec"), rules("val s = FloatTweenSpec(9)"))
        assertEquals(emptyList<String>(), rules("(this as? SpringSpec<Float>)?.let { it.stiffness }"))
        assertEquals(listOf("tween"), rules("import androidx.compose.animation.core.tween as t"))
        assertEquals(listOf("fadeIn"), rules("import androidx.compose.animation.fadeIn as appear"))
        assertEquals(emptyList<String>(), rules("import androidx.compose.animation.core.tween"))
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
    fun each_spec_counts_by_its_own_name_or_place() {
        assertEquals(emptyList<String>(), rules("AnimatedVisibility(open, Modifier, enterSpec, exit = exitSpec) { }"))
        assertEquals(listOf("AnimatedVisibility"), rules("AnimatedVisibility(open, Modifier, enterSpec) { }"))
        assertEquals(emptyList<String>(), rules("transition.Crossfade(Modifier, spec) { }"))
        assertEquals(listOf("Crossfade"), rules("Crossfade(state, Modifier) { }"))
        assertEquals(listOf("animateValueAsState"), rules("val v by animateValueAsState(target, converter)"))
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
        assertEquals(emptyList<String>(), rules("// motion-allow: a reason that\n// takes two lines\nval t = tween(90)"))
        assertEquals(listOf("tween"), rules("// motion-allow:\nval t = tween(90)"))
        assertEquals(listOf("tween"), rules("// motion-allow: a loop\n\nval t = tween(90)"))
    }

    @Test
    fun a_hit_says_where_and_what() {
        val hit = MotionScan.scan("val a = 1\n    val t = tween(90)\n").single()
        assertEquals(2 to "val t = tween(90)", hit.line to hit.code)
    }
}
