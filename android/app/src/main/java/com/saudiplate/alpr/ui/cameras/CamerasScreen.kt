package com.saudiplate.alpr.ui.cameras

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saudiplate.alpr.data.local.CameraSourceEntity
import com.saudiplate.alpr.data.local.SourceKind
import com.saudiplate.alpr.domain.PlateNormalizer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CamerasScreen(
    onOpenLive: () -> Unit,
    onOpenCamera: (Long) -> Unit,
    viewModel: CamerasViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }

    // Start looking for cameras as soon as the screen opens. The ViewModel
    // no-ops if a scan is already running.
    LaunchedEffect(Unit) { viewModel.autoDiscover() }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("الكاميرات")
                        Text(
                            "كاميرا الهاتف أو كاميرا داش كام / IP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, contentDescription = "إضافة كاميرا")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("كاميرا الهاتف", fontWeight = FontWeight.Bold)
                            Text(
                                "الكاميرا الخلفية أو الأمامية · تحليل مباشر",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = onOpenLive) { Text("فتح") }
                    }
                }
            }

            item {
                Card {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("بحث تلقائي عن الكاميرات", fontWeight = FontWeight.Bold)
                                Text(
                                    "يفحص الشبكة المحلية ومسارات اللقطات و MJPEG الشائعة، " +
                                        "ويضيف الكاميرات التي تستجيب فعليًا.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = viewModel::discover,
                                enabled = !state.discovering,
                            ) {
                                if (state.discovering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (state.discovering) "جارٍ البحث…" else "ابدأ البحث")
                            }
                            state.discoveryMessage?.let {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "كاميرات خارجية",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (state.sources.isEmpty()) {
                item {
                    Text(
                        "أضف رابط RTSP أو MJPEG أو لقطة HTTP. " +
                            "لبث RTSP تتوفر المعاينة، وللتحليل استخدم MJPEG أو Snapshot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.sources, key = { it.id }) { source ->
                    CameraRow(
                        source = source,
                        onOpen = { onOpenCamera(source.id) },
                        onDelete = { viewModel.delete(source) },
                    )
                }
            }

            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showAdd) {
        AddCameraDialog(
            testing = state.testing,
            testMessage = state.testMessage,
            testSuccess = state.testSuccess,
            onTest = viewModel::test,
            onDismiss = {
                viewModel.clearTest()
                showAdd = false
            },
            onAdd = { name, kind, url, user, pass ->
                viewModel.add(name, kind, url, user, pass) {
                    viewModel.clearTest()
                    showAdd = false
                }
            },
        )
    }

    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearMessage,
            title = { Text("الكاميرات") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::clearMessage) { Text("حسنًا") }
            },
        )
    }
}

@Composable
private fun CameraRow(
    source: CameraSourceEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val kind = runCatching { SourceKind.valueOf(source.kind) }.getOrDefault(SourceKind.AUTO)
    val kindName = when (kind) {
        SourceKind.RTSP -> "RTSP"
        SourceKind.MJPEG -> "MJPEG"
        SourceKind.SNAPSHOT -> "لقطة HTTP"
        SourceKind.AUTO -> "تلقائي"
        SourceKind.PHONE -> "الهاتف"
    }
    Card {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Videocam,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = if (source.lastError == null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(source.name, fontWeight = FontWeight.Bold)
                Text(
                    source.url ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(onClick = { }, label = { Text(kindName) })
                    if (source.lastConnectedAt != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            PlateNormalizer.timeAgo(source.lastConnectedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                source.lastError?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Button(onClick = onOpen) { Text("فتح") }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCameraDialog(
    testing: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    onTest: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
    onAdd: (String, SourceKind, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(SourceKind.AUTO) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة كاميرا خارجية") },
        text = {
            LazyColumn(
                // Enough room for the URL, credentials, and the test button
                // without making the user discover that the dialog scrolls.
                modifier = Modifier.height(480.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("الاسم") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Text("النوع", style = MaterialTheme.typography.labelLarge)
                    // Two rows of two equal chips so the Arabic "لقطة" label
                    // never wraps vertically on narrow dialogs.
                    val options = listOf(
                        SourceKind.AUTO,
                        SourceKind.RTSP,
                        SourceKind.MJPEG,
                        SourceKind.SNAPSHOT,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        options.chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { option ->
                                    FilterChip(
                                        selected = kind == option,
                                        onClick = { kind = option },
                                        label = {
                                            Text(
                                                when (option) {
                                                    SourceKind.AUTO -> "تلقائي"
                                                    SourceKind.RTSP -> "RTSP"
                                                    SourceKind.MJPEG -> "MJPEG"
                                                    SourceKind.SNAPSHOT -> "لقطة"
                                                    SourceKind.PHONE -> "هاتف"
                                                },
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("الرابط") },
                        placeholder = { Text("rtsp://… أو http://…/video") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                testMessage?.let { message ->
                    item {
                        Text(
                            message,
                            style = MaterialTheme.typography.labelSmall,
                            color = when (testSuccess) {
                                true -> Color(0xFF22C55E)
                                false -> MaterialTheme.colorScheme.error
                                null -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("المستخدم") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("كلمة المرور") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { onTest(url, username, password) },
                            enabled = !testing && url.isNotBlank(),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("اختبار الاتصال")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(name, kind, url, username, password) },
                enabled = name.isNotBlank() && url.isNotBlank(),
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}
