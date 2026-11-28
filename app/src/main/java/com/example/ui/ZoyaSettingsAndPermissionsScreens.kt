package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.ZoyaForegroundService
import com.example.accessibility.ZoyaAccessibilityService
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

private data class PermissionEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val isGranted: Boolean,
    val runtimePermission: String? = null,
    val onOpenSpecialSettings: (() -> Unit)? = null
)

internal fun isAccessibilityEnabled(context: Context): Boolean {
    if (ZoyaAccessibilityService.instance != null) return true
    return try {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        enabledServices.contains(context.packageName, ignoreCase = true)
    } catch (_: Exception) {
        false
    }
}

internal fun countGrantedPermissions(context: Context): Pair<Int, Int> {
    val runtimePerms = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val runtimeGranted = runtimePerms.count {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = if (ZoyaOverlayManager.canDrawOverlays(context)) 1 else 0
    val accessGranted = if (isAccessibilityEnabled(context)) 1 else 0
    val writeSettingsGranted = if (Settings.System.canWrite(context)) 1 else 0
    val total = runtimePerms.size + 3
    val granted = runtimeGranted + overlayGranted + accessGranted + writeSettingsGranted
    return granted to total
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZoyaSettingsScreen(
    floatingOrbEnabled: Boolean,
    hasOverlayPermission: Boolean,
    permissionsSummary: Pair<Int, Int>,
    onToggleFloatingOrb: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenAllPermissions: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }

    var selectedPersonality by remember {
        mutableStateOf(ZoyaPersonality.fromKey(prefs.getString("personality_mode", null)))
    }
    var selectedLanguage by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }
    val activeVoice = remember {
        prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
    }

    BackHandler(onBack = onBack)

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            SubScreenTopBar(
                title = "Settings",
                onBack = onBack,
                backTestTag = "settings_sub_back_button",
                trailingIcon = Icons.Rounded.Security,
                trailingDescription = "All Permissions",
                onTrailingClick = onOpenAllPermissions
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 0. All Permission (inside Settings)
                PersonalSectionCard(
                    icon = Icons.Rounded.Security,
                    title = "All Permission",
                    subtitle = "${permissionsSummary.first} / ${permissionsSummary.second} permissions granted"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (permissionsSummary.first == permissionsSummary.second) {
                                "Sob permissions ready ache"
                            } else {
                                "Mic, Overlay, Accessibility & more"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permissionsSummary.first == permissionsSummary.second) EmeraldGlow else SilverMuted
                        )
                        SelectableSoftChip(
                            label = if (permissionsSummary.first == permissionsSummary.second) "View All" else "Allow Now",
                            selected = permissionsSummary.first < permissionsSummary.second,
                            onClick = onOpenAllPermissions
                        )
                    }
                }

                // 1. Floating Siri Orb
                PersonalSectionCard(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Floating Siri Orb",
                    subtitle = if (hasOverlayPermission) {
                        "Zoya start thakle app theke ber hole orb bhashe"
                    } else {
                        "Overlay permission allow koro orb dekhanor jonno"
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when {
                                !hasOverlayPermission -> "Permission dorkar"
                                floatingOrbEnabled -> "Active when outside app"
                                else -> "Disabled"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (hasOverlayPermission && floatingOrbEnabled) EmeraldGlow else SilverMuted
                        )

                        if (!hasOverlayPermission) {
                            SelectableSoftChip(
                                label = "Allow karo",
                                selected = true,
                                onClick = onRequestOverlayPermission
                            )
                        } else {
                            Switch(
                                checked = floatingOrbEnabled,
                                onCheckedChange = onToggleFloatingOrb,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianDeep,
                                    checkedTrackColor = SkyGlowLight,
                                    uncheckedThumbColor = PearlWhite,
                                    uncheckedTrackColor = ObsidianElevated
                                ),
                                modifier = Modifier.testTag("settings_floating_orb_switch")
                            )
                        }
                    }
                }

                // 2. Personality
                PersonalSectionCard(
                    icon = Icons.Rounded.Psychology,
                    title = "Personality",
                    subtitle = "Zoya ka baat karne ka andaaz (${selectedPersonality.label})"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ZoyaPersonality.entries.forEach { mode ->
                            SelectableSoftChip(
                                label = mode.label,
                                selected = selectedPersonality == mode,
                                onClick = {
                                    selectedPersonality = mode
                                    prefs.edit().putString("personality_mode", mode.key).apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Personality: ${mode.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // 3. Language
                PersonalSectionCard(
                    icon = Icons.Rounded.Language,
                    title = "Language",
                    subtitle = "Zoya kis bhasha me baat karegi (${selectedLanguage.label})"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ZoyaLanguage.entries.forEach { lang ->
                            SelectableSoftChip(
                                label = lang.label,
                                selected = selectedLanguage == lang,
                                onClick = {
                                    selectedLanguage = lang
                                    prefs.edit().putString("preferred_language", lang.key).apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Language: ${lang.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // 4. Quick Links (Voice, Personal, Permissions, API Key, Update)
                PersonalSectionCard(
                    icon = Icons.Rounded.Tune,
                    title = "Quick controls",
                    subtitle = "Voice ($activeVoice), permissions & updates"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectableSoftChip(
                            label = "Voice engine",
                            selected = false,
                            onClick = onOpenVoiceEngine
                        )
                        SelectableSoftChip(
                            label = "Personal",
                            selected = false,
                            onClick = onOpenPersonal
                        )
                        SelectableSoftChip(
                            label = "All Permission",
                            selected = false,
                            onClick = onOpenAllPermissions
                        )
                        SelectableSoftChip(
                            label = "API Key",
                            selected = false,
                            onClick = onOpenApiKey
                        )
                        SelectableSoftChip(
                            label = "Upgrade (v${BuildConfig.VERSION_NAME})",
                            selected = false,
                            onClick = onOpenAppUpdate
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
fun AllPermissionsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
    }

    val entries = remember(refreshTick) {
        buildList {
            add(
                PermissionEntry(
                    id = "mic",
                    title = "Microphone",
                    subtitle = "Zoya ke saath live voice baat karne ke liye",
                    icon = Icons.Rounded.Mic,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.RECORD_AUDIO
                )
            )
            add(
                PermissionEntry(
                    id = "contacts",
                    title = "Contacts",
                    subtitle = "Naam bolkar call karne ke liye",
                    icon = Icons.Rounded.Contacts,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.READ_CONTACTS
                )
            )
            add(
                PermissionEntry(
                    id = "call",
                    title = "Phone Call",
                    subtitle = "Direct call lagane ke liye",
                    icon = Icons.Rounded.Call,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.CALL_PHONE
                )
            )
            add(
                PermissionEntry(
                    id = "camera",
                    title = "Camera & Torch",
                    subtitle = "Flashlight on/off aur camera control ke liye",
                    icon = Icons.Rounded.CameraAlt,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.CAMERA
                )
            )
            add(
                PermissionEntry(
                    id = "phone_state",
                    title = "Phone State",
                    subtitle = "Incoming/ongoing call status detect karne ke liye",
                    icon = Icons.Rounded.PhoneAndroid,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.READ_PHONE_STATE
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermissionEntry(
                        id = "notifications",
                        title = "Notifications",
                        subtitle = "Background assistant active status dikhane ke liye",
                        icon = Icons.Rounded.NotificationsActive,
                        isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                        runtimePermission = Manifest.permission.POST_NOTIFICATIONS
                    )
                )
            }
            add(
                PermissionEntry(
                    id = "overlay",
                    title = "Display Over Other Apps",
                    subtitle = "App se bahar Siri jaisa floating orb dikhane ke liye",
                    icon = Icons.Rounded.AutoAwesome,
                    isGranted = ZoyaOverlayManager.canDrawOverlays(context),
                    onOpenSpecialSettings = { ZoyaOverlayManager.openOverlayPermissionSettings(context) }
                )
            )
            add(
                PermissionEntry(
                    id = "accessibility",
                    title = "Accessibility Service",
                    subtitle = "WhatsApp aur apps me auto actions karne ke liye",
                    icon = Icons.Rounded.AccessibilityNew,
                    isGranted = isAccessibilityEnabled(context),
                    onOpenSpecialSettings = {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                )
            )
            add(
                PermissionEntry(
                    id = "write_settings",
                    title = "Modify System Settings",
                    subtitle = "Screen brightness control karne ke liye",
                    icon = Icons.Rounded.Settings,
                    isGranted = Settings.System.canWrite(context),
                    onOpenSpecialSettings = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                )
            )
        }
    }

    val grantedCount = entries.count { it.isGranted }
    val totalCount = entries.size
    val missingRuntimePerms = entries.filter { !it.isGranted && it.runtimePermission != null }
        .mapNotNull { it.runtimePermission }

    BackHandler(onBack = onBack)

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            SubScreenTopBar(
                title = "All Permission",
                onBack = onBack,
                backTestTag = "all_permissions_back_button",
                trailingIcon = Icons.Rounded.Security,
                trailingDescription = "Grant missing permissions",
                onTrailingClick = {
                    if (missingRuntimePerms.isNotEmpty()) {
                        runtimePermissionLauncher.launch(missingRuntimePerms.toTypedArray())
                    } else {
                        val nextSpecial = entries.firstOrNull { !it.isGranted && it.onOpenSpecialSettings != null }
                        if (nextSpecial != null) {
                            nextSpecial.onOpenSpecialSettings?.invoke()
                        } else {
                            Toast.makeText(context, "Sob permissions granted ache!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                RoundedCornerShape(24.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$grantedCount / $totalCount Granted",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (grantedCount == totalCount) EmeraldGlow else PearlWhite
                                )
                                Text(
                                    text = if (grantedCount == totalCount) {
                                        "Sob permission ready ache"
                                    } else {
                                        "Baki permission ek tap e allow koro"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverMuted
                                )
                            }

                            if (grantedCount < totalCount) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .shadow(8.dp, RoundedCornerShape(16.dp), ambientColor = SkyGlowPrimary, spotColor = SkyGlowPrimary)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary)),
                                            RoundedCornerShape(16.dp)
                                        )
                                        .clickable {
                                            if (missingRuntimePerms.isNotEmpty()) {
                                                runtimePermissionLauncher.launch(missingRuntimePerms.toTypedArray())
                                            } else {
                                                entries.firstOrNull { !it.isGranted }?.onOpenSpecialSettings?.invoke()
                                            }
                                        }
                                        .testTag("allow_all_permissions_button")
                                ) {
                                    Text(
                                        text = "Allow All",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = ObsidianDeep,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "All granted",
                                    tint = EmeraldGlow,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }

                items(entries, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                RoundedCornerShape(22.dp)
                            )
                            .clickable(enabled = !item.isGranted) {
                                if (item.runtimePermission != null) {
                                    runtimePermissionLauncher.launch(arrayOf(item.runtimePermission))
                                } else {
                                    item.onOpenSpecialSettings?.invoke()
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = if (item.isGranted) EmeraldGlow else SkyGlowLight,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = PearlWhite
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (item.isGranted) {
                                    EmeraldGlow.copy(alpha = 0.16f)
                                } else {
                                    SkyGlowPrimary.copy(alpha = 0.22f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (item.isGranted) EmeraldGlow.copy(alpha = 0.45f) else SkyGlowLight.copy(alpha = 0.55f)
                                )
                            ) {
                                Text(
                                    text = if (item.isGranted) "Granted" else "Allow",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (item.isGranted) EmeraldGlow else SkyGlowLight,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }
    }
}
