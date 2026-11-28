package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.ZoyaForegroundService
import com.example.live.EmotionalTone
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.overlay.ZoyaOverlayManager
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.launch
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private enum class ZoyaTab {
    HOME,
    TOOLS,
    PERSONA,
    CHAT
}

private enum class ZoyaSubScreen {
    NONE,
    VOICE_ENGINE,
    PERSONAL,
    SETTINGS,
    ALL_PERMISSIONS
}

private data class QuickToolAction(
    val label: String,
    val subtitle: String,
    val command: String,
    val icon: ImageVector
)

@Composable
fun ZoyaScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    val buildConfigKey = remember {
        BuildConfig.GEMINI_API_KEY.trim().takeIf {
            it.isNotEmpty() && it != "MY_GEMINI_API_KEY" && it != "YOUR_API_KEY"
        } ?: ""
    }
    var apiKey by remember {
        mutableStateOf((prefs.getString("api_key", "") ?: "").trim().ifEmpty { buildConfigKey })
    }
    var showApiKeyDialog by remember { mutableStateOf(apiKey.isEmpty()) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(ZoyaOverlayManager.canDrawOverlays(context)) }
    var floatingOrbEnabled by remember { mutableStateOf(ZoyaOverlayManager.isFloatingOrbEnabled(context)) }
    var permissionsSummary by remember { mutableStateOf(countGrantedPermissions(context)) }
    var activeSubScreen by remember { mutableStateOf(ZoyaSubScreen.NONE) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult>(UpdateCheckResult.Idle) }
    var availableUpdateTag by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var currentTab by remember { mutableStateOf(ZoyaTab.HOME) }
    val zoyaState by ZoyaForegroundService.stateFlow.collectAsState()
    var serviceStarted by remember { mutableStateOf(ZoyaForegroundService.activeService != null) }
    var promptDraft by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = ZoyaOverlayManager.canDrawOverlays(context)
                floatingOrbEnabled = ZoyaOverlayManager.isFloatingOrbEnabled(context)
                permissionsSummary = countGrantedPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun triggerUpdateCheck(autoShowOnlyIfAvailable: Boolean = false) {
        if (!autoShowOnlyIfAvailable) {
            showUpdateDialog = true
            updateResult = UpdateCheckResult.Loading
        }
        coroutineScope.launch {
            val res = GitHubUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
            updateResult = res
            if (res is UpdateCheckResult.Success && res.release.isUpdateAvailable) {
                availableUpdateTag = res.release.tagName
                showUpdateDialog = true
            } else if (res is UpdateCheckResult.Success) {
                availableUpdateTag = null
            }
        }
    }

    LaunchedEffect(Unit) {
        triggerUpdateCheck(autoShowOnlyIfAvailable = true)
    }

    val emotionalToneState = ZoyaForegroundService.activeService?.liveSessionManager?.emotionalTone?.collectAsState()
    val currentEmotion = emotionalToneState?.value ?: EmotionalTone.NEUTRAL

    BackHandler(enabled = currentTab != ZoyaTab.HOME) {
        currentTab = ZoyaTab.HOME
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            val intent = Intent(context, ZoyaForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
            serviceStarted = true
        } else {
            Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchZoyaService() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasPhone = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

        if (hasMic && hasContacts && hasPhone) {
            val intent = Intent(context, ZoyaForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
            serviceStarted = true
            if (!ZoyaOverlayManager.canDrawOverlays(context) &&
                floatingOrbEnabled &&
                !prefs.getBoolean("overlay_prompt_shown", false)
            ) {
                prefs.edit().putBoolean("overlay_prompt_shown", true).apply()
                showOverlayPermissionDialog = true
            }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                )
            )
        }
    }

    fun handleCenterMicTap() {
        when {
            apiKey.isEmpty() -> showApiKeyDialog = true
            !serviceStarted -> launchZoyaService()
            zoyaState == ZoyaState.IDLE -> {
                val active = ZoyaForegroundService.activeService
                if (active != null) active.reconnectSession() else launchZoyaService()
            }
            else -> {
                context.stopService(Intent(context, ZoyaForegroundService::class.java))
                serviceStarted = false
            }
        }
    }

    fun sendCommandOrWake(command: String) {
        val normalized = command.trim()
        if (normalized.isEmpty()) return
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null && zoyaState != ZoyaState.IDLE) {
            activeService.sendTextMessage(normalized)
            Toast.makeText(context, "Sent to Zoya", Toast.LENGTH_SHORT).show()
        } else if (apiKey.isEmpty()) {
            showApiKeyDialog = true
        } else {
            launchZoyaService()
            Toast.makeText(context, "Waking Zoya...", Toast.LENGTH_SHORT).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = zoyaState)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
            ) {
                // Main Content Area above the Floating Dock
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (currentTab) {
                        ZoyaTab.HOME -> HomeTabContent(
                            zoyaState = zoyaState,
                            serviceStarted = serviceStarted,
                            currentEmotion = currentEmotion,
                            promptDraft = promptDraft,
                            onPromptChange = { promptDraft = it },
                            onSendPrompt = {
                                val text = promptDraft.trim()
                                if (text.isNotEmpty()) {
                                    sendCommandOrWake(text)
                                    promptDraft = ""
                                }
                            },
                            onTriggerCommand = { cmd -> sendCommandOrWake(cmd) },
                            onOpenMenu = { showMenu = true },
                            onCheckUpdates = { triggerUpdateCheck() },
                            availableUpdateTag = availableUpdateTag
                        )

                        ZoyaTab.TOOLS -> ToolsTabContent(
                            onRunCommand = { cmd -> sendCommandOrWake(cmd) },
                            onOpenAccessibility = {
                                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                context.startActivity(intent)
                            },
                            onOpenApiKey = { showApiKeyDialog = true },
                            onCheckUpdates = { triggerUpdateCheck() }
                        )

                        ZoyaTab.PERSONA -> PersonaTabContent(
                            currentEmotion = currentEmotion,
                            zoyaState = zoyaState,
                            onTestPrompt = { cmd -> sendCommandOrWake(cmd) },
                            onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
                            onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
                            onOpenApiKey = { showApiKeyDialog = true },
                            onCheckUpdates = { triggerUpdateCheck() }
                        )

                        ZoyaTab.CHAT -> ChatTabContent(
                            currentState = zoyaState,
                            promptDraft = promptDraft,
                            onPromptChange = { promptDraft = it },
                            onSendPrompt = {
                                val text = promptDraft.trim()
                                if (text.isNotEmpty()) {
                                    sendCommandOrWake(text)
                                    promptDraft = ""
                                }
                            },
                            onReconnect = {
                                val active = ZoyaForegroundService.activeService
                                if (active != null) active.reconnectSession() else launchZoyaService()
                            }
                        )
                    }
                }

                // Signature Floating Bottom Curved Dock with Protruding Center Mic FAB
                BottomFloatingDock(
                    currentTab = currentTab,
                    zoyaState = zoyaState,
                    serviceStarted = serviceStarted,
                    apiKeyMissing = apiKey.isEmpty(),
                    onSelectTab = { currentTab = it },
                    onCenterMicClick = { handleCenterMicTap() }
                )
            }
        }

        ZoyaSettingsDrawer(
            visible = showMenu,
            availableUpdateTag = availableUpdateTag,
            onDismiss = { showMenu = false },
            onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
            onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
            onOpenSettings = { activeSubScreen = ZoyaSubScreen.SETTINGS },
            onOpenApiKey = { showApiKeyDialog = true },
            onOpenAppUpdate = {
                if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                    triggerUpdateCheck()
                } else {
                    showUpdateDialog = true
                }
            },
            onOpenRules = { showRulesDialog = true },
            onOpenAbout = { showAboutDialog = true }
        )

        when (activeSubScreen) {
            ZoyaSubScreen.VOICE_ENGINE -> VoiceEngineScreen(
                onBack = { activeSubScreen = ZoyaSubScreen.NONE }
            )
            ZoyaSubScreen.PERSONAL -> PersonalSettingsScreen(
                initialApiKey = apiKey,
                onApiKeySaved = { saved ->
                    apiKey = saved.ifEmpty { buildConfigKey }
                },
                onBack = { activeSubScreen = ZoyaSubScreen.NONE }
            )
            ZoyaSubScreen.SETTINGS -> ZoyaSettingsScreen(
                floatingOrbEnabled = floatingOrbEnabled,
                hasOverlayPermission = hasOverlayPermission,
                permissionsSummary = permissionsSummary,
                onToggleFloatingOrb = { next ->
                    floatingOrbEnabled = next
                    ZoyaOverlayManager.setFloatingOrbEnabled(context, next)
                },
                onRequestOverlayPermission = {
                    ZoyaOverlayManager.openOverlayPermissionSettings(context)
                },
                onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
                onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
                onOpenAllPermissions = { activeSubScreen = ZoyaSubScreen.ALL_PERMISSIONS },
                onOpenApiKey = { showApiKeyDialog = true },
                onOpenAppUpdate = {
                    if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                        triggerUpdateCheck()
                    } else {
                        showUpdateDialog = true
                    }
                },
                onBack = { activeSubScreen = ZoyaSubScreen.NONE }
            )
            ZoyaSubScreen.ALL_PERMISSIONS -> AllPermissionsScreen(
                onBack = {
                    permissionsSummary = countGrantedPermissions(context)
                    hasOverlayPermission = ZoyaOverlayManager.canDrawOverlays(context)
                    activeSubScreen = ZoyaSubScreen.SETTINGS
                }
            )
            ZoyaSubScreen.NONE -> {}
        }
    }

    if (showApiKeyDialog) {
        var tempKey by remember { mutableStateOf(apiKey) }
        AlertDialog(
            containerColor = ObsidianElevated,
            titleContentColor = PearlWhite,
            textContentColor = SilverMuted,
            onDismissRequest = { showApiKeyDialog = false },
            title = {
                Text(
                    text = "Gemini API Key",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
            },
            text = {
                Column {
                    Text(
                        text = "Enter your Gemini API key to activate Zoya.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = tempKey,
                        onValueChange = { tempKey = it },
                        placeholder = { Text("AIza...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        trailingIcon = {
                            if (tempKey.isNotEmpty()) {
                                IconButton(onClick = { tempKey = "" }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "Clear key"
                                    )
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Get your API key from Google AI Studio",
                        style = MaterialTheme.typography.labelMedium,
                        color = SkyGlowLight,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))
                                context.startActivity(intent)
                            }
                            .padding(vertical = 4.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = tempKey.trim()
                        prefs.edit().putString("api_key", cleaned).apply()
                        apiKey = cleaned
                        showApiKeyDialog = false
                    }
                ) {
                    Text("Save", color = SkyGlowLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Cancel", color = SilverMuted)
                }
            }
        )
    }

    if (showUpdateDialog) {
        AppUpdateCardDialog(
            result = updateResult,
            onCheckNow = { triggerUpdateCheck() },
            onOpenUrl = { url ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            },
            onDismiss = { showUpdateDialog = false }
        )
    }

    if (showRulesDialog) {
        ZoyaRulesDialog(onDismiss = { showRulesDialog = false })
    }

    if (showAboutDialog) {
        AboutZoyaDialog(onDismiss = { showAboutDialog = false })
    }

    if (showOverlayPermissionDialog) {
        FloatingOrbPermissionDialog(
            onAllow = {
                showOverlayPermissionDialog = false
                ZoyaOverlayManager.openOverlayPermissionSettings(context)
            },
            onDismiss = { showOverlayPermissionDialog = false }
        )
    }
}

@Composable
private fun HomeTabContent(
    zoyaState: ZoyaState,
    serviceStarted: Boolean,
    currentEmotion: EmotionalTone,
    promptDraft: String,
    onPromptChange: (String) -> Unit,
    onSendPrompt: () -> Unit,
    onTriggerCommand: (String) -> Unit,
    onOpenMenu: () -> Unit,
    onCheckUpdates: () -> Unit,
    availableUpdateTag: String?
) {
    val context = LocalContext.current
    val calendar = remember { Calendar.getInstance() }
    val dayNumber = remember { SimpleDateFormat("d", Locale.getDefault()).format(calendar.time) }
    val dayMonthText = remember { SimpleDateFormat("EEE, MMM", Locale.getDefault()).format(calendar.time) }
    val timeText = remember { SimpleDateFormat("hh:mm", Locale.getDefault()).format(calendar.time) }
    val amPmText = remember { SimpleDateFormat("a", Locale.getDefault()).format(calendar.time) }

    val stateAccent by animateColorAsState(
        targetValue = when (zoyaState) {
            ZoyaState.IDLE -> SkyGlowLight
            ZoyaState.LISTENING -> SkyGlowPrimary
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(400),
        label = "homeAccent"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (serviceStarted && zoyaState != ZoyaState.IDLE) stateAccent else SilverMuted.copy(alpha = 0.5f))
                )
                Text(
                    text = "Zoya",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SkyGlowPrimary.copy(alpha = 0.28f))
                ) {
                    Text(
                        text = "Jaber Sir",
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyGlowLight,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (availableUpdateTag != null) {
                    Surface(
                        color = EmeraldGlow.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onCheckUpdates)
                    ) {
                        Text(
                            text = "Update $availableUpdateTag",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.8f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Settings",
                            tint = PearlWhite
                        )
                    }
                }
            }
        }

        // Centerpiece Orb + Wake-Word Status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ZoyaAuraCore(state = zoyaState)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    !serviceStarted -> "Tap the mic below to wake Zoya"
                    zoyaState == ZoyaState.LISTENING -> "Listening • Say \"Zoya\" first"
                    zoyaState == ZoyaState.THINKING -> "Thinking..."
                    zoyaState == ZoyaState.SPEAKING -> "Speaking • Mic Muted"
                    else -> "Disconnected • Tap mic to reconnect"
                },
                style = MaterialTheme.typography.labelLarge,
                color = stateAccent
            )
        }

        // Lower Reference Bento Section (3 Pills + 3 Squircle Cards + Capsule Input)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Row 1: 3 Tactile Pill Buttons (Gaane, Creator, Torch)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val localPrefs = remember(context) {
                    context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                }
                SoftClayPillButton(
                    label = "Gaane",
                    icon = Icons.Rounded.MusicNote,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val favSong = localPrefs.getString("favorite_song", "")?.trim().orEmpty()
                        val musicApp = localPrefs.getString("preferred_music_app", "YT Music") ?: "YT Music"
                        if (favSong.isNotEmpty()) {
                            onTriggerCommand("Zoya, $musicApp par mera favourite gaana '$favSong' bajao")
                        } else {
                            onTriggerCommand("Zoya, play a relaxing song")
                        }
                    }
                )
                SoftClayPillButton(
                    label = "Creator",
                    icon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, tomar developer ke?") }
                )
                SoftClayPillButton(
                    label = "Torch",
                    icon = Icons.Rounded.FlashlightOn,
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, turn on torch") }
                )
            }

            // Row 2: 3 Square Squircle Cards (Time/Mic, Aaj, Mood)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card 1: Somoy / Voice Status
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, kemon acho?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (zoyaState == ZoyaState.SPEAKING) Icons.Rounded.MicOff else Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = SilverMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Somoy",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = if (zoyaState == ZoyaState.SPEAKING) "Mic Muted" else "$amPmText • Ready",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WaterDrop,
                            contentDescription = null,
                            tint = stateAccent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (serviceStarted) zoyaState.name.lowercase().replaceFirstChar { it.uppercase() } else "Standby",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    }
                }

                // Card 2: Aaj (Today)
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, ajker tarikh koto?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = null,
                            tint = SilverMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Aaj",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = dayNumber,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    Text(
                        text = dayMonthText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Card 3: Mood (with heart watermark like reference)
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, amar mood ta bhalo kore dao") }
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = RoseSilk.copy(alpha = 0.20f),
                            modifier = Modifier
                                .size(62.dp)
                                .align(Alignment.CenterEnd)
                                .offset(x = 6.dp, y = 12.dp)
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = RoseSilk.copy(alpha = 0.85f),
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Mood",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Pyaar..."
                                    EmotionalTone.HAPPY -> "Khushi"
                                    EmotionalTone.SAD -> "Gentle"
                                    EmotionalTone.STRESSED -> "Calm"
                                    EmotionalTone.TIRED -> "Cozy"
                                    EmotionalTone.GRATEFUL -> "Sweet"
                                },
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                                color = PearlWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Sab bhalo"
                                    else -> currentEmotion.label
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }
                }
            }

            // Row 3: Capsule Prompt Input Bar ("Zoya se kuch bhi poochho...")
            PromptCapsuleBar(
                value = promptDraft,
                onValueChange = onPromptChange,
                onSend = onSendPrompt
            )
        }
    }
}

