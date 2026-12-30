package com.gpo.yoin.data.integration.chatgpt

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.remote.chatgpt.ChatGptConnection
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/** What other apps can reach of the ChatGPT sign-in, and where its secret can't go. */
@RunWith(RobolectricTestRunner::class)
class ChatGptOnAndroidTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun should_letOthersOpenOnlyTheReturnLink_when_manifestIsRead() {
        val packages = context.packageManager
        assertFalse(packages.getActivityInfo(ComponentName(context, ChatGptSignInActivity::class.java), 0).exported)
        val service = packages.getServiceInfo(ComponentName(context, ChatGptSignInService::class.java), 0)
        assertFalse(service.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, service.foregroundServiceType)

        val link = Intent(Intent.ACTION_VIEW, Uri.parse(ChatGptConnection.RETURN_LINK))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addCategory(Intent.CATEGORY_DEFAULT)
        val opened = packages.queryIntentActivities(link, 0).map { it.activityInfo.name }
        assertEquals(listOf(ChatGptReturnActivity::class.java.name), opened)
    }

    @Test
    fun should_doNothing_when_theLinkComesWithoutASignIn() {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse(ChatGptConnection.RETURN_LINK))
        val activity = Robolectric.buildActivity(ChatGptReturnActivity::class.java, link).create().get()

        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun should_startNothing_when_theSignInPageIsOpenedWithoutAKind() {
        val activity = Robolectric.buildActivity(ChatGptSignInActivity::class.java).create().get()

        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun should_keepTheAccountOutOfEveryBackup() {
        assertEquals(context.noBackupFilesDir, chatGptDirectory(context).parentFile)

        // Include-lists: what is not named here is not taken. A file domain would be the one to reach other files.
        val allowed = setOf(
            "database:yoin-database",
            "database:yoin-database-shm",
            "database:yoin-database-wal",
            "sharedpref:yoin_profiles.xml",
            "sharedpref:yoin_library_pins.xml",
        )
        listOf("data_extraction_rules", "backup_rules").forEach { name ->
            val rules = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$name.xml"))
            val includes = rules.getElementsByTagName("include")
            val taken = (0 until includes.length).map { includes.item(it) as Element }
                .map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }
            assertTrue(taken.isNotEmpty())
            assertEquals(name, allowed, taken.toSet())
        }
    }

    @Test
    fun should_beUnknownToSyncAndToYoinsOwnBackup() {
        // Both read Room and named settings. Neither may learn of the account, its settings or their files.
        val words = Regex("chatgpt|AiProviderStore|ai_provider", RegexOption.IGNORE_CASE)
        val sources = File("src/main/java/com/gpo/yoin/data/sync").walk().filter { it.extension == "kt" }.toList()
        assertTrue(sources.size > 20)
        val telling = sources.filter { file ->
            file.readLines().any { words.containsMatchIn(it.substringBefore("//")) }
        }
        assertEquals(emptyList<String>(), telling.map { it.name })
    }

    @Test
    @Config(sdk = [35])
    fun should_stopAtOnce_when_theSignInEndedBeforeTheServiceCameUp() {
        val holder = ChatGptSignInService.Holder(context)
        holder.start()
        val service = Robolectric.buildService(ChatGptSignInService::class.java).create()
        holder.stop()
        service.startCommand(0, 1)

        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        // It showed its notification all the same: the system ends an app that doesn't.
        assertTrue(shadowOf(service.get()).lastForegroundNotification != null)
        service.destroy()
    }
}
