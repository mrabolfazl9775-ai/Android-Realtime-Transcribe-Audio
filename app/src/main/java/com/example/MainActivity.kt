package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.audio.VoicePreviewPlayer
import com.example.data.auth.attemptAutoSignIn
import com.example.data.auth.authStateFlow
import com.example.data.auth.signOutUser
import com.example.data.model.AccentPalette
import com.example.data.model.ThemeMode
import com.example.data.model.UiLanguage
import com.example.data.repository.SedaTunnelRepository
import com.example.localization.stringsFor
import com.example.security.configureAppCheck
import com.example.service.DubbingForegroundService
import com.example.service.TunnelStateManager
import com.example.service.TunnelStatus
import com.example.ui.components.StudioAmbientBackground
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.PresetsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TunnelHubScreen
import com.example.ui.theme.SedaTunnelTheme
import com.example.ui.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

const val ROUTE_TUNNEL = "tunnel_hub"
const val ROUTE_PRESETS = "presets"
const val ROUTE_HISTORY = "history"
const val ROUTE_SETTINGS = "settings"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase ops
        configureAppCheck(this, intent)

        // STEP 2: Enable Edge-to-Edge display
        enableEdgeToEdge()

        setContent {
            AppRoot()
        }
    }
}

@Composable
fun AppRoot(auth: FirebaseAuth = Firebase.auth) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    var guestUiLanguage by rememberSaveable { mutableStateOf(UiLanguage.FA) }
    var autoSignInAttempted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!autoSignInAttempted && auth.currentUser == null) {
            autoSignInAttempted = true
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        SedaTunnelTheme(
            themeMode = ThemeMode.DARK,
            accentPalette = AccentPalette.CYAN,
            uiLanguage = guestUiLanguage
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                AuthScreen(
                    uiLanguage = guestUiLanguage,
                    onToggleLanguage = { guestUiLanguage = it },
                    onAuthSuccess = {}
                )
            }
        }
    } else {
        key(user.uid) {
            AuthenticatedStudioShell(
                currentUser = user,
                credentialManager = credentialManager
            )
        }
    }
}

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
private fun AuthenticatedStudioShell(
    currentUser: FirebaseUser,
    credentialManager: CredentialManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = currentUser.uid

    val studioViewModel: StudioViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                StudioViewModel(
                    repository = SedaTunnelRepository(db),
                    voicePreviewPlayer = VoicePreviewPlayer(app),
                    currentUserId = uid,
                    currentUser = currentUser
                )
            }
        }
    )

    val settings by studioViewModel.settings.collectAsStateWithLifecycle()
    val presetsState by studioViewModel.presetsState.collectAsStateWithLifecycle()
    val sessionsState by studioViewModel.sessionsState.collectAsStateWithLifecycle()
    val isPreviewPlaying by studioViewModel.isPreviewPlaying.collectAsStateWithLifecycle()
    val runtimeState by TunnelStateManager.state.collectAsStateWithLifecycle()

    val uiLanguage = settings.resolvedUiLanguage()
    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }
    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()

    LaunchedEffect(Unit) {
        studioViewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    fun notifyServiceIfRunning() {
        if (TunnelStateManager.state.value.status != TunnelStatus.IDLE) {
            runCatching {
                context.startService(
                    Intent(context, DubbingForegroundService::class.java)
                        .setAction(DubbingForegroundService.ACTION_UPDATE_SETTINGS)
                )
            }
        }
    }

    val tabs = remember(strings) {
        listOf(
            NavTab(ROUTE_TUNNEL, strings.navTunnel, Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, "nav_tunnel"),
            NavTab(ROUTE_PRESETS, strings.navPresets, Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_presets"),
            NavTab(ROUTE_HISTORY, strings.navHistory, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
            NavTab(ROUTE_SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_TUNNEL

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    SedaTunnelTheme(
        themeMode = settings.resolvedThemeMode(),
        accentPalette = settings.resolvedAccent(),
        uiLanguage = uiLanguage
    ) {
        StudioAmbientBackground(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                                tonalElevation = 4.dp,
                                windowInsets = WindowInsets.navigationBars
                            ) {
                                tabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateToTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f)
                            ) {
                                tabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateToTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_TUNNEL,
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(ROUTE_TUNNEL) {
                                TunnelHubScreen(
                                    settings = settings,
                                    runtimeState = runtimeState,
                                    onToggleUiLanguage = {
                                        val next = if (uiLanguage == UiLanguage.FA) UiLanguage.EN else UiLanguage.FA
                                        studioViewModel.setUiLanguage(next)
                                        notifyServiceIfRunning()
                                    },
                                    onSelectLanguages = { src, tgt ->
                                        studioViewModel.setLanguages(src, tgt)
                                        notifyServiceIfRunning()
                                    },
                                    onSwapLanguages = {
                                        studioViewModel.swapLanguages()
                                        notifyServiceIfRunning()
                                    },
                                    onSelectEngineMode = {
                                        studioViewModel.setEngineMode(it)
                                        notifyServiceIfRunning()
                                    },
                                    onSelectCaptureSource = { studioViewModel.setCaptureSource(it) },
                                    onDuckingChange = { value, persist ->
                                        studioViewModel.setDuckingLevel(value, persist)
                                        if (persist) notifyServiceIfRunning()
                                    },
                                    onToggleOverlay = {
                                        studioViewModel.setFloatingOverlayEnabled(it)
                                        notifyServiceIfRunning()
                                    },
                                    onSaveSession = { captions, duration ->
                                        val defaultTitle = "${settings.sourceLang.uppercase()} → ${settings.targetLang.uppercase()}"
                                        studioViewModel.saveSessionFromCaptions(
                                            captions = captions,
                                            durationSeconds = duration,
                                            defaultTitle = defaultTitle,
                                            successMessage = strings.sessionSaved
                                        )
                                    },
                                    onShowMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            }

                            composable(ROUTE_PRESETS) {
                                PresetsScreen(
                                    presetsState = presetsState,
                                    uiLanguage = uiLanguage,
                                    onCreatePreset = { name ->
                                        studioViewModel.saveCurrentAsPreset(name, strings.presetApplied)
                                    },
                                    onApplyPreset = { preset ->
                                        studioViewModel.applyPreset(preset, strings.presetApplied)
                                        notifyServiceIfRunning()
                                    },
                                    onDeletePreset = { id -> studioViewModel.deletePreset(id) }
                                )
                            }

                            composable(ROUTE_HISTORY) {
                                HistoryScreen(
                                    sessionsState = sessionsState,
                                    uiLanguage = uiLanguage,
                                    onRenameSession = { id, title -> studioViewModel.renameSession(id, title) },
                                    onDeleteSession = { id -> studioViewModel.deleteSession(id) },
                                    onShowMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            }

                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    isPreviewPlaying = isPreviewPlaying,
                                    viewModel = studioViewModel,
                                    onSignOut = {
                                        if (TunnelStateManager.state.value.status != TunnelStatus.IDLE) {
                                            runCatching {
                                                context.startService(
                                                    Intent(context, DubbingForegroundService::class.java)
                                                        .setAction(DubbingForegroundService.ACTION_STOP)
                                                )
                                            }
                                        }
                                        signOutUser(credentialManager, scope)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