@Composable
private fun SoftClayPillButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.03f))
            )
        ),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = SkyGlowLight,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = PearlWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SoftClayBentoCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
            )
        ),
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(26.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun PromptCapsuleBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.15f), PearlWhite.copy(alpha = 0.04f))
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(listOf(ObsidianSurfaceVariant, CardBottomShade)),
                RoundedCornerShape(50)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = SilverMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "Zoya se kuch bhi poochho...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = SilverMuted.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = PearlWhite),
                    cursorBrush = SolidColor(SkyGlowLight),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                color = ObsidianElevated,
                shape = CircleShape,
                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
            ) {
                IconButton(
                    onClick = onSend,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send to Zoya",
                        tint = SkyGlowLight,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomFloatingDock(
    currentTab: ZoyaTab,
    zoyaState: ZoyaState,
    serviceStarted: Boolean,
    apiKeyMissing: Boolean,
    onSelectTab: (ZoyaTab) -> Unit,
    onCenterMicClick: () -> Unit
) {
    val isSpeaking = zoyaState == ZoyaState.SPEAKING
    val isActive = serviceStarted && zoyaState != ZoyaState.IDLE

    val centerTopColor = when {
        isSpeaking -> EmeraldGlow
        isActive -> AuroraViolet
        else -> SkyGlowLight
    }
    val centerBottomColor = when {
        isSpeaking -> AuroraTeal
        isActive -> SkyGlowDeep
        else -> SkyGlowPrimary
    }

    val centerTag = when {
        apiKeyMissing -> "setup_api_button"
        !serviceStarted -> "start_zoya_button"
        zoyaState == ZoyaState.IDLE -> "reconnect_button"
        else -> "disconnect_button"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Floating Dock Container
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(listOf(ObsidianSurfaceVariant, DockSurface)),
                    RoundedCornerShape(32.dp)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockNavItem(
                    label = "Home",
                    icon = Icons.Rounded.Home,
                    selected = currentTab == ZoyaTab.HOME,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(ZoyaTab.HOME) }
                )
                DockNavItem(
                    label = "Tools",
                    icon = Icons.Rounded.GridView,
                    selected = currentTab == ZoyaTab.TOOLS,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(ZoyaTab.TOOLS) }
                )

                // Space reserved for protruding center mic button
                Spacer(modifier = Modifier.width(74.dp))

                DockNavItem(
                    label = "Yaadein",
                    icon = Icons.Rounded.Psychology,
                    selected = currentTab == ZoyaTab.PERSONA,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(ZoyaTab.PERSONA) }
                )
                DockNavItem(
                    label = "Chat",
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    selected = currentTab == ZoyaTab.CHAT,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("logs_button"),
                    onClick = { onSelectTab(ZoyaTab.CHAT) }
                )
            }
        }

        // Protruding Glowing Center Mic FAB
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-14).dp),
            contentAlignment = Alignment.Center
        ) {
            // Soft outer aura halo
            Canvas(modifier = Modifier.size(80.dp)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            centerBottomColor.copy(alpha = 0.45f),
                            Color.Transparent
                        )
                    )
                )
            }

            Box(
                modifier = Modifier
                    .size(66.dp)
                    .shadow(14.dp, CircleShape, ambientColor = centerBottomColor, spotColor = centerBottomColor)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(centerTopColor, centerBottomColor)))
                    .border(2.dp, PearlWhite.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onCenterMicClick)
                    .testTag(centerTag),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(PearlWhite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = if (isActive) "Stop or Manage Zoya" else "Wake Zoya",
                        tint = if (isSpeaking) EmeraldGlow else SkyGlowDeep,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DockNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(58.dp)
            .padding(horizontal = 3.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary))
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) ObsidianDeep else SilverMuted,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) ObsidianDeep else SilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ToolsTabContent(
    onRunCommand: (String) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenApiKey: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val tools = remember {
        listOf(
            QuickToolAction("Call Contact", "Zoya, call...", "Zoya, open phone dialer", Icons.Rounded.Call),
            QuickToolAction("WhatsApp", "Send a quick message", "Zoya, open WhatsApp", Icons.AutoMirrored.Rounded.Chat),
            QuickToolAction("YouTube", "Search & watch videos", "Zoya, open YouTube", Icons.Rounded.PlayArrow),
            QuickToolAction("Torch", "Toggle camera flashlight", "Zoya, turn on torch", Icons.Rounded.FlashlightOn),
            QuickToolAction("Volume", "Adjust media level", "Zoya, set volume to 70 percent", Icons.AutoMirrored.Rounded.VolumeUp),
            QuickToolAction("Notifications", "Pull down shade", "Zoya, open notification panel", Icons.Rounded.NotificationsActive)
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Zoya Tools",
                style = MaterialTheme.typography.displayMedium,
                color = PearlWhite
            )
            Text(
                text = "Tap any tool or say \"Zoya\" before your command.",
                style = MaterialTheme.typography.bodyMedium,
                color = SilverMuted
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        items(tools) { tool ->
            SoftClayBentoCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onRunCommand(tool.command) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        color = SkyGlowPrimary.copy(alpha = 0.18f),
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = tool.label,
                            tint = SkyGlowLight,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tool.label, style = MaterialTheme.typography.titleMedium, color = PearlWhite)
                        Text(tool.subtitle, style = MaterialTheme.typography.bodyMedium, color = SilverMuted)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SoftClayPillButton(
                    label = "Auto-Click",
                    icon = Icons.Rounded.AccessibilityNew,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenAccessibility
                )
                SoftClayPillButton(
                    label = "API Key",
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenApiKey
                )
            }
        }

        item {
            SoftClayPillButton(
                label = "Check App Updates",
                icon = Icons.Rounded.SystemUpdate,
                modifier = Modifier.fillMaxWidth(),
                onClick = onCheckUpdates
            )
        }
    }
}

