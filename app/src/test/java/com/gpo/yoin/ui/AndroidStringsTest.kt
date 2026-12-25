package com.gpo.yoin.ui

import android.content.Context
import android.content.res.Configuration
import android.icu.text.PluralRules
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.resolveProjectRoot
import com.gpo.yoin.strings.readAndroidStrings
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The shared UI's texts reach the desktop through build-logic's reader (`yoin.ui-text`), Android's through aapt. Every
 * string of the app is read both ways here, so text can move to ui/ without a change on either side.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidStringsTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun should_readEveryString_asAndroidDoes() {
        val differences = mutableListOf<String>()
        var read = 0
        val modules = listOf("app/src/main/res" to "com.gpo.yoin", "ui/components/src/sharedRes" to "com.gpo.yoin")
        for ((folder, packageName) in modules) {
            for ((values, locale) in listOf("values" to Locale.US, "values-zh-rCN" to Locale.SIMPLIFIED_CHINESE)) {
                val resources = app.createConfigurationContext(
                    Configuration(app.resources.configuration).apply { setLocale(locale) },
                ).resources
                val strings = readAndroidStrings(resolveProjectRoot().resolve(folder).resolve(values).toFile())
                strings.texts.forEach { (name, text) ->
                    val id = resources.getIdentifier(name, "string", packageName)
                    if (id == 0) return@forEach
                    read++
                    // Whether aapt folds a full-width space into a plain one depends on the machine that builds.
                    val android = resources.getString(id).replace('\u3000', ' ')
                    if (android != text) differences += "$values $name: <$text> but Android <$android>"
                }
                val rules = PluralRules.forLocale(locale)
                strings.plurals.forEach { (name, items) ->
                    val id = resources.getIdentifier(name, "plurals", packageName)
                    if (id == 0) return@forEach
                    for (count in listOf(0, 1, 2, 11)) {
                        read++
                        val android = resources.getQuantityString(id, count)
                        val text = items[rules.select(count.toDouble())] ?: items["other"]
                        if (android != text) differences += "$values $name($count): <$text> but Android <$android>"
                    }
                }
            }
        }
        assertEquals(differences.joinToString("\n"), 0, differences.size)
        assertTrue("Only $read strings read", read > 5_000)
    }
}
