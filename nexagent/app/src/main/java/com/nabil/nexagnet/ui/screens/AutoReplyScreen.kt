package com.nabil.nexagnet.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nabil.nexagnet.ui.NexAgentViewModel

/** Messages and missed calls answered on your behalf, plus the assistant's personality. */
@Composable
fun AutoReplyScreen(viewModel: NexAgentViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { BrainAndAutoReplyCard(viewModel) }
    }
}