@Composable
private fun PersonaTabContent(
    currentEmotion: EmotionalTone,
    zoyaState: ZoyaState,
    onTestPrompt: (String) -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenApiKey: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    var activePersonality by remember {
        mutableStateOf(ZoyaPersonality.fromKey(prefs.getString("personality_mode", null)))
    }
    var activeLanguage by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Zoya & Yaadein",
                style = MaterialTheme.typography.displayMedium,
                color = PearlWhite
            )
            Text(
                text = "Mode: ${activePersonality.label} • ${activeLanguage.label} • Jaber Sir",
                style = MaterialTheme.typography.bodyMedium,
                color = SkyGlowLight
            )
        }

        item {
            SoftClayBentoCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = onOpenPersonal
            ) {
                Text("Personality Mode", style = MaterialTheme.typography.labelMedium, color = SkyGlowLight)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = activePersonality.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ZoyaPersonality.entries.forEach { mode ->
                        val isSelected = activePersonality == mode
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) SkyGlowLight.copy(alpha = 0.7f) else HairlineBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSelected) {
                                        Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary))
                                    } else {
                                        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade))
                                    },
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    activePersonality = mode
                                    prefs.edit().putString("personality_mode", mode.key).apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Personality: ${mode.label}", Toast.LENGTH_SHORT).show()
                                }
                                .testTag("personality_chip_${mode.key}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 11.dp, horizontal = 6.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) ObsidianDeep else PearlWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            SoftClayBentoCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = onOpenPersonal
            ) {
                Text("Voice Language", style = MaterialTheme.typography.labelMedium, color = SkyGlowLight)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Active: ${activeLanguage.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ZoyaLanguage.entries.forEach { lang ->
                        val isSelected = activeLanguage == lang
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) SkyGlowLight.copy(alpha = 0.7f) else HairlineBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) {
                                        Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary))
                                    } else {
                                        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade))
                                    },
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    activeLanguage = lang
                                    prefs.edit().putString("preferred_language", lang.key).apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Language: ${lang.label}", Toast.LENGTH_SHORT).show()
                                }
                                .testTag("language_chip_${lang.key}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                Text(
                                    text = lang.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) ObsidianDeep else PearlWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            SoftClayBentoCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onTestPrompt("Zoya, tomar developer ke?") }
            ) {
                Text("Creator Identity", style = MaterialTheme.typography.labelMedium, color = SkyGlowLight)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Built by Jaber Sir",
                    style = MaterialTheme.typography.titleLarge,
                    color = PearlWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tap to ask Zoya who developed her and hear her sweet words about Jaber Sir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
            }
        }

        item {
            SoftClayBentoCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onTestPrompt("Zoya, amar ajke khub mon kharap") }
            ) {
                Text("Emotional Context (${currentEmotion.label})", style = MaterialTheme.typography.labelMedium, color = RoseSilk)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (activePersonality == ZoyaPersonality.PROFESSIONAL) {
                        "Professional Mode Active (Fast & Clear)"
                    } else {
                        "Empathetic Dialogue Active"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = PearlWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "State: ${zoyaState.name} • Mic automatically mutes while Zoya speaks. Tap to test.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SoftClayPillButton(
                    label = "Personal",
                    icon = Icons.Rounded.Person,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenPersonal
                )
                SoftClayPillButton(
                    label = "Voice engine",
                    icon = Icons.Rounded.GraphicEq,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenVoiceEngine
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SoftClayPillButton(
                    label = "API Key",
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenApiKey
                )
                SoftClayPillButton(
                    label = "Check Updates",
                    icon = Icons.Rounded.SystemUpdate,
                    modifier = Modifier.weight(1f),
                    onClick = onCheckUpdates
                )
            }
        }
    }
}

