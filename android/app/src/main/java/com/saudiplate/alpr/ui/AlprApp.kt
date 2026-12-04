package com.saudiplate.alpr.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.saudiplate.alpr.ui.about.AboutScreen
import com.saudiplate.alpr.ui.camera.ExternalCameraScreen
import com.saudiplate.alpr.ui.cameras.CamerasScreen
import com.saudiplate.alpr.ui.detail.DetailScreen
import com.saudiplate.alpr.ui.gallery.ImportScreen
import com.saudiplate.alpr.ui.live.LiveScreen
import com.saudiplate.alpr.ui.records.RecordsScreen
import com.saudiplate.alpr.ui.settings.SettingsScreen
import com.saudiplate.alpr.ui.watchlist.WatchlistScreen

private data class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val topDestinations = listOf(
    TopDestination("live", "القراءة", Icons.Default.CameraAlt),
    TopDestination("records", "السجل", Icons.AutoMirrored.Filled.List),
    TopDestination("watchlist", "المراقبة", Icons.Default.Star),
    TopDestination("cameras", "الكاميرات", Icons.Default.Videocam),
    TopDestination("settings", "الإعدادات", Icons.Default.Settings),
)

@Composable
fun AlprApp(
    pendingPlateId: Long?,
    pendingCameraId: Long?,
    pendingOpenCameras: Boolean,
    onPendingConsumed: () -> Unit,
    onPendingCameraConsumed: () -> Unit,
    onPendingOpenCamerasConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showBottomBar = topDestinations.any { it.route == route } &&
        !(isLandscape && route == "live")
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    LaunchedEffect(pendingPlateId) {
        val id = pendingPlateId ?: return@LaunchedEffect
        navController.navigate("detail/$id")
        onPendingConsumed()
    }

    LaunchedEffect(pendingCameraId) {
        val id = pendingCameraId ?: return@LaunchedEffect
        navController.navigate("camera/$id")
        onPendingCameraConsumed()
    }

    LaunchedEffect(pendingOpenCameras) {
        if (!pendingOpenCameras) return@LaunchedEffect
        navController.navigate("cameras") {
            popUpTo(navController.graph.findStartDestination().id) {
                inclusive = false
            }
            launchSingleTop = true
        }
        onPendingOpenCamerasConsumed()
    }

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color(0xFF0B1424), Color(0xFF070B14))
                        } else {
                            listOf(Color(0xFFF8FAFC), Color(0xFFE8EEF7))
                        },
                    ),
                ),
        ) {
            Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (showBottomBar) {
                    Surface(
                        modifier = Modifier.navigationBarsPadding(),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                        shadowElevation = 18.dp,
                    ) {
                        NavigationBar(
                            containerColor = Color.Transparent,
                            windowInsets = WindowInsets(0),
                        ) {
                            topDestinations.forEach { destination ->
                                NavigationBarItem(
                                    selected = route == destination.route,
                                    onClick = {
                                        if (route != destination.route) {
                                            // If the destination is already in
                                            // the back stack (for example Live ->
                                            // Settings via the gear icon), pop
                                            // back to it. The old popUpTo/
                                            // restoreState combination could
                                            // leave Settings visible when the
                                            // Live tab was tapped again.
                                            val returned = navController.popBackStack(
                                                destination.route,
                                                inclusive = false,
                                            )
                                            if (!returned) {
                                                navController.navigate(destination.route) {
                                                    popUpTo(
                                                        navController.graph.findStartDestination().id,
                                                    ) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            destination.icon,
                                            contentDescription = destination.label,
                                        )
                                    },
                                    label = { Text(destination.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = "live",
                modifier = Modifier.padding(padding),
                enterTransition = {
                    fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.98f)
                },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = {
                    fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.98f)
                },
                popExitTransition = {
                    fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.99f)
                },
            ) {
            composable("live") {
                LiveScreen(
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenImport = { navController.navigate("import") },
                    onOpenPlate = { id -> navController.navigate("detail/$id") },
                )
            }
            composable("records") {
                RecordsScreen(
                    onOpenPlate = { id -> navController.navigate("detail/$id") },
                    onOpenImport = { navController.navigate("import") },
                )
            }
            composable("watchlist") {
                WatchlistScreen()
            }
            composable("cameras") {
                CamerasScreen(
                    onOpenLive = {
                        navController.navigate("live") {
                            popUpTo(navController.graph.findStartDestination().id) {
                                inclusive = false
                            }
                            launchSingleTop = true
                        }
                    },
                    onOpenCamera = { id -> navController.navigate("camera/$id") },
                )
            }
            composable("settings") {
                SettingsScreen(onOpenAbout = { navController.navigate("about") })
            }
            composable("import") {
                ImportScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPlate = { id -> navController.navigate("detail/$id") },
                )
            }
            composable("about") {
                AboutScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = "detail/{plateId}",
                arguments = listOf(navArgument("plateId") { type = NavType.LongType }),
            ) {
                DetailScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = "camera/{cameraId}",
                arguments = listOf(navArgument("cameraId") { type = NavType.LongType }),
            ) {
                ExternalCameraScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPlate = { id -> navController.navigate("detail/$id") },
                )
            }
        }
    }
    }
    }
}

