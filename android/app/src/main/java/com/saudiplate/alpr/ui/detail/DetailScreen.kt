package com.saudiplate.alpr.ui.detail

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.saudiplate.alpr.BuildConfig
import com.saudiplate.alpr.data.local.PlateEntity
import com.saudiplate.alpr.data.local.SightingEntity
import com.saudiplate.alpr.domain.PlateNormalizer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale



@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    onBack: () -> Unit,
    viewModel: DetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var shareCard by remember { mutableStateOf<File?>(null) }
    var cardLoading by remember { mutableStateOf(false) }

    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    fun shareFile(file: File, mime: String, title: String) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                file,
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, title))
        } catch (error: Throwable) {
            Toast.makeText(
                context,
                "تعذر فتح المشاركة: ${error.message ?: "خطأ غير معروف"}",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun shareImage(path: String?) {
        if (path.isNullOrBlank()) return
        shareFile(File(path), "image/jpeg", "مشاركة الصورة")
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(if (state.plate != null) "تفاصيل اللوحة" else "لوحة") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleWatch) {
                        Icon(
                            if (state.watch != null) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "مراقبة",
                            tint = if (state.watch != null) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "حذف")
                    }
                },
            )
        },
    ) { padding ->
        val plate = state.plate
        if (plate == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) { Text("اللوحة غير موجودة") }
            return@Scaffold
        }
        val latest = state.sightings.firstOrNull()
        val originalImage = latest?.fullImagePath?.takeIf { it.isNotBlank() }
            ?: latest?.plateImagePath?.takeIf { it.isNotBlank() }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                PlateSummaryCard(plate)
            }

            item {
                LatestSightingCard(plate = plate, sighting = latest)
            }

            item {
                Button(
                    onClick = {
                        if (!cardLoading) {
                            cardLoading = true
                            viewModel.generateShareCard { card ->
                                cardLoading = false
                                if (card != null) {
                                    shareCard = card
                                } else {
                                    Toast.makeText(
                                        context,
                                        "تعذر إنشاء بطاقة اللوحة",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (cardLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Default.Share, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (cardLoading) "جارٍ إنشاء البطاقة…"
                        else "مشاركة بطاقة اللوحة (صورة)",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            if (originalImage != null) {
                item {
                    OutlinedButton(
                        onClick = { shareImage(originalImage) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("مشاركة الصورة الأصلية")
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "سجل المشاهدات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${state.sightings.size} مشاهدة",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.sightings.isEmpty()) {
                item {
                    Text(
                        "لا توجد مشاهدات مسجلة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.sightings, key = { it.id }) { sighting ->
                    SightingCard(sighting)
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    shareCard?.let { card ->
        AlertDialog(
            onDismissRequest = { shareCard = null },
            title = { Text("بطاقة اللوحة") },
            text = {
                AsyncImage(
                    model = File(card.absolutePath),
                    contentDescription = "بطاقة اللوحة",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        shareFile(card, "image/png", "مشاركة بطاقة اللوحة")
                        shareCard = null
                    },
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("مشاركة")
                }
            },
            dismissButton = {
                TextButton(onClick = { shareCard = null }) { Text("إغلاق") }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف اللوحة؟") },
            text = { Text("سيتم حذف كل المشاهدات والصور المرتبطة بها نهائيًا.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete()
                    },
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") }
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
private fun PlateSummaryCard(plate: PlateEntity) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        plate.displayArabic,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        plate.latin,
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDirection = TextDirection.Ltr,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                ConfidenceRing(plate.bestConfidence)
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SummaryStat("المشاهدات", plate.sightingCount.toString())
                SummaryStat("التكرار", plate.repeatCount.toString())
                SummaryStat("أول رؤية", PlateNormalizer.timeAgo(plate.firstSeen))
                SummaryStat("آخر رؤية", PlateNormalizer.timeAgo(plate.lastSeen))
            }
        }
    }
}

@Composable
private fun ConfidenceRing(confidence: Float) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(66.dp)) {
        CircularProgressIndicator(
            progress = { confidence.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(),
            strokeWidth = 6.dp,
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
        )
        Text(
            "${(confidence * 100).toInt()}%",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LatestSightingCard(plate: PlateEntity, sighting: SightingEntity?) {
    val context = LocalContext.current
    val full = sighting?.fullImagePath?.takeIf { it.isNotBlank() }
    val crop = sighting?.plateImagePath?.takeIf { it.isNotBlank() }

    Card(shape = RoundedCornerShape(20.dp)) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (full != null) 240.dp else 170.dp)
                    .background(Color.Black),
            ) {
                val image = full ?: crop
                if (image != null) {
                    AsyncImage(
                        model = File(image),
                        contentDescription = "صورة المركبة",
                        contentScale = if (full != null) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Default.Image,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(42.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "لا توجد صورة محفوظة",
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (crop != null) {
                        Surface(
                            modifier = Modifier
                                .width(124.dp)
                                .height(52.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = Color.White,
                            shadowElevation = 3.dp,
                        ) {
                            AsyncImage(
                                model = File(crop),
                                contentDescription = "قصاصة اللوحة",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(3.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                sighting?.cameraName?.takeIf { it.isNotBlank() }
                                    ?: "كاميرا الهاتف",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            sighting?.let { date(it.seenAt) } ?: "—",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val place = listOfNotNull(
                    sighting?.city?.takeIf { it.isNotBlank() },
                    sighting?.country?.takeIf { it.isNotBlank() },
                ).joinToString("، ")
                if (place.isNotBlank() || sighting?.hasLocation != true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            place.ifBlank { "الموقع غير متاح" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (sighting?.hasLocation == true) {
                    val lat = sighting.latitude ?: 0.0
                    val lon = sighting.longitude ?: 0.0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            String.format(Locale.US, "%.5f, %.5f", lat, lon),
                            style = MaterialTheme.typography.labelMedium.copy(
                                textDirection = TextDirection.Ltr,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    android.net.Uri.parse("geo:$lat,$lon?q=$lat,$lon"),
                                )
                                runCatching { context.startActivity(intent) }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Text("عرض الموقع", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (plate.isWatchlisted) {
                    InfoPill("لوحة مراقبة", gold = true)
                }
            }
        }
    }
}

@Composable
private fun InfoPill(text: String, gold: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (gold) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = if (gold) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SightingCard(sighting: SightingEntity) {
    val context = LocalContext.current
    var showFullImage by remember { mutableStateOf(false) }
    val fullImage = sighting.fullImagePath?.takeIf { it.isNotBlank() }
    val latitude = sighting.latitude ?: 0.0
    val longitude = sighting.longitude ?: 0.0

    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            if (fullImage != null) {
                AsyncImage(
                    model = File(fullImage),
                    contentDescription = "صورة المشاهدة",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clickable { showFullImage = true },
                )
            }
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (sighting.plateImagePath != null) {
                        AsyncImage(
                            model = File(sighting.plateImagePath),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            Icons.Default.Image,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.35f),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            date(sighting.seenAt),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!sighting.valid) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "غير مؤكدة",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Text(
                        sighting.cameraName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val place = listOfNotNull(
                        sighting.city?.takeIf { it.isNotBlank() },
                        sighting.country?.takeIf { it.isNotBlank() },
                    ).joinToString("، ")
                    if (place.isNotBlank()) {
                        Text(
                            place,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "ثقة ${(sighting.confidence * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (sighting.hasLocation) {
                            Text(
                                "GPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (sighting.speed != null) {
                            Text(
                                "${(sighting.speed * 3.6f).toInt()} كم/س",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (sighting.hasLocation) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                String.format(
                                    Locale.US,
                                    "%.5f, %.5f",
                                    latitude,
                                    longitude,
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    textDirection = TextDirection.Ltr,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            TextButton(
                                onClick = { openMap(context, latitude, longitude) },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text("خريطة", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullImage && fullImage != null) {
        AlertDialog(
            onDismissRequest = { showFullImage = false },
            title = { Text("صورة المشاهدة") },
            text = {
                AsyncImage(
                    model = File(fullImage),
                    contentDescription = "صورة المشاهدة كاملة",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black),
                )
            },
            confirmButton = {
                if (sighting.hasLocation) {
                    TextButton(
                        onClick = {
                            openMap(context, latitude, longitude)
                            showFullImage = false
                        },
                    ) { Text("عرض الموقع") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullImage = false }) { Text("إغلاق") }
            },
        )
    }
}

private fun openMap(context: android.content.Context, latitude: Double, longitude: Double) {
    val intent = Intent(
        Intent.ACTION_VIEW,
        android.net.Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude"),
    )
    runCatching { context.startActivity(intent) }
}

private fun date(timestamp: Long): String =
    SimpleDateFormat("yyyy/MM/dd · HH:mm", Locale.getDefault()).format(Date(timestamp))
