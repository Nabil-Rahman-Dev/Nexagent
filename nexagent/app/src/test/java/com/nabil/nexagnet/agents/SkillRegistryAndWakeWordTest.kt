package com.nabil.nexagnet.agents

import com.nabil.nexagnet.automation.WakeWordMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillRegistryAndWakeWordTest {

    private val registry = SkillRegistry()

    @Test
    fun `skill registry validates required and unknown parameters strictly`() {
        val openApp = registry.getSkill("open_app")!!
        assertTrue(registry.validateArguments(openApp, mapOf("app_name" to "YouTube")).first)
        assertFalse(registry.validateArguments(openApp, emptyMap()).first)
        assertFalse(registry.validateArguments(openApp, mapOf("app_name" to "YouTube", "shell" to "rm -rf")).first)

        val setBrightness = registry.getSkill("set_brightness")!!
        assertTrue(registry.validateArguments(setBrightness, mapOf("percent" to 80)).first)
        assertFalse(registry.validateArguments(setBrightness, mapOf("percent" to "not_a_number")).first)
    }

    @Test
    fun `custom wake word matcher validates and matches English and Bengali phrases`() {
        assertFalse(WakeWordMatcher.validatePhrase("hi").first)
        assertTrue(WakeWordMatcher.validatePhrase("Hey Jarvis").first)
        assertTrue(WakeWordMatcher.validatePhrase("হ্যালো নেক্স").first)

        assertTrue(WakeWordMatcher.matchesWakePhrase("Hey Jarvis open YouTube", "Hey Jarvis", 0.65f))
        assertTrue(WakeWordMatcher.matchesWakePhrase("হ্যালো নেক্স টর্চ অন করো", "হ্যালো নেক্স", 0.65f))
        assertFalse(WakeWordMatcher.matchesWakePhrase("completely unrelated sentence", "Hey Jarvis", 0.5f))
    }
}
