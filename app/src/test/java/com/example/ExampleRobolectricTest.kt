package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.MayaDatabase
import com.example.data.MayaPreferences
import com.example.data.MayaRepository
import android.graphics.Bitmap
import android.graphics.Rect
import com.example.engine.AccessibilityUiNode
import com.example.engine.DeviceTelemetryEngine
import com.example.engine.FuzzyAppResolver
import com.example.engine.LiveScreenMirrorBus
import com.example.engine.OfflineSkillRouter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Maya standalone identity`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Maya", context.getString(R.string.app_name))
    }

    @Test
    fun `room database seeds all 6 brain providers and 9 Stark protocols`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MayaDatabase.getInstance(context)
        val repo = MayaRepository(db.mayaDao(), MayaPreferences(context))
        repo.ensureSeeded()

        val providers = repo.getProvidersOnce()
        val protocols = repo.getProtocolsOnce()
        assertEquals(6, providers.size)
        assertEquals("firebase_gemini", providers.first().id)
        assertEquals(9, protocols.size)
    }

    @Test
    fun `offline skill router handles zero-latency time, live vision explain, and live hand control`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MayaDatabase.getInstance(context)
        val repo = MayaRepository(db.mayaDao(), MayaPreferences(context))
        repo.ensureSeeded()

        val router = OfflineSkillRouter(
            telemetry = DeviceTelemetryEngine(context),
            appResolver = FuzzyAppResolver(context, repo),
            repository = repo
        )

        val timeResult = router.tryHandle("What is the current time?")
        assertTrue(timeResult.handled)
        assertTrue(timeResult.replyText.contains("currently"))

        val explainResult = router.tryHandle("Explain what is on my screen right now")
        assertTrue(explainResult.handled)
        assertEquals("Explain what is on my screen right now", explainResult.explainLiveScreenQuery)

        val tapResult = router.tryHandle("Tap search and type benchmarks")
        assertTrue(tapResult.handled)
        assertEquals("Tap search and type benchmarks", tapResult.launchAutonomousGoal)

        val autoResult = router.tryHandle("Open telegame and mute all chats one by one")
        assertTrue(autoResult.handled)
        assertEquals("Open telegame and mute all chats one by one", autoResult.launchAutonomousGoal)
    }

    @Test
    fun `live screen mirror bus annotates frame with Set-of-Mark and normalized grid`() {
        val frame = Bitmap.createBitmap(540, 1200, Bitmap.Config.ARGB_8888)
        val nodes = listOf(
            AccessibilityUiNode(
                index = 1,
                text = "Search",
                contentDesc = "Search bar",
                className = "EditText",
                viewId = "search_bar",
                isClickable = true,
                isEditable = true,
                isScrollable = false,
                isChecked = false,
                bounds = Rect(100, 120, 980, 240)
            )
        )
        val annotated = LiveScreenMirrorBus.annotateWithSetOfMark(
            source = frame,
            nodes = nodes,
            realScreenWidth = 1080,
            realScreenHeight = 2400
        )
        assertNotNull(annotated)
        assertEquals(540, annotated.width)
        assertEquals(1200, annotated.height)
    }

    @Test
    fun `live screen bus perceptual hash detects frame changes and diagnostic logs use unique ids`() {
        val frameA = Bitmap.createBitmap(180, 400, Bitmap.Config.ARGB_8888)
        frameA.eraseColor(android.graphics.Color.BLACK)
        val hashA1 = LiveScreenMirrorBus.computeFastPerceptualHash(frameA)
        val hashA2 = LiveScreenMirrorBus.computeFastPerceptualHash(frameA)
        assertEquals(hashA1, hashA2)

        val frameB = Bitmap.createBitmap(180, 400, Bitmap.Config.ARGB_8888)
        frameB.eraseColor(android.graphics.Color.CYAN)
        val hashB = LiveScreenMirrorBus.computeFastPerceptualHash(frameB)
        assertTrue(hashA1 != hashB)

        LiveScreenMirrorBus.publishFrame(frameA)
        LiveScreenMirrorBus.publishFrame(frameB)
        val copy = LiveScreenMirrorBus.getFreshFrameCopy()
        assertNotNull(copy)
        LiveScreenMirrorBus.setMirroringActive(false)

        com.example.engine.MissionStateBus.log("OPT", "First entry")
        com.example.engine.MissionStateBus.log("OPT", "Second entry")
        val logs = com.example.engine.MissionStateBus.diagnosticLogs.value
        assertTrue(logs.size >= 2)
        assertTrue(logs[0].id != logs[1].id)
    }
}
