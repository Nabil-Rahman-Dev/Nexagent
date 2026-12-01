package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AgentRole
import com.example.domain.AgentRuntimeState
import com.example.domain.SafetyLevel
import com.example.domain.TaskExecutionState
import com.example.ui.NexAgentViewModel
import com.example.ui.components.NexCard
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextSecondary

@Composable
fun AgentDashboardScreen(viewModel: NexAgentViewModel) {
    val agents by viewModel.agentStatuses.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                "Nine-Agent Multi-Agent Architecture",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Logical agents activated on demand via shared hybrid orchestration.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
        items(agents, key = { it.role.name }) { agent ->
            NexCard(accentBorder = agent.state == AgentRuntimeState.ACTIVE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(agent.role.codename, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                        Text(agent.role.displayName, style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        label = agent.state.name,
                        tone = when (agent.state) {
                            AgentRuntimeState.ACTIVE -> PillTone.SUCCESS
                            AgentRuntimeState.WAITING -> PillTone.WARNING
                            AgentRuntimeState.ERROR -> PillTone.ERROR
                            AgentRuntimeState.IDLE -> PillTone.INFO
                            AgentRuntimeState.DISABLED -> PillTone.NEUTRAL
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(agent.role.summary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Status: ${agent.currentAction} • ${agent.skillCount} skill(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberCyan
                )
            }
        }
    }
}

@Composable
fun SkillsManagerScreen(viewModel: NexAgentViewModel) {
    var selectedFilter by remember { mutableStateOf<AgentRole?>(null) }
    val testBanner by viewModel.skillTestBanner.collectAsStateWithLifecycle()
    val filtered = remember(selectedFilter) {
        if (selectedFilter == null) viewModel.allSkills
        else viewModel.allSkills.filter { it.agentOwner == selectedFilter }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("All (${viewModel.allSkills.size})") }
            )
            listOf(
                AgentRole.PHONE_AGENT,
                AgentRole.VISION_AGENT,
                AgentRole.APP_AGENT,
                AgentRole.WEB_AGENT,
                AgentRole.MEMORY_AGENT
            ).forEach { role ->
                FilterChip(
                    selected = selectedFilter == role,
                    onClick = { selectedFilter = role },
                    label = { Text(role.displayName) }
                )
            }
        }

        testBanner?.let { banner ->
            NexCard(
                accentBorder = true,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                onClick = { viewModel.clearSkillTestBanner() }
            ) {
                Text(banner, style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.id }) { skill ->
                NexCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(skill.id, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                            Text(skill.name, style = MaterialTheme.typography.titleMedium)
                        }
                        StatusPill(
                            label = skill.safetyLevel.label,
                            tone = when (skill.safetyLevel) {
                                SafetyLevel.SAFE -> PillTone.SUCCESS
                                SafetyLevel.SENSITIVE -> PillTone.WARNING
                                SafetyLevel.RESTRICTED -> PillTone.ERROR
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(skill.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Owner: ${skill.agentOwner.displayName} • Timeout: ${skill.timeoutMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    if (skill.requiredPermissions.isNotEmpty()) {
                        Text(
                            "Permissions: ${skill.requiredPermissions.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyberCyan
                        )
                    }
                    if (skill.inputSchema.isEmpty() && skill.safetyLevel == SafetyLevel.SAFE) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.testSafeSkill(skill.id) },
                            modifier = Modifier.testTag("test_skill_${skill.id}")
                        ) {
                            Text("Execute Safe Skill")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AutomationHistoryScreen(viewModel: NexAgentViewModel) {
    val history by viewModel.taskHistory.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Task Execution Timeline", style = MaterialTheme.typography.titleMedium)
                if (history.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.clearCompletedTasks() }) {
                        Text("Clear Done")
                    }
                }
            }
        }
        if (history.isEmpty()) {
            item {
                NexCard {
                    Text("No automation history yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Issue commands from AI Chat or Voice Assistant to inspect verified execution traces here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(history, key = { it.id }) { task ->
                val stateEnum = runCatching { TaskExecutionState.valueOf(task.state) }
                    .getOrDefault(TaskExecutionState.FAILED)
                NexCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(task.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(
                            label = stateEnum.label,
                            tone = when (stateEnum) {
                                TaskExecutionState.COMPLETED -> PillTone.SUCCESS
                                TaskExecutionState.FAILED, TaskExecutionState.CANCELLED -> PillTone.ERROR
                                TaskExecutionState.WAITING_FOR_CONFIRMATION,
                                TaskExecutionState.WAITING_FOR_PERMISSION -> PillTone.WARNING
                                else -> PillTone.INFO
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Route: ${task.routeMode}", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                    if (task.stepsSummary.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(task.stepsSummary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    if (task.resultSummary.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(task.resultSummary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun RunningTasksScreen(viewModel: NexAgentViewModel) {
    val activeTasks by viewModel.activeTasks.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeTasks.isEmpty()) {
            item {
                NexCard {
                    Text("No Running Tasks", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Active multi-step plans appear here with live Pause, Resume, and Cancel controls.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(activeTasks, key = { it.taskId }) { task ->
                NexCard(accentBorder = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(task.command, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(label = if (task.isPaused) "PAUSED" else task.state.label, tone = PillTone.INFO)
                    }
                    Spacer(Modifier.height(8.dp))
                    task.steps.forEach { step ->
                        Text(
                            text = "${step.index + 1}. ${step.title} [${step.state.label}]",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.togglePauseTask(task.taskId) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (task.isPaused) "Resume" else "Pause")
                        }
                        Button(
                            onClick = { viewModel.cancelTask(task.taskId) },
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonStop),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }
    }
}
