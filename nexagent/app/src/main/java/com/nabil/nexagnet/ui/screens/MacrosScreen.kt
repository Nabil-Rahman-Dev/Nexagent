package com.nabil.nexagnet.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.CrimsonStop
import com.nabil.nexagnet.ui.theme.TextSecondary

private fun goHome(context: Context) {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(home) }
}

/** Teach the agent by showing it once, then repeat the routine any number of times or in a loop. */
@Composable
fun MacrosScreen(viewModel: NexAgentViewModel) {
    val macros by viewModel.macros.collectAsStateWithLifecycle()
    val recording by viewModel.macroRecording.collectAsStateWithLifecycle()
    val stepCount by viewModel.macroStepCount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NexCard(accentBorder = recording) {
                Text(
                    if (recording) "Recording... $stepCount steps" else "Teach me a routine",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (recording) {
                        "Do the task in your apps now. When finished, tap the floating orb and choose Stop recording, or press the button here."
                    } else {
                        "Press record, do the task once in your apps, then I can repeat it for you as many times as you like, or in a loop. Use the on-screen buttons rather than the keyboard's enter key."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    if (recording) {
                        val saved = viewModel.stopMacroRecording()
                        notice = if (saved != null) "Saved \"${saved.name}\" with ${saved.steps.size} steps." else "Nothing was recorded."
                    } else if (viewModel.startMacroRecording()) {
                        notice = null
                        goHome(context)
                    } else {
                        notice = "Turn on Accessibility first (Settings > Permissions)."
                    }
                }) { Text(if (recording) "Stop and save" else "Record a routine") }
                notice?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = AmberWarn)
                }
            }
        }

        if (macros.isEmpty()) {
            item {
                Text(
                    "No routines yet. You can also just tell me: \"learn how to do this\" and I will build and save one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        items(macros, key = { it.name }) { macro ->
            NexCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        macro.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        renameTarget = macro.name
                        renameText = macro.name
                    }) { Icon(Icons.Filled.Edit, contentDescription = "Rename", tint = TextSecondary) }
                    IconButton(onClick = { viewModel.deleteMacro(macro.name) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CrimsonStop)
                    }
                }
                Text(
                    "${macro.steps.size} steps  -  ${macro.description}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        viewModel.runMacro(macro.name, 1)
                        notice = "Running \"${macro.name}\"..."
                    }) { Text("Run") }
                    TextButton(onClick = {
                        viewModel.runMacro(macro.name, 10)
                        notice = "Running \"${macro.name}\" 10 times..."
                    }) { Text("x10") }
                    TextButton(onClick = {
                        viewModel.runMacro(macro.name, 0)
                        notice = "Looping \"${macro.name}\". Use the stop button to end it."
                    }) { Text("Loop") }
                }
            }
        }
    }

    renameTarget?.let { old ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename routine") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameMacro(old, renameText)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
}
