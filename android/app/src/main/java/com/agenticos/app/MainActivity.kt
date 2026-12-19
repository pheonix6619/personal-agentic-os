package com.agenticos.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agenticos.app.data.notify.AppNotificationCoordinator
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.usecase.ManageProfileSecurityUseCase
import com.agenticos.app.domain.usecase.PersonalityManagerUseCase
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import com.agenticos.app.ui.components.AosSplashOverlay
import com.agenticos.app.ui.components.AppUpdateViewModel
import com.agenticos.app.ui.components.OtaUpgradePromptDialog
import com.agenticos.app.ui.components.rememberReducedMotion
import com.agenticos.app.ui.navigation.AosNavGraph
import com.agenticos.app.ui.navigation.AosRoutes
import com.agenticos.app.ui.theme.AtelierTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var prefsUseCase: PreferencesAndExtensionsUseCase

    @Inject
    lateinit var profileSecurityUseCase: ManageProfileSecurityUseCase

    @Inject
    lateinit var personalityManagerUseCase: PersonalityManagerUseCase

    @Inject
    lateinit var notificationCoordinator: AppNotificationCoordinator

    private var sharedTextState by mutableStateOf<String?>(null)
    private var sharedImagesState by mutableStateOf<List<Uri>>(emptyList())
    private var targetConversationIdState by mutableStateOf<String?>(null)
    private var openOtaRequestedState by mutableStateOf(false)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractSharePayload(intent)

        setContent {
            val prefs by prefsUseCase.observePreferences().collectAsStateWithLifecycle(
                initialValue = AppPreferences(
                    serverUrl = BuildConfig.DEFAULT_SERVER_URL,
                    themeMode = ThemeMode.DARK,
                    accentPreset = AccentPreset.SAGE_EMERALD,
                    useDynamicColor = false,
                    hapticsEnabled = true,
                    reducedMotionOverride = false,
                )
            )
            val personalityConfig by personalityManagerUseCase.observeConfig().collectAsStateWithLifecycle(
                initialValue = LocalPersonalityConfig()
            )
            val appUpdateViewModel: AppUpdateViewModel = hiltViewModel()
            val updateState by appUpdateViewModel.state.collectAsStateWithLifecycle()
            val notifPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !notificationCoordinator.hasNotificationPermission() &&
                    !prefsUseCase.hasAskedNotificationPermission()
                ) {
                    prefsUseCase.markNotificationPermissionAsked()
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            LaunchedEffect(openOtaRequestedState) {
                if (openOtaRequestedState) {
                    openOtaRequestedState = false
                    appUpdateViewModel.openOtaFromNotification()
                }
            }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> notificationCoordinator.setAppInForeground(true)
                        Lifecycle.Event.ON_STOP -> notificationCoordinator.setAppInForeground(false)
                        Lifecycle.Event.ON_RESUME -> appUpdateViewModel.checkForUpdatesOnOpen(force = false)
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val windowSize = calculateWindowSizeClass(this)
            val reducedMotion = rememberReducedMotion(prefs.reducedMotionOverride)
            val initialRoute = remember {
                if (profileSecurityUseCase.hasSavedSession()) AosRoutes.WORKSPACE else AosRoutes.AUTH
            }

            val activePersonalityHex = personalityConfig.personalities
                .firstOrNull { it.id == personalityConfig.activePersonalityId }
                ?.uiAccentHex

            AtelierTheme(
                themeMode = prefs.themeMode,
                accentPreset = prefs.accentPreset,
                activePersonalityId = personalityConfig.activePersonalityId,
                activePersonalityAccentHex = activePersonalityHex,
                useDynamicColor = prefs.useDynamicColor,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AosNavGraph(
                        widthSizeClass = windowSize.widthSizeClass,
                        initialStartDestination = initialRoute,
                        sharedText = sharedTextState,
                        sharedImages = sharedImagesState,
                        targetConversationId = targetConversationIdState,
                        onConsumeTargetConversation = { targetConversationIdState = null },
                        onConsumeShares = {
                            sharedTextState = null
                            sharedImagesState = emptyList()
                        },
                    )
                    OtaUpgradePromptDialog(
                        state = updateState,
                        onDismiss = appUpdateViewModel::dismissUpgradePrompt,
                        onConfirmInstall = { appUpdateViewModel.installOrDownloadUpdate(this@MainActivity) },
                    )
                    AosSplashOverlay(reducedMotion = reducedMotion)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharePayload(intent)
    }

    private fun extractSharePayload(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(AppNotificationCoordinator.EXTRA_CONVERSATION_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { targetConversationIdState = it }
        if (intent.getBooleanExtra(AppNotificationCoordinator.EXTRA_OPEN_OTA, false)) {
            openOtaRequestedState = true
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let {
                    sharedTextState = it
                }
                val streamUri = readParcelableUri(intent, Intent.EXTRA_STREAM)
                if (streamUri != null) {
                    sharedImagesState = listOf(streamUri)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = readParcelableUriList(intent, Intent.EXTRA_STREAM)
                if (uris.isNotEmpty()) {
                    sharedImagesState = uris.take(4)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readParcelableUri(intent: Intent, key: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            intent.getParcelableExtra(key)
        }

    @Suppress("DEPRECATION")
    private fun readParcelableUriList(intent: Intent, key: String): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(key).orEmpty()
        }
}
