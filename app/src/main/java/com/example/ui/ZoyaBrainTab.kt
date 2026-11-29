package com.example.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.BrainSource
import com.example.brain.BrainUiState
import com.example.brain.ZoyaBrainRepository
import com.example.brain.ZoyaBrainViewModel
import com.example.supabase.SupabaseAuthManager
import com.example.supabase.SupabaseConfig
import com.example.supabase.SupabaseSession
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlinx.coroutines.launch

private enum class BrainFilter(val label: String) {
    ALL("Sob"),
    LIKE("Posondo"),
    DISLIKE("Oposondo"),
    MEMORY("Memory")
}

@Composable
fun ZoyaBrainTabContent(
    currentSession: SupabaseSession?,
    onRefreshLiveBrain: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSupabaseConfigured = remember { SupabaseConfig.isConfigured() }

    val viewModel: ZoyaBrainViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                ZoyaBrainViewModel(ZoyaBrainRepository(app))
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()

    var selectedCategory by remember { mutableStateOf(BrainCategory.LIKE) }
    var draftText by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(BrainFilter.ALL) }
    var showAccountDialog by remember { mutableStateOf(false) }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearFeedback()
        }
    }

    val allMemories = (uiState as? BrainUiState.Success)?.memories ?: emptyList()
    val likeCount = allMemories.count { it.resolvedCategory() == BrainCategory.LIKE }
    val dislikeCount = allMemories.count { it.resolvedCategory() == BrainCategory.DISLIKE }
    val memoryCount = allMemories.count { it.resolvedCategory() == BrainCategory.MEMORY }

    val filteredMemories = remember(allMemories, activeFilter) {
        when (activeFilter) {
            BrainFilter.ALL -> allMemories
            BrainFilter.LIKE -> allMemories.filter { it.resolvedCategory() == BrainCategory.LIKE }
            BrainFilter.DISLIKE -> allMemories.filter { it.resolvedCategory() == BrainCategory.DISLIKE }
            BrainFilter.MEMORY -> allMemories.filter { it.resolvedCategory() == BrainCategory.MEMORY }
        }
    }

    val signedInEmail = currentSession?.takeIf { !it.isAnonymous }?.email

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zoya Brain",
                        style = MaterialTheme.typography.displayMedium,
                        color = PearlWhite
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isSupabaseConfigured) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            contentDescription = "Supabase Sync Status",
                            tint = if (isSupabaseConfigured) EmeraldGlow else AmberWarm,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = when {
                                !isSupabaseConfigured -> "Supabase Setup Pending"
                                signedInEmail != null -> signedInEmail
                                else -> "Supabase Synced"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSupabaseConfigured) SkyGlowLight else AmberWarm,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { viewModel.refresh() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("brain_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Zoya Brain",
                            tint = SilverMuted
                        )
                    }

                    if (signedInEmail != null) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    SupabaseAuthManager.signOut(context)
                                    viewModel.refresh()
                                    Toast.makeText(context, "Signed out", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("brain_signout_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = "Sign out",
                                tint = SilverMuted
                            )
                        }
                    } else if (isSupabaseConfigured) {
                        IconButton(
                            onClick = { showAccountDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("brain_account_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = "Optional Email Sync",
                                tint = SkyGlowLight
                            )
                        }
                    }
                }
            }
        }

        if (!isSupabaseConfigured) {
            item {
                SoftClayBentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Supabase Connect Koro",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmberWarm,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "AI Studio-r Secrets panel-e SUPABASE_URL ar SUPABASE_ANON_KEY add kore Supabase SQL Editor-e supabase_schema.sql run korlei Zoya Brain auto-sync hobe (kono sign-in lagbe na).",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }
            }
        }

        item {
            SoftClayBentoCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Zoya ke bole daw / add koro",
                    style = MaterialTheme.typography.labelMedium,
                    color = SkyGlowLight
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tomar posondo, oposondo ba memory save koro. Kotha bolar somoy-o Zoya nije theke Supabase-e mone rakhbe!",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrainCategory.entries.forEach { cat ->
                        val isSelected = selectedCategory == cat
                        val accent = when (cat) {
                            BrainCategory.LIKE -> EmeraldGlow
                            BrainCategory.DISLIKE -> RoseSilk
                            BrainCategory.MEMORY -> SkyGlowPrimary
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) accent.copy(alpha = 0.8f) else HairlineBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) {
                                        Brush.verticalGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.55f)))
                                    } else {
                                        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade))
                                    },
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { selectedCategory = cat }
                                .testTag("brain_category_${cat.wireValue}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                            ) {
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) ObsidianDeep else PearlWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianSurfaceVariant.copy(alpha = 0.9f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (draftText.isEmpty()) {
                            Text(
                                text = when (selectedCategory) {
                                    BrainCategory.LIKE -> "Ki posondo? (e.g. Kacchi Biriyani, Soft music)"
                                    BrainCategory.DISLIKE -> "Ki oposondo? (e.g. Loud alarm, Gorom)"
                                    BrainCategory.MEMORY -> "Kono memory/info (e.g. Coffee without sugar)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = draftText,
                            onValueChange = { next ->
                                if (next.length <= ZoyaBrainRepository.MAX_CONTENT_LENGTH) {
                                    draftText = next
                                }
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = PearlWhite),
                            cursorBrush = SolidColor(SkyGlowLight),
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("brain_input_field")
                        )
                    }

                    Surface(
                        color = if (isSaving || !isSupabaseConfigured) SkyGlowPrimary.copy(alpha = 0.45f) else SkyGlowPrimary,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isSaving && isSupabaseConfigured) {
                                viewModel.addMemory(selectedCategory, draftText) {
                                    draftText = ""
                                    onRefreshLiveBrain()
                                }
                            }
                            .testTag("brain_save_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = ObsidianDeep,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Save to Zoya Brain",
                                    tint = ObsidianDeep
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BrainFilterChip(
                    label = "Sob (${allMemories.size})",
                    selected = activeFilter == BrainFilter.ALL,
                    accent = SkyGlowLight,
                    modifier = Modifier.weight(1f),
                    onClick = { activeFilter = BrainFilter.ALL }
                )
                BrainFilterChip(
                    label = "Posondo ($likeCount)",
                    selected = activeFilter == BrainFilter.LIKE,
                    accent = EmeraldGlow,
                    modifier = Modifier.weight(1f),
                    onClick = { activeFilter = BrainFilter.LIKE }
                )
                BrainFilterChip(
                    label = "Oposondo ($dislikeCount)",
                    selected = activeFilter == BrainFilter.DISLIKE,
                    accent = RoseSilk,
                    modifier = Modifier.weight(1f),
                    onClick = { activeFilter = BrainFilter.DISLIKE }
                )
                BrainFilterChip(
                    label = "Note ($memoryCount)",
                    selected = activeFilter == BrainFilter.MEMORY,
                    accent = AuroraTeal,
                    modifier = Modifier.weight(1f),
                    onClick = { activeFilter = BrainFilter.MEMORY }
                )
            }
        }

        when (val state = uiState) {
            is BrainUiState.Loading -> {
                item {
                    SoftClayBentoCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = SkyGlowLight,
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Supabase theke Zoya-r Brain load hocche...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted
                            )
                        }
                    }
                }
            }

            is BrainUiState.Error -> {
                item {
                    SoftClayBentoCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sync Notice",
                            style = MaterialTheme.typography.titleMedium,
                            color = CrimsonSoft
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SilverMuted
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.refresh() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyGlowPrimary,
                                    contentColor = ObsidianDeep
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("brain_retry_button")
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold)
                            }
                            if (isSupabaseConfigured) {
                                TextButton(
                                    onClick = { showAccountDialog = true },
                                    modifier = Modifier.testTag("brain_email_sync_button")
                                ) {
                                    Text("Email Login", color = SkyGlowLight)
                                }
                            }
                        }
                    }
                }
            }

            is BrainUiState.Success -> {
                if (filteredMemories.isEmpty()) {
                    item {
                        SoftClayBentoCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = SkyGlowLight.copy(alpha = 0.8f),
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Ekhono kono yaad nei",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PearlWhite
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Upor theke Posondo / Oposondo add koro, ba Zoya ke mukhe bolo — se nijei Supabase-e mone rakhbe.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverMuted
                                )
                            }
                        }
                    }
                } else {
                    items(filteredMemories, key = { it.id.ifEmpty { it.content + it.category } }) { memory ->
                        BrainMemoryCard(
                            memory = memory,
                            onDelete = {
                                viewModel.deleteMemory(memory) {
                                    onRefreshLiveBrain()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showAccountDialog) {
        SupabaseEmailAuthDialog(
            title = "Optional Email Sync",
            subtitle = "Onno phone-eo tomar Zoya Brain sync korte chaile Email diye sign in / sign up koro.",
            onDismiss = { showAccountDialog = false },
            onAuthSuccess = {
                showAccountDialog = false
                viewModel.refresh()
                onRefreshLiveBrain()
                Toast.makeText(context, "Supabase account connected!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
internal fun SupabaseEmailAuthDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUpMode by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        containerColor = ObsidianElevated,
        titleContentColor = PearlWhite,
        textContentColor = SilverMuted,
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = if (isSignUpMode) "Create Account" else title,
                style = MaterialTheme.typography.headlineSmall,
                color = PearlWhite,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    placeholder = { Text("freefirejaber076@gmail.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = PearlWhite,
                        unfocusedTextColor = PearlWhite,
                        focusedBorderColor = SkyGlowLight,
                        unfocusedBorderColor = HairlineBorder,
                        focusedLabelColor = SkyGlowLight,
                        unfocusedLabelColor = SilverMuted
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supabase_email_input")
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = PearlWhite,
                        unfocusedTextColor = PearlWhite,
                        focusedBorderColor = SkyGlowLight,
                        unfocusedBorderColor = HairlineBorder,
                        focusedLabelColor = SkyGlowLight,
                        unfocusedLabelColor = SilverMuted
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supabase_password_input")
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonSoft
                    )
                }

                Text(
                    text = if (isSignUpMode) "Already have an account? Sign In" else "First time? Create Supabase account",
                    style = MaterialTheme.typography.labelMedium,
                    color = SkyGlowLight,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !isSubmitting) {
                            isSignUpMode = !isSignUpMode
                            errorMessage = null
                        }
                        .padding(vertical = 4.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = {
                    isSubmitting = true
                    errorMessage = null
                    scope.launch {
                        val res = if (isSignUpMode) {
                            SupabaseAuthManager.signUpWithEmail(context, email, password)
                        } else {
                            SupabaseAuthManager.signInWithEmail(context, email, password)
                        }
                        isSubmitting = false
                        res.fold(
                            onSuccess = { onAuthSuccess() },
                            onFailure = { err -> errorMessage = err.message ?: "Authentication failed" }
                        )
                    }
                },
                modifier = Modifier.testTag("supabase_auth_submit_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = SkyGlowLight
                    )
                } else {
                    Text(
                        text = if (isSignUpMode) "Sign Up" else "Sign In",
                        color = EmeraldGlow,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = onDismiss
            ) {
                Text("Cancel", color = SilverMuted)
            }
        }
    )
}

@Composable
private fun BrainFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else ObsidianElevated,
        border = BorderStroke(
            1.dp,
            if (selected) accent.copy(alpha = 0.8f) else HairlineBorder
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) PearlWhite else SilverMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BrainMemoryCard(
    memory: BrainMemory,
    onDelete: () -> Unit
) {
    val category = memory.resolvedCategory()
    val source = memory.resolvedSource()
    val (accent, categoryIcon) = when (category) {
        BrainCategory.LIKE -> EmeraldGlow to Icons.Rounded.Favorite
        BrainCategory.DISLIKE -> RoseSilk to Icons.Rounded.ThumbDown
        BrainCategory.MEMORY -> SkyGlowLight to Icons.Rounded.Psychology
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(22.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = CircleShape
            ) {
                Icon(
                    imageVector = categoryIcon,
                    contentDescription = category.badgeLabel,
                    tint = accent,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = category.badgeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = accent
                    )
                    if (source == BrainSource.VOICE) {
                        Surface(
                            color = SkyGlowPrimary.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = SkyGlowLight,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Voice",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SkyGlowLight
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = memory.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = PearlWhite
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("brain_delete_${memory.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete memory",
                    tint = SilverMuted
                )
            }
        }
    }
}
