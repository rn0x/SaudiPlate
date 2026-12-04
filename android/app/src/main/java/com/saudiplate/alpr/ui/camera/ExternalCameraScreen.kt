package com.saudiplate.alpr.ui.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saudiplate.alpr.domain.PlateNormalizer
import com.saudiplate.alpr.ui.live.PlateOverlay

/**
 * Full-screen external camera monitor.
 *
 * The screen switches to landscape and hides the system bars so the 16:9 dash
 * cam stream uses the whole display instead of a small strip inside a portrait
 * layout. Controls float over the video.
 */
@Composable
fun ExternalCameraScreen(
    onBack: () -> Unit,
    onOpenPlate: (Long) -> Unit,
    viewModel: ExternalViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val source = state.source
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var landscape by rememberSaveable {
        mutableStateOf(CameraPrefs.externalLandscape(context))
    }
    var videoWidth by remember { mutableIntStateOf(640) }
    var videoHeight by remember { mutableIntStateOf(368) }
    val recentListState = rememberLazyListState()

    LaunchedEffect(state.recent.firstOrNull()?.timestamp) {
        if (state.recent.isNotEmpty()) {
            recentListState.scrollToItem(0)
        }
    }

    // The ViewModel outlives this destination while another screen is on top.
    // Stop decoding/inference when the screen leaves the foreground and resume
    // on return, so a hidden camera does not keep burning CPU or saving rows.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onScreenStart()
                Lifecycle.Event.ON_STOP -> viewModel.stopStreaming()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopStreaming()
        }
    }
    LaunchedEffect(Unit) { viewModel.onScreenStart() }

    // Landscape/portrait while this screen is visible. The system bars stay
    // visible: the whole camera screen is padded by safeDrawingPadding so the
    // preview, the title and the bottom controls never draw underneath the
    // status/navigation bars.
    DisposableEffect(landscape) {
        val activity = context.findActivity()
        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation =
                previousOrientation?.takeIf {
                    it != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                } ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
        if (state.rtsp) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val screenWidth = constraints.maxWidth.toFloat()
                val screenHeight = constraints.maxHeight.toFloat()
                val aspect = (videoWidth.toFloat() / videoHeight).coerceAtLeast(0.1f)
                val screenAspect = screenWidth / screenHeight
                // Portrait: fill the width and keep the camera's aspect ratio,
                // aligned to the top. The picture is not stretched downwards to
                // the bottom of the screen.
                //
                // Landscape: stretch the complete frame to the safe area with a
                // non-uniform layer scale, so nothing is cropped and there are
                // no black bars.
                val isPortrait = screenHeight > screenWidth
                val layoutWidth: Float
                val layoutHeight: Float
                val stretchX: Float
                val stretchY: Float
                if (isPortrait) {
                    layoutWidth = screenWidth
                    layoutHeight = screenWidth / aspect
                    stretchX = 1f
                    stretchY = 1f
                } else if (aspect < screenAspect) {
                    layoutHeight = screenHeight
                    layoutWidth = screenHeight * aspect
                    stretchX = screenWidth / layoutWidth
                    stretchY = 1f
                } else {
                    layoutWidth = screenWidth
                    layoutHeight = screenWidth / aspect
                    stretchX = 1f
                    stretchY = screenHeight / layoutHeight
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = if (isPortrait) {
                        Alignment.TopCenter
                    } else {
                        Alignment.Center
                    },
                ) {
                    // VLCVideoLayout.onAttachedToWindow() overwrites its own
                    // layout params with MATCH_PARENT. If requiredSize is put on
                    // the AndroidView itself, that overwrite makes the surface
                    // fill the whole screen and VLC letterboxes the picture
                    // inside it - the preview appears to grow, then shrink.
                    // Put the fixed size on a plain Compose Box and let the
                    // LibVLC view fill that Box instead.
                    Box(
                        modifier = Modifier
                            .requiredSize(
                                with(density) { layoutWidth.toDp() },
                                with(density) { layoutHeight.toDp() },
                            )
                            .graphicsLayer(
                                scaleX = stretchX,
                                scaleY = stretchY,
                            ),
                    ) {
                        // Recreate the LibVLC view after an orientation or
                        // rotation change; the surface size change alone can
                        // leave the preview black.
                        key(landscape) {
                            RtspPreview(
                                url = source?.url ?: "",
                                username = source?.username,
                                password = state.password,
                                active = state.running,
                                rotate180 = false,
                                modifier = Modifier.fillMaxSize(),
                                onFrame = viewModel::onRtspFrame,
                                onReady = viewModel::onRtspReady,
                                onError = viewModel::onRtspError,
                                onVideoSize = { width, height ->
                                    if (width > 0 && height > 0) {
                                        videoWidth = width
                                        videoHeight = height
                                    }
                                },
                            )
                        }
                        // The preview Box always has the video's aspect ratio,
                        // so the detection overlay maps 1:1 inside it.
                        PlateOverlay(
                            detections = state.detections,
                            frameWidth = state.frameWidth,
                            frameHeight = state.frameHeight,
                            modifier = Modifier.fillMaxSize(),
                            fitMode = true,
                        )
                    }
                }
            }
        } else {
            val frame = state.frame
            if (frame != null && !frame.isRecycled) {
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = "بث الكاميرا",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(10.dp))
                    Text(state.status, color = Color.White)
                    Text(
                        "تحقق من رابط الكاميرا واسم المستخدم وكلمة المرور",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        if (!state.rtsp) {
            PlateOverlay(
                detections = state.detections,
                frameWidth = state.frameWidth,
                frameHeight = state.frameHeight,
                modifier = Modifier.fillMaxSize(),
                fitMode = false,
            )
        }

        if (!state.running) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
            )
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text("البث متوقف", color = Color.White)
            }
        }

        // Top overlay: back, camera name/status, reconnect.
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC000000), Color.Transparent),
                    ),
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "رجوع",
                    tint = Color.White,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    source?.name ?: "كاميرا خارجية",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    state.status,
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconButton(
                onClick = {
                    landscape = !landscape
                    CameraPrefs.setExternalLandscape(context, landscape)
                },
            ) {
                Icon(
                    Icons.Default.ScreenRotation,
                    contentDescription = if (landscape) "العرض الطولي" else "العرض العرضي",
                    tint = Color.White,
                )
            }
            IconButton(onClick = viewModel::restart) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "إعادة الاتصال",
                    tint = Color.White,
                )
            }
        }

        if (state.alertPlate != null) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 12.dp, end = 12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFB45309)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("لوحة مراقبة!", color = Color.White, fontWeight = FontWeight.Bold)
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

        // Bottom overlay: live stats, controls, recent plates.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xF2000000)),
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0x990B1220),
                ) {
                    Text(
                        if (state.running) {
                            "${state.fps.toInt()} FPS · ${state.latencyMs} ms · " +
                                "${state.droppedFrames} مهمل"
                        } else {
                            "متوقف"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium.copy(
                            textDirection = TextDirection.Ltr,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = viewModel::toggleRunning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.running) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(
                        if (state.running) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.running) "إيقاف" else "تشغيل")
                }
            }

            state.error?.let { error ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xCC7F1D1D), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        error,
                        modifier = Modifier.weight(1f),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = viewModel::clearError) {
                        Text("إغلاق", color = Color.White)
                    }
                }
            }

            if (state.recent.isNotEmpty()) {
                LazyRow(
                    state = recentListState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.recent, key = { "${it.plateId}-${it.timestamp}" }) { item ->
                        Surface(
                            modifier = Modifier.clickable { onOpenPlate(item.plateId) },
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xCC111827),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (item.duplicate) {
                                        Icons.Default.Warning
                                    } else {
                                        Icons.Default.CheckCircle
                                    },
                                    contentDescription = null,
                                    tint = if (item.duplicate) {
                                        Color(0xFFF59E0B)
                                    } else {
                                        Color(0xFF22C55E)
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text(
                                        item.arabic,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        item.latin,
                                        color = Color.White.copy(alpha = 0.7f),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (item.duplicate) {
                                        "تكرار"
                                    } else {
                                        PlateNormalizer.timeAgo(item.timestamp)
                                    },
                                    color = Color.White.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.labelSmall,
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
