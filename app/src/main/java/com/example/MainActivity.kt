package com.example

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.CaptureStudioScreen
import com.example.ui.screens.SavedVideosScreen
import com.example.ui.theme.FrameCastTheme
import com.example.viewmodel.RecordingViewModel

private enum class AppDestination(val route: String) {
    STUDIO("capture_studio"),
    LIBRARY("saved_videos")
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            FrameCastTheme(darkTheme = true) {
                FrameCastApp()
            }
        }
    }
}

@Composable
private fun FrameCastApp(
    viewModel: RecordingViewModel = viewModel()
) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val savedVideos by viewModel.savedVideos.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.STUDIO) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Support system back gesture returning from Library to Capture Studio
    BackHandler(enabled = currentDestination != AppDestination.STUDIO) {
        currentDestination = AppDestination.STUDIO
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBannerMessage()
        }
    }

    // MediaProjection consent launcher
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startRecordingService(result.resultCode, data)
        } else {
            viewModel.showBannerMessage("Screen capture permission is required to record.")
        }
    }

    fun launchScreenCaptureConsent() {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }

    // Runtime permissions launcher (RECORD_AUDIO + POST_NOTIFICATIONS on Android 13+)
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micNeeded = config.audioSource.requiresMicPermission
        val micGranted = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)

        if (micNeeded && !micGranted) {
            viewModel.showBannerMessage("Microphone denied — proceeding with muted screen capture.")
        }
        launchScreenCaptureConsent()
    }

    fun requestPermissionsAndStartCapture() {
        val missingPermissions = buildList {
            if (config.audioSource.requiresMicPermission &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (missingPermissions.isNotEmpty()) {
            permissionsLauncher.launch(missingPermissions.toTypedArray())
        } else {
            launchScreenCaptureConsent()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = currentDestination == AppDestination.STUDIO,
                            onClick = { currentDestination = AppDestination.STUDIO },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == AppDestination.STUDIO) {
                                        Icons.Rounded.RadioButtonChecked
                                    } else {
                                        Icons.Outlined.RadioButtonChecked
                                    },
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("nav_tab_studio")
                        )

                        NavigationBarItem(
                            selected = currentDestination == AppDestination.LIBRARY,
                            onClick = {
                                currentDestination = AppDestination.LIBRARY
                                viewModel.refreshSavedVideos()
                            },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (savedVideos.isNotEmpty()) {
                                            Badge { Text(savedVideos.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentDestination == AppDestination.LIBRARY) {
                                            Icons.Rounded.VideoLibrary
                                        } else {
                                            Icons.Outlined.VideoLibrary
                                        },
                                        contentDescription = stringResource(R.string.nav_library)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_library)) },
                            modifier = Modifier.testTag("nav_tab_library")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = currentDestination == AppDestination.STUDIO,
                            onClick = { currentDestination = AppDestination.STUDIO },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == AppDestination.STUDIO) {
                                        Icons.Rounded.RadioButtonChecked
                                    } else {
                                        Icons.Outlined.RadioButtonChecked
                                    },
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("nav_rail_studio")
                        )
                        NavigationRailItem(
                            selected = currentDestination == AppDestination.LIBRARY,
                            onClick = {
                                currentDestination = AppDestination.LIBRARY
                                viewModel.refreshSavedVideos()
                            },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (savedVideos.isNotEmpty()) {
                                            Badge { Text(savedVideos.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentDestination == AppDestination.LIBRARY) {
                                            Icons.Rounded.VideoLibrary
                                        } else {
                                            Icons.Outlined.VideoLibrary
                                        },
                                        contentDescription = stringResource(R.string.nav_library)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_library)) },
                            modifier = Modifier.testTag("nav_rail_library")
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentDestination) {
                        AppDestination.STUDIO -> {
                            CaptureStudioScreen(
                                config = config,
                                phase = phase,
                                savedCount = savedVideos.size,
                                onStartRecordingClick = { requestPermissionsAndStartCapture() },
                                onStopAndRenderClick = { viewModel.stopAndRenderNow() },
                                onSelectDurationMinutes = { viewModel.setDurationMinutes(it) },
                                onSelectAudioSource = { viewModel.setAudioSource(it) },
                                onSelectVideoQuality = { viewModel.setVideoQuality(it) },
                                onToggleAutoCleanup = { viewModel.setAutoCleanupTemp(it) },
                                onOpenLibrary = {
                                    viewModel.refreshSavedVideos()
                                    currentDestination = AppDestination.LIBRARY
                                },
                                onDismissStatusBanner = { viewModel.dismissCompletedOrErrorState() }
                            )
                        }

                        AppDestination.LIBRARY -> {
                            SavedVideosScreen(
                                videos = savedVideos,
                                loadThumbnail = { path -> viewModel.loadThumbnail(path) },
                                resolveUri = { path -> viewModel.videosRepository.getContentUri(path) },
                                onShareVideo = { video ->
                                    val shareIntent = viewModel.videosRepository.buildShareIntent(video)
                                    context.startActivity(
                                        Intent.createChooser(shareIntent, "Share ${video.fileName}")
                                    )
                                },
                                onOpenExternalPlayer = { video ->
                                    try {
                                        val playIntent = viewModel.videosRepository.buildExternalPlayIntent(video)
                                        context.startActivity(playIntent)
                                    } catch (_: ActivityNotFoundException) {
                                        viewModel.showBannerMessage("No external video player installed.")
                                    }
                                },
                                onDeleteVideo = { video -> viewModel.deleteVideo(video) },
                                onRefresh = { viewModel.refreshSavedVideos() },
                                onGoToStudio = { currentDestination = AppDestination.STUDIO }
                            )
                        }
                    }
                }
            }
        }
    }
}
