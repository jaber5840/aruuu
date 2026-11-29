package com.example.ui

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notifications.AnnouncementCategory
import com.example.notifications.ZoyaAnnouncement
import com.example.notifications.ZoyaNotificationHelper
import com.example.notifications.ZoyaNotificationRepository
import com.example.supabase.SupabaseAuthManager
import com.example.supabase.SupabaseConfig
import com.example.supabase.SupabaseSession
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlinx.coroutines.launch

@Composable
fun ZoyaNotificationsScreen(
    currentSession: SupabaseSession?,
    announcements: List<ZoyaAnnouncement>,
    isLoadingAnnouncements: Boolean,
    announcementsError: String?,
    isZoyaRunning: Boolean,
    isZoyaPaused: Boolean,
    onRefreshAnnouncements: () -> Unit = {},
    onToggleBackgroundZoya: (Boolean) -> Unit,
    onMarkAllSeen: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { ZoyaNotificationRepository(context) }
    val isSupabaseConfigured = remember { SupabaseConfig.isConfigured() }

    var updatesEnabled by remember {
        mutableStateOf(ZoyaNotificationHelper.isUpdateNotificationsEnabled(context))
    }
    var hasPostPermission by remember {
        mutableStateOf(ZoyaNotificationHelper.canPostSystemNotifications(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostPermission = granted
        if (granted) {
            updatesEnabled = true
            ZoyaNotificationHelper.setUpdateNotificationsEnabled(context, true)
            Toast.makeText(context, "Update notifications ON", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Notification permission allow koro", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(announcements.firstOrNull()?.id) {
        if (announcements.isNotEmpty()) {
            onMarkAllSeen()
        }
    }

    val isAdmin = currentSession != null &&
        !currentSession.isAnonymous &&
        ZoyaNotificationRepository.isAdminEmail(currentSession.email)

    var titleDraft by remember { mutableStateOf("") }
    var messageDraft by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(AnnouncementCategory.UPDATE) }
    var isSending by remember { mutableStateOf(false) }
    var showAdminLoginDialog by remember { mutableStateOf(false) }

    val zoyaActiveInBg = isZoyaRunning && !isZoyaPaused

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianDeep, Color(0xFF0A1020), ObsidianDeep)
                )
            )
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
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("notifications_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = PearlWhite
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Notifications & Updates",
                        style = MaterialTheme.typography.titleLarge,
                        color = PearlWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isAdmin) "Admin Broadcast Mode • ${currentSession?.email}" else "Zoya updates & background controls",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isAdmin) EmeraldGlow else SilverMuted
                    )
                }

                // Refresh & Admin buttons
                if (isSupabaseConfigured) {
                    Surface(
                        color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        IconButton(
                            onClick = onRefreshAnnouncements,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("notifications_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh updates",
                                tint = PearlWhite
                            )
                        }
                    }

                    Surface(
                        color = if (isAdmin) EmeraldGlow.copy(alpha = 0.16f) else ObsidianSurfaceVariant.copy(alpha = 0.85f),
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            if (isAdmin) EmeraldGlow.copy(alpha = 0.55f) else HairlineBorder
                        )
                    ) {
                        IconButton(
                            onClick = {
                                if (isAdmin) {
                                    scope.launch {
                                        SupabaseAuthManager.signOut(context)
                                        Toast.makeText(context, "Admin signed out", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    showAdminLoginDialog = true
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("notifications_admin_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isAdmin) Icons.AutoMirrored.Rounded.Logout else Icons.Rounded.AdminPanelSettings,
                                contentDescription = if (isAdmin) "Admin sign out" else "Admin broadcast login",
                                tint = if (isAdmin) EmeraldGlow else SilverMuted
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Background Zoya & Update Notification Controls Card
                item(key = "controls_card") {
                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(SkyGlowPrimary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (updatesEnabled && hasPostPermission) {
                                                Icons.Rounded.NotificationsActive
                                            } else {
                                                Icons.Rounded.NotificationsOff
                                            },
                                            contentDescription = "Update notifications",
                                            tint = if (updatesEnabled && hasPostPermission) SkyGlowLight else SilverMuted
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Update Notifications",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Jaber Sir-er sob new update phone-e notification hishabe pabe",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = updatesEnabled && hasPostPermission,
                                    onCheckedChange = { checked ->
                                        if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostPermission) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            updatesEnabled = checked
                                            ZoyaNotificationHelper.setUpdateNotificationsEnabled(context, checked)
                                        }
                                    },
                                    modifier = Modifier.testTag("updates_notification_switch"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = PearlWhite,
                                        checkedTrackColor = SkyGlowPrimary
                                    )
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(HairlineBorder)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (zoyaActiveInBg) EmeraldGlow.copy(alpha = 0.16f)
                                                else ObsidianSurfaceVariant
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Zoya background state",
                                            tint = if (zoyaActiveInBg) EmeraldGlow else SilverMuted
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = if (zoyaActiveInBg) "Zoya Background: ON" else "Zoya Background: OFF",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (zoyaActiveInBg) EmeraldGlow else PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Background-e thaka obosthay phone-er notification bar thekei Zoya ON/OFF kora jabe",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = zoyaActiveInBg,
                                    onCheckedChange = { next -> onToggleBackgroundZoya(next) },
                                    modifier = Modifier.testTag("background_zoya_switch"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = PearlWhite,
                                        checkedTrackColor = EmeraldGlow
                                    )
                                )
                            }
                        }
                    }
                }

                if (!isSupabaseConfigured) {
                    item(key = "supabase_setup_notice") {
                        Surface(
                            color = ObsidianElevated.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Supabase Setup Pending",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AmberWarm,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "AI Studio Secrets panel-e SUPABASE_URL ar SUPABASE_ANON_KEY add korlei sob user-der kache live update notifications jabe (sign-in charai).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }
                        }
                    }
                }

                // 2. Admin Broadcast Composer (visible ONLY when Admin is signed in via top-right shield button)
                if (isAdmin) {
                    item(key = "admin_broadcast_card") {
                        Surface(
                            color = ObsidianElevated.copy(alpha = 0.95f),
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.48f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = "Admin broadcast",
                                        tint = EmeraldGlow,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Send Update to All Users",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PearlWhite,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Text(
                                    text = "Ekhan theke ja pathabe, Zoya download kora sobar mobile-e notification chole jabe.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AnnouncementCategory.entries.forEach { cat ->
                                        val isSelected = selectedCategory == cat
                                        val chipColor = when (cat) {
                                            AnnouncementCategory.UPDATE -> SkyGlowLight
                                            AnnouncementCategory.ANNOUNCEMENT -> EmeraldGlow
                                            AnnouncementCategory.ALERT -> AmberWarm
                                        }
                                        Surface(
                                            color = if (isSelected) chipColor.copy(alpha = 0.22f) else ObsidianSurface,
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isSelected) chipColor else HairlineBorder
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { selectedCategory = cat }
                                                .testTag("broadcast_category_${cat.wireValue.lowercase()}")
                                        ) {
                                            Text(
                                                text = cat.badgeLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isSelected) chipColor else SilverMuted,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = titleDraft,
                                    onValueChange = {
                                        if (it.length <= ZoyaNotificationRepository.MAX_TITLE_LENGTH) {
                                            titleDraft = it
                                        }
                                    },
                                    label = { Text("Update Title") },
                                    placeholder = { Text("e.g. Zoya v1.8 New Update!") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = PearlWhite,
                                        unfocusedTextColor = PearlWhite,
                                        focusedBorderColor = EmeraldGlow,
                                        unfocusedBorderColor = HairlineBorder,
                                        focusedLabelColor = EmeraldGlow,
                                        unfocusedLabelColor = SilverMuted
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("broadcast_title_input")
                                )

                                OutlinedTextField(
                                    value = messageDraft,
                                    onValueChange = {
                                        if (it.length <= ZoyaNotificationRepository.MAX_MESSAGE_LENGTH) {
                                            messageDraft = it
                                        }
                                    },
                                    label = { Text("Message (${messageDraft.length}/${ZoyaNotificationRepository.MAX_MESSAGE_LENGTH})") },
                                    placeholder = { Text("Sob user-der jonno update details likho...") },
                                    minLines = 3,
                                    maxLines = 5,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = PearlWhite,
                                        unfocusedTextColor = PearlWhite,
                                        focusedBorderColor = EmeraldGlow,
                                        unfocusedBorderColor = HairlineBorder,
                                        focusedLabelColor = EmeraldGlow,
                                        unfocusedLabelColor = SilverMuted
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("broadcast_message_input")
                                )

                                Button(
                                    onClick = {
                                        val cleanTitle = titleDraft.trim()
                                        val cleanMsg = messageDraft.trim()
                                        if (cleanTitle.isEmpty() || cleanMsg.isEmpty()) {
                                            Toast.makeText(context, "Title ar message duitai likho", Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }
                                        isSending = true
                                        scope.launch {
                                            val result = repository.publishAnnouncement(
                                                title = cleanTitle,
                                                message = cleanMsg,
                                                category = selectedCategory
                                            )
                                            isSending = false
                                            if (result.isSuccess) {
                                                titleDraft = ""
                                                messageDraft = ""
                                                Toast.makeText(
                                                    context,
                                                    "Sob user-der kache update pathano hoyeche!",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    result.exceptionOrNull()?.message ?: "Send korte parini",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    },
                                    enabled = !isSending && titleDraft.isNotBlank() && messageDraft.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = EmeraldGlow,
                                        contentColor = ObsidianDeep
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("send_broadcast_button")
                                ) {
                                    if (isSending) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = ObsidianDeep
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Send to All Users",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Recent Updates Header
                item(key = "updates_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Recent Updates",
                            style = MaterialTheme.typography.titleMedium,
                            color = PearlWhite,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${announcements.size} notice${if (announcements.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverMuted
                        )
                    }
                }

                if (announcementsError != null) {
                    item(key = "announcements_error") {
                        Surface(
                            color = CrimsonSoft.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, CrimsonSoft.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = announcementsError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonSoft
                                )
                                Button(
                                    onClick = onRefreshAnnouncements,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SkyGlowPrimary,
                                        contentColor = ObsidianDeep
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("notifications_retry_button")
                                ) {
                                    Text("Retry", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (isLoadingAnnouncements) {
                    item(key = "loading_state") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = SkyGlowLight)
                        }
                    }
                } else if (announcements.isEmpty()) {
                    item(key = "empty_state") {
                        Surface(
                            color = ObsidianSurface.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp, horizontal = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = "No announcements yet",
                                    tint = SkyGlowLight.copy(alpha = 0.75f),
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Ekhono kono update notice nei",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = PearlWhite
                                )
                                Text(
                                    text = "Jaber Sir notun update pathale ekhane o tomar phone-er notification bar-e dekhte pabe.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }
                        }
                    }
                } else {
                    items(announcements, key = { it.id.ifBlank { it.title + it.createdAt } }) { item ->
                        AnnouncementCard(
                            item = item,
                            canDelete = isAdmin,
                            onDelete = {
                                scope.launch {
                                    val res = repository.deleteAnnouncement(item.id)
                                    if (res.isFailure) {
                                        Toast.makeText(
                                            context,
                                            res.exceptionOrNull()?.message ?: "Delete failed",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showAdminLoginDialog) {
        SupabaseEmailAuthDialog(
            title = "Admin Broadcast Login",
            subtitle = "Update pathanor jonno Admin email (jabervai1013@gmail.com / freefirejaber076@gmail.com) diye Supabase-e login koro.",
            onDismiss = { showAdminLoginDialog = false },
            onAuthSuccess = {
                showAdminLoginDialog = false
                ZoyaNotificationHelper.scheduleBackgroundAnnouncementSync(context)
                ZoyaNotificationRepository.notifyChanged()
                Toast.makeText(context, "Admin mode ready!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun AnnouncementCard(
    item: ZoyaAnnouncement,
    canDelete: Boolean,
    onDelete: () -> Unit
) {
    val category = item.resolvedCategory()
    val accentColor = when (category) {
        AnnouncementCategory.UPDATE -> SkyGlowLight
        AnnouncementCategory.ANNOUNCEMENT -> EmeraldGlow
        AnnouncementCategory.ALERT -> AmberWarm
    }
    val dateLabel = remember(item.createdAt) { item.formattedDateLabel() }

    Surface(
        color = ObsidianSurface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = accentColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = category.badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverMuted
                    )
                }

                if (canDelete && item.id.isNotBlank()) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_announcement_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete update",
                            tint = CrimsonSoft
                        )
                    }
                }
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = PearlWhite,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = item.message,
                style = MaterialTheme.typography.bodyMedium,
                color = PearlWhite.copy(alpha = 0.86f)
            )
        }
    }
}
