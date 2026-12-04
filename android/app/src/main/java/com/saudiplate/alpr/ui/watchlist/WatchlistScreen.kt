package com.saudiplate.alpr.ui.watchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saudiplate.alpr.data.local.WatchEntity
import com.saudiplate.alpr.domain.PlateNormalizer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    viewModel: WatchlistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("قائمة المراقبة")
                        Text(
                            "${state.items.size} لوحة · ${state.unreadAlerts} تنبيه جديد",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (state.unreadAlerts > 0) {
                        TextButton(onClick = viewModel::markAlertsRead) {
                            Icon(Icons.Default.Notifications, contentDescription = null)
                            Text("تعليم كمقروء")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, contentDescription = "إضافة لوحة")
            }
        },
    ) { padding ->
        if (state.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Star,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("قائمة المراقبة فارغة", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "أضف لوحة ليتم تنبيهك فور رؤيتها.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { showAdd = true }) { Text("إضافة لوحة") }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    WatchRow(
                        item = item,
                        onNotify = { enabled -> viewModel.setNotify(item.id, enabled) },
                        onDelete = { viewModel.remove(item.id) },
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddWatchDialog(
            onDismiss = { showAdd = false },
            onAdd = { raw, label, notes ->
                viewModel.add(raw, label, notes) { showAdd = false }
            },
        )
    }

    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearMessage,
            title = { Text("قائمة المراقبة") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::clearMessage) { Text("حسنًا") }
            },
        )
    }
}

@Composable
private fun WatchRow(
    item: WatchEntity,
    onNotify: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.arabic.ifBlank { item.latin },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    item.latin,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                item.label?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = { },
                        label = { Text("مطابقات: ${item.matchCount}") },
                    )
                    if (item.lastMatchedAt != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            PlateNormalizer.timeAgo(item.lastMatchedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(checked = item.notifyEnabled, onCheckedChange = onNotify)
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "حذف",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddWatchDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String, String) -> Unit,
) {
    var digits by remember { mutableStateOf("") }
    var letters by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val combined = digits + letters
    val normalized = remember(combined) { PlateNormalizer.normalize(combined) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة لوحة للمراقبة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = digits,
                        onValueChange = {
                            digits = it.filter { ch ->
                                ch.isDigit() || ch in '٠'..'٩' || ch in '۰'..'۹'
                            }.take(4)
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("الأرقام") },
                        placeholder = { Text("7685") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = letters,
                        onValueChange = { letters = it.take(12) },
                        modifier = Modifier.weight(1f),
                        label = { Text("الحروف") },
                        placeholder = { Text("د ل ح") },
                        singleLine = true,
                    )
                }
                Text(
                    "أدخل الحروف العربية كما تقرأها من اليمين إلى اليسار. " +
                        "يمكنك أيضًا كتابة الحروف الإنجليزية مثل JLD.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (combined.isNotBlank()) {
                    Text(
                        if (normalized.valid) {
                            "${normalized.arabic} · ${normalized.latin}"
                        } else {
                            normalized.error ?: "صيغة غير صحيحة"
                        },
                        color = if (normalized.valid) {
                            Color(0xFF22C55E)
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("اسم أو وصف (اختياري)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("ملاحظات (اختياري)") },
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(combined, label, notes) },
                enabled = normalized.valid,
            ) { Text("إضافة") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}
