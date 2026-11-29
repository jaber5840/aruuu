package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ZoyaForegroundService
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaVoiceOption
import com.example.live.ZoyaVoices
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlinx.coroutines.launch

@Composable
fun VoiceEngineScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    var selectedVoice by remember {
        mutableStateOf(prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede")
    }
    var previewingVoice by remember { mutableStateOf<String?>(null) }

    BackHandler {
        VoicePreviewPlayer.stopPreview()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            VoicePreviewPlayer.stopPreview()
        }
    }

    fun triggerPreview(voiceName: String) {
        if (previewingVoice == voiceName) {
            VoicePreviewPlayer.stopPreview()
            previewingVoice = null
            return
        }
        VoicePreviewPlayer.previewVoice(
            context = context,
            voiceName = voiceName,
            onStarted = { previewingVoice = voiceName },
            onFinished = {
                if (previewingVoice == voiceName) {
                    previewingVoice = null
                }
            },
            onError = { msg ->
                if (previewingVoice == voiceName) {
                    previewingVoice = null
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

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
                title = "Voice engine",
                onBack = {
                    VoicePreviewPlayer.stopPreview()
                    onBack()
                },
                backTestTag = "voice_back_button",
                trailingIcon = if (previewingVoice != null) Icons.Rounded.Stop else Icons.Rounded.GraphicEq,
                trailingDescription = if (previewingVoice != null) "Stop preview" else "Test selected voice",
                onTrailingClick = {
                    if (previewingVoice != null) {
                        VoicePreviewPlayer.stopPreview()
                        previewingVoice = null
                    } else {
                        triggerPreview(selectedVoice)
                    }
                }
            )

            // Outer rounded midnight-indigo container matching Screenshot 1
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.Transparent,
                border = BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.04f))
                    )
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(listOf(CardTopHighlight.copy(alpha = 0.92f), DockSurface)),
                        RoundedCornerShape(28.dp)
                    )
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 14.dp,
                            bottom = 78.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(ZoyaVoices.all, key = { it.voiceName }) { voice ->
                            VoiceOptionRow(
                                voice = voice,
                                selected = selectedVoice == voice.voiceName,
                                isPreviewing = previewingVoice == voice.voiceName,
                                onSelect = {
                                    selectedVoice = voice.voiceName
                                    prefs.edit().putString("voice_name", voice.voiceName).apply()
                                },
                                onTogglePreview = { triggerPreview(voice.voiceName) }
                            )
                        }
                    }

                    // Bottom soft-clay status pill matching Screenshot 1
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                            )
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            .shadow(10.dp, RoundedCornerShape(50))
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade)),
                                RoundedCornerShape(50)
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(listOf(EmeraldGlow, Color(0xFF10B981)))
                                    )
                            )
                            Text(
                                text = "Agli baar Zoya start hone pe lagega.",
                                style = MaterialTheme.typography.labelLarge,
                                color = PearlWhite
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceOptionRow(
    voice: ZoyaVoiceOption,
    selected: Boolean,
    isPreviewing: Boolean,
    onSelect: () -> Unit,
    onTogglePreview: () -> Unit
) {
    val borderBrush = if (selected) {
        Brush.horizontalGradient(listOf(SkyGlowLight.copy(alpha = 0.78f), SkyGlowPrimary.copy(alpha = 0.55f)))
    } else {
        Brush.verticalGradient(listOf(PearlWhite.copy(alpha = 0.09f), PearlWhite.copy(alpha = 0.03f)))
    }
    val rowBackground = if (selected) {
        Brush.verticalGradient(listOf(SkyGlowPrimary.copy(alpha = 0.18f), ObsidianSurfaceVariant.copy(alpha = 0.85f)))
    } else {
        Brush.verticalGradient(listOf(ObsidianSurface.copy(alpha = 0.78f), ObsidianDeep.copy(alpha = 0.72f)))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderBrush),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground, RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .testTag("voice_option_${voice.voiceName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = voice.label,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = voice.voiceName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted,
                    maxLines = 1
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianElevated.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f))
                ) {
                    IconButton(
                        onClick = onTogglePreview,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPreviewing) "Stop preview" else "Play ${voice.label}",
                            tint = SkyGlowLight,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected voice",
                        tint = SkyGlowLight,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalSettingsScreen(
    initialApiKey: String,
    onApiKeySaved: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var userName by remember { mutableStateOf(prefs.getString("user_name", "") ?: "") }
    var userGender by remember {
        mutableStateOf(prefs.getString("user_gender", "Ladka")?.ifBlank { "Ladka" } ?: "Ladka")
    }
    var selectedPersonality by remember {
        mutableStateOf(ZoyaPersonality.fromKey(prefs.getString("personality_mode", null)))
    }
    var selectedLanguage by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }
    var userPhone by remember { mutableStateOf(prefs.getString("user_phone", "") ?: "") }
    var preferredMusicApp by remember {
        mutableStateOf(prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music")
    }
    var favoriteSong by remember { mutableStateOf(prefs.getString("favorite_song", "") ?: "") }
    var apiKeyInput by remember { mutableStateOf(initialApiKey) }
    var hideKey by remember { mutableStateOf(true) }
    var showStepByStep by remember { mutableStateOf(false) }
    var isTestingKey by remember { mutableStateOf(false) }
    var keyTestMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun saveAllPreferences(showToast: Boolean = true) {
        val cleanedKey = apiKeyInput.trim()
        prefs.edit()
            .putString("user_name", userName.trim())
            .putString("user_gender", userGender)
            .putString("personality_mode", selectedPersonality.key)
            .putString("preferred_language", selectedLanguage.key)
            .putString("user_phone", userPhone.trim())
            .putString("preferred_music_app", preferredMusicApp)
            .putString("favorite_song", favoriteSong.trim())
            .putString("api_key", cleanedKey)
            .apply()
        onApiKeySaved(cleanedKey)
        if (showToast) {
            Toast.makeText(context, "Personal settings save ho gayi!", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler {
        saveAllPreferences(showToast = false)
        onBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            SubScreenTopBar(
                title = "Personal",
                onBack = {
                    saveAllPreferences(showToast = false)
                    onBack()
                },
                backTestTag = "personal_back_button",
                trailingIcon = Icons.Rounded.Check,
                trailingDescription = "Save personal settings",
                onTrailingClick = { saveAllPreferences(showToast = true) }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Card 1: Tumhara naam
                PersonalSectionCard(
                    icon = Icons.Rounded.Person,
                    title = "Tumhara naam",
                    subtitle = "Zoya tumhe kya bulaye (khaali = \"dost\")"
                ) {
                    RecessedInputBox(
                        value = userName,
                        onValueChange = {
                            userName = it
                            prefs.edit().putString("user_name", it.trim()).apply()
                        },
                        placeholder = "dost"
                    )
                }

                // Card 2: Tum ho
                PersonalSectionCard(
                    icon = Icons.Rounded.Person,
                    title = "Tum ho",
                    subtitle = "Taaki Zoya tumhare liye sahi shabd bole"
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("Ladka", "Ladki").forEach { option ->
                            SelectableSoftChip(
                                label = option,
                                selected = userGender == option,
                                onClick = {
                                    userGender = option
                                    prefs.edit().putString("user_gender", option).apply()
                                }
                            )
                        }
                    }
                }

                // Card 2B: Personality
                PersonalSectionCard(
                    icon = Icons.Rounded.Psychology,
                    title = "Personality",
                    subtitle = selectedPersonality.description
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

                // Card 2C: Language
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

                // Card 3: Phone number
                PersonalSectionCard(
                    icon = Icons.Rounded.Call,
                    title = "Phone number",
                    subtitle = "Optional — emergency ya quick contact preference ke liye"
                ) {
                    RecessedInputBox(
                        value = userPhone,
                        onValueChange = {
                            userPhone = it
                            prefs.edit().putString("user_phone", it.trim()).apply()
                        },
                        placeholder = "jaise +91 98765 43210",
                        keyboardType = KeyboardType.Phone
                    )
                }

                // Card 4: Music
                PersonalSectionCard(
                    icon = Icons.Rounded.MusicNote,
                    title = "Music",
                    subtitle = "Default app aur ek gaana jo wo bajayegi"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Isme bajao",
                            style = MaterialTheme.typography.labelLarge,
                            color = SilverMuted
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("YT Music", "Spotify", "YouTube").forEach { app ->
                                SelectableSoftChip(
                                    label = app,
                                    selected = preferredMusicApp == app,
                                    onClick = {
                                        preferredMusicApp = app
                                        prefs.edit().putString("preferred_music_app", app).apply()
                                    }
                                )
                            }
                        }

                        Text(
                            text = "Favourite gaana",
                            style = MaterialTheme.typography.labelLarge,
                            color = SilverMuted
                        )
                        RecessedInputBox(
                            value = favoriteSong,
                            onValueChange = {
                                favoriteSong = it
                                prefs.edit().putString("favorite_song", it.trim()).apply()
                            },
                            placeholder = "jaise 'Kesariya'"
                        )
                    }
                }

                // Card 5: Gemini API key
                PersonalSectionCard(
                    icon = Icons.Rounded.Lock,
                    title = "Gemini API key",
                    subtitle = "Zoya ki awaaz aur dimaag isi se chalte hain"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Info bubble with green dot matching Screenshot 2
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.65f), DockSurface)),
                                    RoundedCornerShape(18.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldGlow)
                                )
                                Text(
                                    text = "Apni 'AQ...' Gemini API key yahan paste karo. Zoya sirf 'AQ.' key se chalegi.",
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp),
                                    color = PearlWhite.copy(alpha = 0.92f)
                                )
                            }
                        }

                        Text(
                            text = "AQ. key lo",
                            style = MaterialTheme.typography.labelLarge,
                            color = SkyGlowLight,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://aistudio.google.com/app/apikey")
                                    )
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                }
                                .padding(vertical = 2.dp)
                        )

                        Text(
                            text = if (showStepByStep) "Step by step chhupao" else "Step by step dikhao",
                            style = MaterialTheme.typography.labelLarge,
                            color = SkyGlowLight,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { showStepByStep = !showStepByStep }
                                .padding(vertical = 2.dp)
                        )

                        AnimatedVisibility(visible = showStepByStep) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianDeep.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "1. 'AQ. key lo' par tap karke API key page kholo.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted
                                    )
                                    Text(
                                        text = "2. Google account se sign in karke 'Create API key' dabao (ye 'AQ.' se shuru hogi).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted
                                    )
                                    Text(
                                        text = "3. 'AQ...' key copy karke niche paste karo aur 'Save karo' dabao.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted
                                    )
                                }
                            }
                        }

                        RecessedInputBox(
                            value = apiKeyInput,
                            onValueChange = {
                                apiKeyInput = it
                                keyTestMessage = null
                            },
                            placeholder = "AQ....",
                            visualTransformation = if (hideKey) PasswordVisualTransformation() else VisualTransformation.None,
                            trailingIcon = {
                                IconButton(
                                    onClick = { hideKey = !hideKey },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hideKey) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = if (hideKey) "Show API key" else "Hide API key",
                                        tint = SilverMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )

                        if (keyTestMessage != null) {
                            val (ok, msg) = keyTestMessage!!
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (ok) EmeraldGlow else CrimsonSoft
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Primary Glowing Save Pill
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
                                        val cleaned = VoicePreviewPlayer.sanitizeApiKey(apiKeyInput)
                                        if (cleaned.isNotEmpty() && !VoicePreviewPlayer.isVertexExpressKey(cleaned)) {
                                            keyTestMessage = false to "Sirf 'AQ.' key chalega — 'AQ...' key paste karo."
                                            Toast.makeText(context, "Sirf 'AQ.' key paste karo", Toast.LENGTH_SHORT).show()
                                            return@clickable
                                        }
                                        apiKeyInput = cleaned
                                        prefs.edit().putString("api_key", cleaned).apply()
                                        onApiKeySaved(cleaned)
                                        keyTestMessage = if (cleaned.isNotEmpty()) {
                                            true to "AQ. API key save ho gayi!"
                                        } else {
                                            false to "Khaali key save hui hai."
                                        }
                                        Toast.makeText(context, "API key saved", Toast.LENGTH_SHORT).show()
                                    }
                                    .testTag("save_api_key_button")
                            ) {
                                Text(
                                    text = "Save karo",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = ObsidianDeep,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                                )
                            }

                            // Secondary Soft-Clay Test Pill
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Transparent,
                                border = BorderStroke(
                                    1.dp,
                                    Brush.verticalGradient(
                                        listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                                    )
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade)),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clickable(enabled = !isTestingKey) {
                                        val keyToTest = apiKeyInput.trim().ifEmpty {
                                            VoicePreviewPlayer.resolveApiKey(context)
                                        }
                                        isTestingKey = true
                                        keyTestMessage = null
                                        scope.launch {
                                            val result = VoicePreviewPlayer.testGeminiApiKey(keyToTest)
                                            isTestingKey = false
                                            keyTestMessage = result.fold(
                                                onSuccess = { true to it },
                                                onFailure = { false to (it.message ?: "Key test failed") }
                                            )
                                        }
                                    }
                                    .testTag("test_api_key_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isTestingKey) {
                                        CircularProgressIndicator(
                                            color = SkyGlowLight,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isTestingKey) "Test ho raha..." else "Key test karo",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = PearlWhite
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun SubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String,
    trailingIcon: ImageVector,
    trailingDescription: String,
    onTrailingClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = ObsidianSurfaceVariant.copy(alpha = 0.9f),
            shape = CircleShape,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(backTestTag)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = PearlWhite
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = PearlWhite,
            modifier = Modifier.weight(1f)
        )

        Surface(
            color = ObsidianSurfaceVariant.copy(alpha = 0.9f),
            shape = CircleShape,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
        ) {
            IconButton(
                onClick = onTrailingClick,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = trailingDescription,
                    tint = PearlWhite
                )
            }
        }
    }
}

@Composable
internal fun PersonalSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(26.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated, ObsidianDeep))
                        )
                        .border(1.dp, PearlWhite.copy(alpha = 0.10f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = SkyGlowLight,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                }
            }

            content()
        }
    }
}

@Composable
private fun RecessedInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianDeep.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = SilverMuted.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    visualTransformation = visualTransformation,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = PearlWhite),
                    cursorBrush = SolidColor(SkyGlowLight),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (trailingIcon != null) {
                trailingIcon()
            }
        }
    }
}

@Composable
internal fun SelectableSoftChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgBrush = if (selected) {
        Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary))
    } else {
        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade))
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (selected) SkyGlowLight.copy(alpha = 0.65f) else PearlWhite.copy(alpha = 0.12f)
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgBrush, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) ObsidianDeep else PearlWhite,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)
        )
    }
}
