package com.nabil.nexagnet.ai

import com.nabil.nexagnet.ai.cloud.GeminiCloudClient
import com.nabil.nexagnet.ai.local.CommandComplexity
import com.nabil.nexagnet.ai.local.LocalIntentEngine
import com.nabil.nexagnet.ai.router.HybridAiRouter
import com.nabil.nexagnet.domain.RouteMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridAiRouterAndLocalEngineTest {

    private val localEngine = LocalIntentEngine()
    private val cloudClient = GeminiCloudClient()
    private val router = HybridAiRouter(localEngine, cloudClient)

    @Test
    fun `parses English multi-step command locally`() {
        val plan = localEngine.parseLocalPlan("Open Chrome and search for Python tutorials")
        assertEquals(2, plan.steps.size)
        assertEquals("open_app", plan.steps[0].skillId)
        assertEquals("web_search", plan.steps[1].skillId)
        assertEquals("Python tutorials", plan.steps[1].args["query"])
    }

    @Test
    fun `parses Bengali device commands locally`() {
        val openYt = localEngine.parseLocalPlan("ইউটিউব খোলো")
        assertEquals(1, openYt.steps.size)
        assertEquals("open_app", openYt.steps[0].skillId)
        assertEquals("bn", openYt.language)

        val torch = localEngine.parseLocalPlan("ফ্ল্যাশলাইট চালু করো")
        assertEquals("toggle_flashlight", torch.steps[0].skillId)
        assertEquals(true, torch.steps[0].args["enabled"])
    }

    @Test
    fun `routes simple commands to Local Engine and complex commands to Local Fallback when offline`() = runTest {
        val simpleOutcome = router.routeCommand(
            command = "Turn on my flashlight",
            apiKey = null,
            modelId = "gemini-2.5-flash",
            isOnline = false,
            localOnlyMode = false,
            skillCatalog = "",
            memorySummary = "",
            screenContext = null,
            screenshotBase64 = null
        )
        assertEquals(RouteMode.LOCAL_ENGINE, simpleOutcome.routeMode)
        assertEquals(CommandComplexity.SIMPLE_LOCAL, localEngine.classifyComplexity("Turn on my flashlight"))

        val complexOutcome = router.routeCommand(
            command = "Explain quantum computing and summarize this topic",
            apiKey = null,
            modelId = "gemini-2.5-flash",
            isOnline = false,
            localOnlyMode = false,
            skillCatalog = "",
            memorySummary = "",
            screenContext = null,
            screenshotBase64 = null
        )
        assertEquals(RouteMode.LOCAL_FALLBACK, complexOutcome.routeMode)
        assertTrue(complexOutcome.plan.reply.contains("Fallback", ignoreCase = true))
    }

    @Test
    fun `parses structured Gemini JSON response cleanly`() {
        val json = """
            ```json
            {
              "reply": "Opening YouTube and searching for Kotlin.",
              "language": "en",
              "steps": [
                {"title": "Open YouTube", "skillId": "open_app", "args": {"app_name": "YouTube"}},
                {"title": "Search Kotlin", "skillId": "web_search", "args": {"query": "Kotlin tutorials"}}
              ]
            }
            ```
        """.trimIndent()
        val parsed = cloudClient.parseCloudPlanJson(json)
        assertEquals(2, parsed.steps.size)
        assertEquals("open_app", parsed.steps[0].skillId)
        assertEquals("YouTube", parsed.steps[0].args["app_name"])
    }

    @Test
    fun `parses everyday phone commands`() {
        assertEquals("make_call", localEngine.parseLocalPlan("call abbu").steps[0].skillId)
        assertEquals("make_call", localEngine.parseLocalPlan("আব্বুকে কল করো").steps[0].skillId)

        val alarm = localEngine.parseLocalPlan("set alarm for 7:30 pm").steps[0]
        assertEquals("set_alarm", alarm.skillId)
        assertEquals(19, alarm.args["hour"])
        assertEquals(30, alarm.args["minute"])

        val sms = localEngine.parseLocalPlan("send message to abbu saying I will be late").steps[0]
        assertEquals("send_sms", sms.skillId)
        assertEquals("I will be late", sms.args["message"])
    }

    @Test
    fun `chained commands use the cloud agent loop`() {
        assertEquals(
            CommandComplexity.COMPLEX_CLOUD,
            localEngine.classifyComplexity("Open YouTube and search lofi music")
        )
    }

    @Test
    fun `parses routine commands`() {
        val once = localEngine.parseLocalPlan("Run my routine \"Daily check\"").steps[0]
        assertEquals("run_macro", once.skillId)
        assertEquals("Daily check", once.args["name"])
        assertEquals(1, once.args["times"])

        val ten = localEngine.parseLocalPlan("Run my routine \"Daily check\" 10 times").steps[0]
        assertEquals(10, ten.args["times"])

        val loop = localEngine.parseLocalPlan("Run my routine \"Daily check\" in a loop until I stop you").steps[0]
        assertEquals(0, loop.args["times"])
    }
}
