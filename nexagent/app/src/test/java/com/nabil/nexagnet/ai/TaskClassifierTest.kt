package com.nabil.nexagnet.ai

import com.nabil.nexagnet.ai.brain.TaskClassifier
import com.nabil.nexagnet.ai.brain.TaskKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskClassifierTest {
    @Test
    fun `classifies common requests`() {
        assertEquals(TaskKind.DEVELOPER, TaskClassifier.classify("fix this kotlin bug in my gradle build"))
        assertEquals(TaskKind.SECURITY, TaskClassifier.classify("check the TLS certificate of my server"))
        assertEquals(TaskKind.AUTOMATION, TaskClassifier.classify("run this every morning"))
        assertEquals(TaskKind.VISION, TaskClassifier.classify("read this screenshot for me"))
        assertEquals(TaskKind.DEVICE_ACTION, TaskClassifier.classify("open youtube"))
        assertEquals(TaskKind.RESEARCH, TaskClassifier.classify("compare these two phones"))
        assertEquals(TaskKind.CHAT, TaskClassifier.classify("hello how are you"))
    }

    @Test
    fun `strong model only for deep kinds`() {
        assertTrue(TaskClassifier.needsStrongModel(TaskKind.DEVELOPER))
        assertFalse(TaskClassifier.needsStrongModel(TaskKind.CHAT))
    }
}
