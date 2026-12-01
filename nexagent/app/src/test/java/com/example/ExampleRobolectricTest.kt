package com.example

import com.example.domain.AgentRole
import com.example.domain.GeminiModelOption
import com.example.domain.TaskExecutionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExampleRobolectricTest {

    @Test
    fun `verify NexAgent strings resource and 9-agent catalog`() {
        val stringsFile = File("src/main/res/values/strings.xml")
        if (stringsFile.exists()) {
            assertTrue(stringsFile.readText().contains(">NexAgent<"))
        }
        assertEquals(9, AgentRole.entries.size)
        assertEquals("gemini-3.6-flash", GeminiModelOption.DEFAULT.modelId)
        assertEquals(8, TaskExecutionState.entries.size)
    }
}
