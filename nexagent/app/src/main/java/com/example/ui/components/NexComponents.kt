package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.PendingConfirmation
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElevatedCardAlt
import com.example.ui.theme.ElevatedCardSurface
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class PillTone {
    SUCCESS,
    WARNING,
    ERROR,
    INFO,
    NEUTRAL
}

@Composable
fun NexCard(
    modifier: Modifier = Modifier,
    accentBorder: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = if (accentBorder) {
        Brush.linearGradient(listOf(ElectricBlue.copy(alpha = 0.7f), NeonViolet.copy(alpha = 0.7f)))
    } else {
        Brush.linearGradient(listOf(GlassBorder, GlassBorder.copy(alpha = 0.45f)))
    }
    val colors = CardDefaults.cardColors(
        containerColor = ElevatedCardSurface
    )
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = colors,
            border = BorderStroke(1.dp, borderBrush)
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = colors,
            border = BorderStroke(1.dp, borderBrush)
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    tone: PillTone,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (tone) {
        PillTone.SUCCESS -> EmeraldActive.copy(alpha = 0.16f) to EmeraldActive
        PillTone.WARNING -> AmberWarn.copy(alpha = 0.16f) to AmberWarn
        PillTone.ERROR -> CrimsonStop.copy(alpha = 0.18f) to CrimsonStop
        PillTone.INFO -> CyberCyan.copy(alpha = 0.16f) to CyberCyan
        PillTone.NEUTRAL -> ElevatedCardAlt to TextSecondary
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexTopBar(
    title: String,
    subtitle: String? = null,
    canNavigateBack: Boolean,
    onBack: () -> Unit,
    onEmergencyStop: () -> Unit,
    emergencyHalted: Boolean
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = ObsidianBlack.copy(alpha = 0.94f),
            titleContentColor = TextPrimary
        ),
        navigationIcon = {
            if (canNavigateBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("nav_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Navigate back",
                        tint = TextPrimary
                    )
                }
            }
        },
        title = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        actions = {
            Button(
                onClick = onEmergencyStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (emergencyHalted) AmberWarn else CrimsonStop,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier
                    .padding(end = 8.dp)
                    .testTag("emergency_stop_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.StopCircle,
                    contentDescription = "Emergency Stop",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (emergencyHalted) "HALTED" else "STOP",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

@Composable
fun PendingConfirmationDialog(
    confirmation: PendingConfirmation,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = DeepSpaceSurface,
        icon = {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = "Security Confirmation",
                tint = AmberWarn,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "Security Agent Approval",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = confirmation.actionTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = CyberCyan
                )
                Text(
                    text = confirmation.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
                if (confirmation.argsPreview.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElevatedCardSurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            confirmation.argsPreview.forEach { (k, v) ->
                                Text(
                                    text = "$k: $v",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
                Text(
                    text = confirmation.riskNotice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmberWarn
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onApprove,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive),
                modifier = Modifier.testTag("confirm_sensitive_action_button")
            ) {
                Text("Confirm & Execute")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier.testTag("deny_sensitive_action_button")
            ) {
                Text("Deny", color = CrimsonStop)
            }
        }
    )
}

@Composable
fun SectionHeader(title: String, caption: String? = null) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        if (!caption.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
