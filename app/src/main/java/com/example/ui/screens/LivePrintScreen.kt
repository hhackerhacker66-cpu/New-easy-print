package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Outbox
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.ui.components.EasyPrintBrandLogo
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LivePrintScreen(
    state: LivePrintState,
    formatBytes: (Long) -> String,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit
) {
    val isActive = state.phase in listOf(
        PrintPhase.PREPARING,
        PrintPhase.CONNECTING,
        PrintPhase.TRANSMITTING,
        PrintPhase.PRINTING_ON_DEVICE
    )
    val isSentToPrinter = state.phase == PrintPhase.SENT_TO_PRINTER
    val isCompleted = state.phase == PrintPhase.COMPLETED
    val isFailed = state.phase == PrintPhase.FAILED
    val isCancelled = state.phase == PrintPhase.CANCELLED
    val isIdle = state.phase == PrintPhase.IDLE

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss • dd MMM yyyy", Locale.getDefault()) }

    val infinite = rememberInfiniteTransition(label = "live_print_anim")
    val sheetMotion by infinite.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sheet_motion"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .testTag("live_print_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        // Immediate Printer Symbol Header (always visible when monitoring print jobs)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Print,
                contentDescription = "Real-time print job monitor",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = "REAL-TIME PRINT MONITOR",
                style = MaterialTheme.typography.titleSmall.copy(
                    letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }

        when {
            isCompleted -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Physical printing completed",
                    tint = StatusGreen,
                    modifier = Modifier.size(84.dp)
                )
                Text(
                    text = "PRINTING COMPLETED",
                    style = MaterialTheme.typography.headlineMedium,
                    color = StatusGreen,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Confirmed completed by physical printer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            isSentToPrinter -> {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Outbox,
                        contentDescription = "Sent to printer",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                }
                Text(
                    text = "SENT TO PRINTER",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "100% transmitted — awaiting physical paper output",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            isFailed -> {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Printing failed",
                    tint = StatusRed,
                    modifier = Modifier.size(84.dp)
                )
                Text(
                    text = when {
                        state.isPaperUnavailable -> "PAPER UNAVAILABLE"
                        state.isPrinterOffline -> "PRINTER OFFLINE"
                        else -> "PRINTING FAILED"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = StatusRed,
                    textAlign = TextAlign.Center
                )
            }
            isCancelled -> {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = "Printing cancelled",
                    tint = StatusAmber,
                    modifier = Modifier.size(84.dp)
                )
                Text(
                    text = "PRINTING CANCELLED",
                    style = MaterialTheme.typography.headlineMedium,
                    color = StatusAmber,
                    textAlign = TextAlign.Center
                )
            }
            isIdle -> {
                EasyPrintBrandLogo(size = 84.dp, paperProgress = 0.5f)
                Text(
                    text = "NO ACTIVE PRINT JOB",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Submit any PDF or photo to monitor live transfer & printer progress here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            else -> {
                EasyPrintBrandLogo(
                    size = 90.dp,
                    paperProgress = if (isActive) sheetMotion else 0.5f
                )
                Text(
                    text = when (state.phase) {
                        PrintPhase.PRINTING_ON_DEVICE -> "PRINTING ON PRINTER..."
                        PrintPhase.TRANSMITTING -> "SENDING TO PRINTER..."
                        PrintPhase.CONNECTING -> "CONNECTING TO PRINTER..."
                        else -> "PREPARING DOCUMENT..."
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Truthful Status Badge: Sending | Sent | Printing | Completed | Failed | Cancelled
        val phaseBadgeText = when (state.phase) {
            PrintPhase.PREPARING -> "PREPARING"
            PrintPhase.CONNECTING -> "CONNECTING"
            PrintPhase.TRANSMITTING -> "SENDING DATA"
            PrintPhase.SENT_TO_PRINTER -> "SENT • NOT PHYSICALLY CONFIRMED"
            PrintPhase.PRINTING_ON_DEVICE -> if (state.isTelemetryPhysical) "PRINTING • LIVE IPP TELEMETRY" else "PRINTING"
            PrintPhase.COMPLETED -> "COMPLETED • CONFIRMED BY PRINTER"
            PrintPhase.FAILED -> "FAILED"
            PrintPhase.CANCELLED -> "CANCELLED"
            PrintPhase.IDLE -> "IDLE"
        }
        StatusPillBadge(
            text = phaseBadgeText,
            dotColor = when {
                isCompleted -> StatusGreen
                isSentToPrinter -> MaterialTheme.colorScheme.primary
                isFailed -> StatusRed
                isCancelled -> StatusAmber
                else -> MaterialTheme.colorScheme.primary
            }
        )

        if (!isIdle) {
            val totalImpressions = (state.totalPages * state.copies).coerceAtLeast(state.totalImpressions.coerceAtLeast(1))
            val pageProgressLabel = when {
                isCompleted -> "$totalImpressions/$totalImpressions pages (Confirmed)"
                state.isTelemetryPhysical && state.completedPages > 0 -> "${state.completedPages}/$totalImpressions pages"
                state.isTelemetryPhysical -> "0/$totalImpressions pages (Queued on printer)"
                else -> "${state.totalPages} page(s) × ${state.copies} copy(ies)"
            }

            // Job Details & Real Progress Card
            EasyPrintCard(contentPadding = PaddingValues(18.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    JobDetailRow("Document", state.documentName.ifBlank { "—" })
                    JobDetailRow("Printer", state.printer?.name ?: "—")
                    JobDetailRow(
                        "Connection",
                        state.printer?.let {
                            "${it.connectionType.label} • ${state.activeProtocolLabel.ifBlank { it.protocol.label }}"
                        } ?: "—"
                    )
                    if (state.connectionStatusLabel.isNotBlank()) {
                        JobDetailRow("Link Status", state.connectionStatusLabel)
                    }
                    if (state.activeDriverName.isNotBlank()) {
                        JobDetailRow("Driver", state.activeDriverName)
                    }
                    if (state.activeLanguageLabel.isNotBlank()) {
                        JobDetailRow("Print Language", state.activeLanguageLabel)
                    }
                    if (state.startedAtMs > 0L) {
                        JobDetailRow("Submitted At", timeFmt.format(Date(state.startedAtMs)))
                    }
                    JobDetailRow("Total Pages", "${state.totalPages} page(s)")
                    JobDetailRow("Copies", "${state.copies} copy(ies)")
                    JobDetailRow("Page Progress", pageProgressLabel)

                    if (state.totalBytes > 0) {
                        JobDetailRow(
                            "Transferred",
                            "${formatBytes(state.bytesSent)} / ${formatBytes(state.totalBytes)}"
                        )
                    }

                    state.estimatedSecondsRemaining?.takeIf { it > 0 && isActive }?.let { eta ->
                        JobDetailRow("Est. Remaining", "${eta}s")
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.isTelemetryPhysical) "Physical Print Progress" else "Transfer Progress",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = when {
                                isCompleted -> "100% Confirmed"
                                isSentToPrinter -> "100% Sent"
                                state.progressPercent != null -> "${state.progressPercent}%"
                                isActive -> "Polling printer..."
                                else -> "—"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isCompleted) StatusGreen else MaterialTheme.colorScheme.primary
                        )
                    }

                    if (state.progressPercent != null || isCompleted || isSentToPrinter) {
                        val pct = if (isCompleted || isSentToPrinter) 1f else (state.progressPercent ?: 0) / 100f
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = if (isCompleted) StatusGreen else MaterialTheme.colorScheme.primary
                        )
                    } else if (isActive) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(99.dp))
                        )
                    }

                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    state.errorReason?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusRed.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.diagnosticSummary?.takeIf { it.isNotBlank() }?.let { diag ->
                                    Text(
                                        text = diag,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StatusRed,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusRed
                                )
                                if (state.diagnosticFixes.isNotEmpty()) {
                                    HorizontalDivider(color = StatusRed.copy(alpha = 0.25f))
                                    Text(
                                        text = "Recommended Fixes:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    state.diagnosticFixes.forEach { fix ->
                                        Text(
                                            text = "• $fix",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Action Buttons: Cancel & Retry where supported
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isActive) {
                OutlinedButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRed),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cancel_print_button")
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cancel Print Job")
                }
            } else {
                if ((isFailed || isCancelled || isSentToPrinter) && state.printer != null) {
                    EasyPrintPrimaryButton(
                        text = if (isSentToPrinter) "Print Again" else "Retry Printing",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRetry,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("retry_print_button")
                    )
                }
                OutlinedButton(
                    onClick = onDone,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isCompleted || isSentToPrinter) "Done" else "Close")
                }
            }
        }
    }
}

@Composable
private fun JobDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.End
        )
    }
}