@Composable
private fun ChatTabContent(
    currentState: ZoyaState,
    promptDraft: String,
    onPromptChange: (String) -> Unit,
    onSendPrompt: () -> Unit,
    onReconnect: () -> Unit
) {
    val liveSessionManager = ZoyaForegroundService.activeService?.liveSessionManager
    val messages = liveSessionManager?.messages?.collectAsState(initial = emptyList())?.value ?: emptyList()
    val listState = rememberLazyListState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Zoya Chat & Logs",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                Text(
                    text = "State: ${currentState.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SkyGlowLight
                )
            }
            SoftClayPillButton(
                label = "Reconnect",
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.width(136.dp),
                onClick = onReconnect
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SkyGlowLight.copy(alpha = 0.7f),
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No logs yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = PearlWhite
                    )
                    Text(
                        text = "Wake Zoya with the center mic button and start with \"Zoya\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { message ->
                    val isUser = message.startsWith("You:")
                    val isZoya = message.startsWith("Zoya:")
                    Surface(
                        color = when {
                            isUser -> SkyGlowPrimary.copy(alpha = 0.18f)
                            isZoya -> AuroraTeal.copy(alpha = 0.14f)
                            else -> ObsidianSurfaceVariant.copy(alpha = 0.78f)
                        },
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(
                            1.dp,
                            when {
                                isUser -> SkyGlowLight.copy(alpha = 0.35f)
                                isZoya -> AuroraTeal.copy(alpha = 0.30f)
                                else -> HairlineBorder
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PearlWhite.copy(alpha = 0.94f),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        PromptCapsuleBar(
            value = promptDraft,
            onValueChange = onPromptChange,
            onSend = onSendPrompt
        )
    }
}
