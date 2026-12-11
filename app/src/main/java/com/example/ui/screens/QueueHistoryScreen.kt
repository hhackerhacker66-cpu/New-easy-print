package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PrintJobEntity
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun QueueHistoryScreen(
    jobs: List<PrintJobEntity>,
    onCancelActive: () -> Unit,
    onReprint: (PrintJobEntity) -> Unit,
    onDeleteJob: (Long) -> Unit,
    onClearHistory: () -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy • HH:mm:ss", Locale.getDefault()) }

    val filtered = remember(jobs, filter) {
        when (filter) {
            "ACTIVE" -> jobs.filter { it.status == "PENDING" || it.status == "PRINTING" }
            "COMPLETED" -> jobs.filter { it.status == "COMPLETED" || it.status == "SENT" }
            "FAILED" -> jobs.filter { it.status == "FAILED" || it.status == "CANCELLED" }
            else -> jobs
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("queue_history_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All (${jobs.size})",
                        "ACTIVE" to "Queue",
                        "COMPLETED" to "Completed",
                        "FAILED" to "Failed"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label) }
                        )
                    }
                }
                if (jobs.any { it.status !in listOf("PENDING", "PRINTING") }) {
                    TextButton(onClick = onClearHistory) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(28.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = "No print jobs",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text("No Print Jobs Here", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Every local Wi-Fi IPP, Raw 9100, and USB OTG print job is tracked here with reprint & retry support.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { job ->
                val isActive = job.status == "PENDING" || job.status == "PRINTING"
                val dotColor = when (job.status) {
                    "COMPLETED" -> StatusGreen
                    "SENT" -> MaterialTheme.colorScheme.primary
                    "FAILED" -> StatusRed
                    "CANCELLED" -> StatusAmber
                    else -> MaterialTheme.colorScheme.primary
                }
                val displayStatus = when (job.status) {
                    "SENT" -> "SENT TO PRINTER"
                    else -> job.status
                }

                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = job.documentName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPillBadge(text = displayStatus, dotColor = dotColor)
                        }
                        Text(
                            text = "${job.printerName} • ${job.connectionType}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val progressPart = if (job.completedPages > 0) "${job.completedPages}/${job.pages * job.copies} pages" else "${job.pages} page(s)"
                        Text(
                            text = "$progressPart • ${job.copies} copy(ies) • ${dateFmt.format(Date(job.createdAtMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (job.statusDetail.isNotBlank()) {
                            Text(
                                text = job.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isActive) {
                                OutlinedButton(
                                    onClick = onCancelActive,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cancel")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onReprint(job) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = if (job.status == "FAILED") Icons.Rounded.Refresh else Icons.Rounded.Print,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (job.status == "FAILED") "Retry" else "Reprint")
                                }
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeleteJob(job.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete job",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
