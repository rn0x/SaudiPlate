package com.saudiplate.alpr.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saudiplate.alpr.BuildConfig
import com.saudiplate.alpr.data.settings.AppSettings
import com.saudiplate.alpr.data.settings.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onOpenAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(viewModel::exportBackup) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingImport = uri }
    val settings = state.settings

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text(
                    "الإعدادات",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "التحكم في المحرك والصور والتنبيهات",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsCard(title = "المظهر") {
                Text("وضع الألوان", style = MaterialTheme.typography.labelLarge)
                Text(
                    "نهاري أو ليلي أو حسب إعداد النظام. يُطبّق على كل الشاشات " +
                        "وبطاقات تفاصيل اللوحة.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        ThemeMode.SYSTEM to "النظام",
                        ThemeMode.LIGHT to "نهاري",
                        ThemeMode.DARK to "ليلي",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setTheme(mode) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(title = "المحرك والسرعة") {
                SwitchRow(
                    title = "نموذج الدقة العالية",
                    subtitle = "أبطأ قليلًا وأكثر دقة. يتطلب إعادة تشغيل التحليل.",
                    checked = settings.useAccuracyModel,
                    onCheckedChange = viewModel::setAccuracy,
                )
                SwitchRow(
                    title = "تسريع NNAPI (نموذج الدقة فقط)",
                    subtitle = "يُستخدم مع نموذج الدقة العالية فقط. بعض الأجهزة لا تدعم NNAPI " +
                        "بكفاءة، لذلك يعود التطبيق تلقائيًا إلى CPU عند الحاجة.",
                    checked = settings.useNnapi,
                    onCheckedChange = viewModel::setNnapi,
                )
                Text("دقة التحليل", style = MaterialTheme.typography.labelLarge)
                Text(
                    "المحرك يعمل دائمًا على 640×640. عرض التحليل يحدد حجم الصورة قبل " +
                        "التصغير؛ 640 أسرع، و960 هو الافتراضي المتوازن.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(640 to "640 أسرع", 960 to "960 افتراضي", 1280 to "1280", 1920 to "1920 دقة").forEach { (width, label) ->
                        FilterChip(
                            selected = settings.analysisWidth == width,
                            onClick = { viewModel.setAnalysisWidth(width) },
                            label = { Text(label) },
                        )
                    }
                }
                Text("تخطي الإطارات", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(1, 2, 3, 4).forEach { skip ->
                        FilterChip(
                            selected = settings.frameSkip == skip,
                            onClick = { viewModel.setFrameSkip(skip) },
                            label = { Text(if (skip == 1) "بدون" else "كل $skip") },
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(title = "الاكتشاف والحفظ") {
                SliderRow(
                    title = "حد ثقة اللوحة",
                    value = settings.plateConfidence,
                    valueText = "${(settings.plateConfidence * 100).roundToInt()}%",
                    range = 0.10f..0.90f,
                    steps = 15,
                    onValueChange = viewModel::setPlateConfidence,
                )
                SliderRow(
                    title = "حد ثقة الحروف",
                    value = settings.charConfidence,
                    valueText = "${(settings.charConfidence * 100).roundToInt()}%",
                    range = 0.10f..0.90f,
                    steps = 15,
                    onValueChange = viewModel::setCharConfidence,
                )
                SliderRow(
                    title = "أقل ثقة للحفظ التلقائي",
                    value = settings.saveMinConfidence,
                    valueText = "${(settings.saveMinConfidence * 100).roundToInt()}%",
                    range = 0.20f..0.95f,
                    steps = 14,
                    onValueChange = viewModel::setSaveMinConfidence,
                )
                SliderRow(
                    title = "فترة منع التكرار",
                    value = settings.cooldownSeconds.toFloat(),
                    valueText = if (settings.cooldownSeconds >= 60) {
                        "${settings.cooldownSeconds / 60} دقيقة"
                    } else {
                        "${settings.cooldownSeconds} ثانية"
                    },
                    range = 10f..600f,
                    steps = 58,
                    onValueChange = { viewModel.setCooldown(it.roundToInt()) },
                )
                SwitchRow(
                    title = "حفظ صورة المركبة كاملة",
                    subtitle = "صورة JPEG مصغرة إلى 1920 بكسل",
                    checked = settings.saveFullImage,
                    onCheckedChange = viewModel::setSaveFull,
                )
                SwitchRow(
                    title = "حفظ قصاصة اللوحة",
                    subtitle = "مفيدة للتحقق البصري السريع",
                    checked = settings.savePlateImage,
                    onCheckedChange = viewModel::setSavePlate,
                )
                SwitchRow(
                    title = "إظهار مؤشرات الأداء",
                    subtitle = "FPS وزمن المعالجة على شاشة الكاميرا",
                    checked = settings.showPerformance,
                    onCheckedChange = viewModel::setShowPerformance,
                )
            }
        }

        item {
            SettingsCard(title = "النسخ الاحتياطي") {
                Text(
                    "صدّر جميع اللوحات والمشاهدات والصور وقائمة المراقبة والإعدادات " +
                        "في ملف ZIP واحد، أو استعدها من نسخة سابقة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val name = "SaudiPlate-backup-" +
                                SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
                                    .format(Date()) + ".zip"
                            exportLauncher.launch(name)
                        },
                        enabled = !state.backupBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تصدير")
                    }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream"),
                            )
                        },
                        enabled = !state.backupBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("استيراد")
                    }
                }
                if (state.backupBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("جارٍ معالجة النسخة الاحتياطية…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "الاستيراد سيستبدل البيانات الحالية بالكامل ثم يعيد تشغيل التطبيق.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsCard(title = "الصور والتخزين") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Column(Modifier.weight(1f)) {
                        Text("المساحة المستخدمة", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            formatBytes(state.storageBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AssistChip(
                        onClick = viewModel::refreshStorage,
                        label = { Text("تحديث") },
                    )
                }
                Text("الاحتفاظ بالمشاهدات", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(7, 30, 60, 90, 365).forEach { days ->
                        FilterChip(
                            selected = settings.retentionDays == days,
                            onClick = { viewModel.setRetention(days) },
                            label = { Text("$days يوم") },
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AssistChip(
                        onClick = { viewModel.applyRetentionNow(settings.retentionDays) },
                        label = { Text("تطبيق الاحتفاظ الآن") },
                    )
                    AssistChip(
                        onClick = { confirmClear = true },
                        label = { Text("حذف كل المشاهدات") },
                    )
                }
            }
        }

        item {
            SettingsCard(title = "الموقع والتنبيهات") {
                SwitchRow(
                    title = "إضافة الموقع للمشاهدات",
                    subtitle = "يتطلب إذن الموقع. يُحفظ محليًا فقط.",
                    checked = settings.gpsEnabled,
                    onCheckedChange = viewModel::setGps,
                )
                SwitchRow(
                    title = "إشعارات قائمة المراقبة",
                    checked = settings.watchlistNotifications,
                    onCheckedChange = viewModel::setWatchlistNotifications,
                )
                SwitchRow(
                    title = "صوت التنبيه",
                    checked = settings.notifySound,
                    onCheckedChange = viewModel::setSound,
                )
                SwitchRow(
                    title = "اهتزاز التنبيه",
                    checked = settings.notifyVibrate,
                    onCheckedChange = viewModel::setVibrate,
                )
                SliderRow(
                    title = "أقل مدة بين إشعارين",
                    value = settings.notificationCooldownSeconds.toFloat(),
                    valueText = if (settings.notificationCooldownSeconds >= 60) {
                        "${settings.notificationCooldownSeconds / 60} دقيقة"
                    } else {
                        "${settings.notificationCooldownSeconds} ثانية"
                    },
                    range = 30f..1800f,
                    steps = 58,
                    onValueChange = { viewModel.setNotifyCooldown(it.roundToInt()) },
                )
            }
        }

        item {
            SettingsCard(title = "عن التطبيق") {
                Text(
                    "SaudiPlate ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "قراءة لوحات سعودية على الجهاز دون إرسال الصور إلى أي خادم.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AssistChip(
                        onClick = onOpenAbout,
                        label = { Text("عن التطبيق والمطور") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                    )
                    AssistChip(
                        onClick = { showLicenses = true },
                        label = { Text("التراخيص") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                    )
                    AssistChip(
                        onClick = { confirmClear = true },
                        label = { Text("مسح البيانات") },
                        leadingIcon = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("حذف كل المشاهدات؟") },
            text = { Text("ستُحذف كل اللوحات والصور المحفوظة نهائيًا. قائمة المراقبة تبقى.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearRecords()
                    },
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("إلغاء") }
            },
        )
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("استيراد البيانات؟") },
            text = {
                Text(
                    "سيتم استبدال جميع اللوحات والمشاهدات والصور والإعدادات الحالية " +
                        "بالنسخة المختارة، ثم إعادة تشغيل التطبيق.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImport = null
                        viewModel.importBackup(uri)
                    },
                ) { Text("استيراد") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("إلغاء") }
            },
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text("التراخيص والاستخدام") },
            text = {
                Text(
                    "يعتمد المحرك على ONNX Runtime (MIT) ونماذج مشتقة من Ultralytics YOLOv8. " +
                        "الكود الأصلي للمحرك مرخص AGPL-3.0. توزيع التطبيق أو استخدامه تجاريًا " +
                        "يتطلب الالتزام بـ AGPL أو الحصول على ترخيص تجاري من مالك النماذج. " +
                        "راجع ملفي LICENSE وTHIRD_PARTY_NOTICES داخل المستودع.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text("حسنًا") }
            },
        )
    }

    state.message?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::clearMessage,
            title = { Text("الإعدادات") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = viewModel::clearMessage) { Text("حسنًا") }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 م.ب"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1024) {
        String.format(java.util.Locale.US, "%.1f م.ب", mb)
    } else {
        String.format(java.util.Locale.US, "%.2f ج.ب", mb / 1024.0)
    }
}
