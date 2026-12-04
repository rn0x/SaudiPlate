package com.saudiplate.alpr.ui.live

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saudiplate.alpr.domain.PlateNormalizer
import com.saudiplate.alpr.ui.camera.CameraOrientationEffect
import com.saudiplate.alpr.ui.camera.CameraPrefs
import com.saudiplate.alpr.ui.camera.findActivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(
    onOpenSettings: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenPlate: (Long) -> Unit,
    viewModel: LiveViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Observe configuration changes so a display rotation re-binds CameraX
    // with the new target rotation; otherwise analysis frames stay sideways.
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val displayRotation = LocalView.current.display?.rotation ?: Surface.ROTATION_0
    val recentListState = rememberLazyListState()

    // New sightings are prepended to the list. In RTL the first item sits at
    // the right edge, so without this the user would have to scroll left to
    // discover that a new plate was saved.
    LaunchedEffect(state.recent.firstOrNull()?.timestamp) {
        if (state.recent.isNotEmpty()) {
            recentListState.scrollToItem(0)
        }
    }
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasLocation by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var useFront by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var orientationMode by rememberSaveable {
        mutableIntStateOf(CameraPrefs.phoneOrientation(context))
    }

    CameraOrientationEffect(orientationMode)

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCamera = granted
        if (granted) viewModel.start()
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasLocation = granted }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (hasCamera) {
            viewModel.start()
        } else {
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(hasCamera, state.settings.gpsEnabled) {
        if (hasCamera && state.settings.gpsEnabled && !hasLocation) {
            locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    DisposableEffect(Unit) {
        // A live ALPR view is only useful while the display is on.
        val activity = context.findActivity()
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            viewModel.pause()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.Black),
        ) {
            if (hasCamera) {
                PhoneCameraPreview(
                    modifier = Modifier.fillMaxSize(),
                    active = state.analyzing,
                    useFrontCamera = useFront,
                    torchEnabled = torch,
                    analysisWidth = state.settings.analysisWidth,
                    frameSkip = state.settings.frameSkip,
                    displayRotation = displayRotation,
                    onFrame = { bitmap, done -> viewModel.submitFrame(bitmap, done) },
                    onError = { /* surfaced by the view model when possible */ },
                )
                PlateOverlay(
                    detections = state.detections,
                    frameWidth = state.frameWidth,
                    frameHeight = state.frameHeight,
                    modifier = Modifier.fillMaxSize(),
                )
                if (state.analyzing) {
                    val transition = rememberInfiniteTransition(label = "scan")
                    val progress by transition.animateFloat(
                        initialValue = 0.06f,
                        targetValue = 0.94f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(3200, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse,
                        ),
                        label = "scanProgress",
                    )
                    Canvas(Modifier.fillMaxSize()) {
                        val y = size.height * progress
                        drawLine(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0x6622C55E),
                                    Color.Transparent,
                                ),
                            ),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                }
            } else {
                PermissionCard(
                    onRequest = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = onOpenSettings,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xCC0B1220), Color.Transparent),
                        ),
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = { },
                    label = { Text("كاميرا الهاتف", color = Color.White) },
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenImport) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = "استيراد من المعرض",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = { torch = !torch }) {
                    Icon(
                        if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "الفلاش",
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = {
                        useFront = !useFront
                        torch = false
                    },
                ) {
                    Icon(
                        Icons.Default.Cameraswitch,
                        contentDescription = "تبديل الكاميرا",
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = {
                        orientationMode = (orientationMode + 1) % 3
                        CameraPrefs.setPhoneOrientation(context, orientationMode)
                        Toast.makeText(
                            context,
                            when (orientationMode) {
                                1 -> "الوضع العرضي"
                                2 -> "الوضع الطولي"
                                else -> "الوضع التلقائي"
                            },
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Icon(
                        Icons.Default.ScreenRotation,
                        contentDescription = when (orientationMode) {
                            1 -> "الوضع العرضي"
                            2 -> "الوضع الطولي"
                            else -> "الوضع التلقائي"
                        },
                        tint = if (orientationMode == 0) {
                            Color(0xFF4ADE80)
                        } else {
                            Color.White
                        },
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "الإعدادات",
                        tint = Color.White,
                    )
                }
            }

            if (state.settings.showPerformance && hasCamera) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0x990B1220),
                ) {
                    Text(
                        text = "${state.fps.toInt()} FPS · ${state.latencyMs} ms",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium.copy(
                            textDirection = TextDirection.Ltr,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (state.alertPlate != null) {
                Card(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp, start = 12.dp, end = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFB45309)),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "لوحة مراقبة!",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "${state.alertArabic ?: ""} · ${state.alertPlate ?: ""}",
                                color = Color.White,
                            )
                        }
                        TextButton(onClick = viewModel::dismissAlert) {
                            Text("إخفاء", color = Color.White)
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(MaterialTheme.colorScheme.surface)
                .then(if (isLandscape) Modifier.navigationBarsPadding() else Modifier)
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 6.dp else 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = viewModel::toggleAnalyzing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.analyzing) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        if (state.analyzing) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.analyzing) "إيقاف التحليل" else "تشغيل التحليل")
                }
                FilledTonalIconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "الإعدادات")
                }
            }

            if (state.lastError != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .background(
                            MaterialTheme.colorScheme.errorContainer,
                            RoundedCornerShape(8.dp),
                        )
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        state.lastError ?: "",
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = viewModel::clearError) { Text("إغلاق") }
                }
            }

            if (!isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "آخر المشاهدات",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${state.savedCount} محفوظة",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!isLandscape) {
                if (state.recent.isEmpty()) {
                    Text(
                        "لا توجد مشاهدة محفوظة بعد. وجّه الكاميرا نحو اللوحة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                LazyRow(
                    state = recentListState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.recent, key = { "${it.plateId}-${it.timestamp}" }) { item ->
                        Card(
                            onClick = { onOpenPlate(item.plateId) },
                            modifier = Modifier.width(190.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (item.duplicate) Icons.Default.Warning else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (item.duplicate) Color(0xFFF59E0B) else Color(0xFF22C55E),
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        item.arabic,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
                                    Text(
                                        item.latin,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        if (item.duplicate) "تكرار" else PlateNormalizer.timeAgo(item.timestamp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Default.Cameraswitch,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "نحتاج إذن الكاميرا",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "لقراءة اللوحات مباشرة. الصور تُعالج وتُحفظ على جهازك فقط.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Button(onClick = onRequest, modifier = Modifier.fillMaxWidth()) {
                    Text("السماح بالكاميرا")
                }
                TextButton(onClick = onOpenSettings) {
                    Text("فتح إعدادات التطبيق")
                }
            }
        }
    }
}
