package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.ProcessingState
import com.example.model.SupportedLanguages
import com.example.model.UserPreferences
import com.example.ui.theme.LocalAppPalette
import kotlin.math.roundToInt

private enum class LanguageSheetTarget {
    SOURCE,
    TARGET
}

@Composable
fun MainScreen(
    uiState: MainUiState,
    preferences: UserPreferences,
    onOpenSettings: () -> Unit,
    onStartOrToggle: () -> Unit,
    onStop: () -> Unit,
    onClearTranscript: () -> Unit,
    onDismissError: () -> Unit,
    onSetSourceLanguage: (String) -> Unit,
    onSetTargetLanguage: (String) -> Unit,
    onSetContinuousAppend: (Boolean) -> Unit,
    onSetAutoScroll: (Boolean) -> Unit,
    onSetTextScalePercent: (Int) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onTestApiKeyConnection: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onStartSystemAudioCapture: (Int, Intent) -> Unit,
    onReportMissingApiKey: () -> Unit,
    onShowFeedback: (String) -> Unit,
    onConsumeFeedback: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val snackbarHostState = remember { SnackbarHostState() }
    val pageScrollState = rememberScrollState()
    val transcriptScrollState = rememberScrollState()

    var activeLanguageSheet by remember { mutableStateOf<LanguageSheetTarget?>(null) }

    val targetLanguage = remember(preferences.targetLanguageCode) {
        SupportedLanguages.findTarget(preferences.targetLanguageCode)
    }
    val sourceLanguage = remember(preferences.sourceLanguageCode) {
        SupportedLanguages.findSource(preferences.sourceLanguageCode)
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            onStartSystemAudioCapture(result.resultCode, data)
        } else {
            onShowFeedback("مجوز ضبط صدای برنامه‌های سیستم لغو شد.")
        }
    }

    val launchSystemProjectionPrompt = {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    val systemAudioPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            launchSystemProjectionPrompt()
        } else {
            onShowFeedback("برای دریافت صدای برنامه‌های سیستم، مجوز صدا لازم است.")
        }
    }

    LaunchedEffect(uiState.toastFeedback) {
        val msg = uiState.toastFeedback
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onConsumeFeedback()
        }
    }

    LaunchedEffect(uiState.fullDisplayText, preferences.autoScroll) {
        if (preferences.autoScroll && uiState.fullDisplayText.isNotEmpty()) {
            transcriptScrollState.animateScrollTo(transcriptScrollState.maxValue)
        }
    }

    val handleStartAction = {
        if (uiState.isBusy) {
            onStartOrToggle()
        } else if (preferences.geminiApiKey.isBlank()) {
            onReportMissingApiKey()
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onShowFeedback("ضبط صدای سایر برنامه‌ها نیازمند اندروید ۱۰ به بالا است.")
        } else {
            val needed = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (needed.isEmpty()) {
                launchSystemProjectionPrompt()
            } else {
                systemAudioPermissionsLauncher.launch(needed.toTypedArray())
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .verticalScroll(pageScrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header Bar
                TopBrandBar(
                    slowInternetActive = preferences.slowInternetMode || uiState.isSlowNetworkConnection,
                    onOpenSettings = onOpenSettings
                )

                // Gemini API Key Input, Connection Test, Fast Model Switcher & Guide Card
                ApiKeyManagementCard(
                    savedApiKey = preferences.geminiApiKey,
                    activeModelName = preferences.activeApiModel,
                    availableModels = preferences.availableModels,
                    modelLatenciesMs = uiState.modelLatenciesMs,
                    testState = uiState.apiKeyTestState,
                    collapsible = true,
                    initiallyExpanded = preferences.geminiApiKey.isBlank(),
                    onSaveApiKey = onSaveApiKey,
                    onTestConnection = onTestApiKeyConnection,
                    onSelectModel = onSelectModel
                )

                // Top 2-Column Language Selectors (matching reference 11.jpg)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LanguageSelectorCard(
                        title = stringResource(R.string.target_language_label),
                        selectedLanguage = targetLanguage,
                        onClick = { activeLanguageSheet = LanguageSheetTarget.TARGET },
                        testTag = "target_language_button",
                        modifier = Modifier.weight(1f)
                    )
                    LanguageSelectorCard(
                        title = stringResource(R.string.source_language_label),
                        selectedLanguage = sourceLanguage,
                        onClick = { activeLanguageSheet = LanguageSheetTarget.SOURCE },
                        testTag = "source_language_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                // Continuous Mode Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, palette.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onSetContinuousAppend(!preferences.continuousAppendMode) }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("continuous_mode_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.continuous_mode_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "شنود مستقیم صدای تمام برنامه‌های گوشی (یوتیوب، تلگرام، مرورگر...)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (preferences.continuousAppendMode) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        palette.innerSurface
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (preferences.continuousAppendMode) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Asymmetric Primary Action Row (matching reference 11.jpg)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = handleStartAction,
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .testTag("start_action_button"),
                        shape = RoundedCornerShape(29.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.isBusy) {
                                Icons.Rounded.GraphicEq
                            } else {
                                Icons.Rounded.VolumeUp
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = when {
                                uiState.processingState == ProcessingState.RECORDING -> "اتمام و ثبت متن"
                                uiState.isBusy -> "در حال تبدیل..."
                                else -> "شروع شنود صدای سیستم"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = { onStop() },
                        enabled = uiState.isBusy,
                        modifier = Modifier
                            .widthIn(min = 108.dp)
                            .height(58.dp)
                            .testTag("stop_action_button"),
                        shape = RoundedCornerShape(29.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.stopContainer,
                            contentColor = palette.stopContent,
                            disabledContainerColor = palette.stopContainer.copy(alpha = 0.45f),
                            disabledContentColor = palette.stopContent.copy(alpha = 0.45f)
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.stop_action),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.stop_action),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Text Size Slider Card (matching reference 11.jpg slider card)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, palette.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.text_size_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${preferences.textScalePercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Slider(
                            value = preferences.textScalePercent.toFloat(),
                            onValueChange = { onSetTextScalePercent(it.roundToInt()) },
                            valueRange = 80f..160f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("text_size_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = palette.innerSurface
                            )
                        )
                    }
                }

                // Status Card (matching reference 11.jpg "وضعیت: آماده")
                StatusCard(
                    uiState = uiState,
                    onDismissError = onDismissError
                )

                // Continuous Transcript Box Card (matching reference 11.jpg "ترجمه‌ها")
                TranscriptBoxCard(
                    displayText = uiState.fullDisplayText,
                    targetLanguageName = targetLanguage.persianName,
                    isStreaming = uiState.isBusy,
                    autoScroll = preferences.autoScroll,
                    textScalePercent = preferences.textScalePercent,
                    scrollState = transcriptScrollState,
                    onToggleAutoScroll = onSetAutoScroll,
                    onClear = onClearTranscript,
                    onCopy = {
                        val text = uiState.fullDisplayText
                        if (text.isNotBlank()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("AvaNevis Transcript", text))
                            onShowFeedback("متن در حافظه کپی شد.")
                        }
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    when (activeLanguageSheet) {
        LanguageSheetTarget.SOURCE -> {
            LanguagePickerBottomSheet(
                title = "انتخاب زبان اصلی صدا",
                languages = SupportedLanguages.allSourceLanguages,
                selectedCode = preferences.sourceLanguageCode,
                onSelect = { onSetSourceLanguage(it.code) },
                onDismiss = { activeLanguageSheet = null }
            )
        }
        LanguageSheetTarget.TARGET -> {
            LanguagePickerBottomSheet(
                title = "انتخاب زبان خروجی (ترجمه)",
                languages = SupportedLanguages.allTargetLanguages,
                selectedCode = preferences.targetLanguageCode,
                onSelect = { onSetTargetLanguage(it.code) },
                onDismiss = { activeLanguageSheet = null }
            )
        }
        null -> Unit
    }
}

@Composable
private fun TopBrandBar(
    slowInternetActive: Boolean,
    onOpenSettings: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "تبدیل صوت و ویدیو به متن",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (slowInternetActive) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = palette.badgeContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SignalCellularAlt,
                            contentDescription = null,
                            tint = palette.badgeContent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "بهینه اینترنت کند",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.badgeContent
                        )
                    }
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, palette.cardBorder)
            ) {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.open_settings_desc),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}


@Composable
private fun StatusCard(
    uiState: MainUiState,
    onDismissError: () -> Unit
) {
    val palette = LocalAppPalette.current
    val pulseTransition = rememberInfiniteTransition(label = "statusPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (uiState.errorMessage != null) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
            } else {
                palette.cardBorder
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.status_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (uiState.chunkProgressLabel.isNotBlank()) {
                    Text(
                        text = uiState.chunkProgressLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (uiState.isBusy) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .alpha(pulseAlpha)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Text(
                        text = uiState.statusMessage,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (uiState.errorMessage != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }

                if (uiState.processingState == ProcessingState.RECORDING) {
                    LiveAudioMeter(amplitude = uiState.micAmplitude)
                }
            }

            if (!uiState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "بستن پیام خطا",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptBoxCard(
    displayText: String,
    targetLanguageName: String,
    isStreaming: Boolean,
    autoScroll: Boolean,
    textScalePercent: Int,
    scrollState: androidx.compose.foundation.ScrollState,
    onToggleAutoScroll: (Boolean) -> Unit,
    onClear: () -> Unit,
    onCopy: () -> Unit
) {
    val palette = LocalAppPalette.current
    val scaledFontSize = (15.5f * (textScalePercent / 100f)).sp
    val scaledLineHeight = (26f * (textScalePercent / 100f)).sp

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Card Header matching reference 11.jpg
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.transcripts_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.innerSurface,
                        border = BorderStroke(1.dp, palette.cardBorder)
                    ) {
                        IconButton(
                            onClick = onCopy,
                            enabled = displayText.isNotBlank(),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("copy_transcript_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.copy_transcript_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.innerSurface,
                        border = BorderStroke(1.dp, palette.cardBorder)
                    ) {
                        IconButton(
                            onClick = onClear,
                            enabled = displayText.isNotBlank(),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("clear_transcript_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.clear_transcript_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Switch(
                        checked = autoScroll,
                        onCheckedChange = onToggleAutoScroll,
                        modifier = Modifier.testTag("autoscroll_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = palette.innerSurface
                        )
                    )
                }
            }

            // Inner Single Continuous Output Box (text appends sequentially, never erased)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 420.dp),
                shape = RoundedCornerShape(20.dp),
                color = palette.innerSurface,
                border = BorderStroke(1.dp, palette.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = palette.badgeContainer
                        ) {
                            Text(
                                text = "ترجمه‌شده • $targetLanguageName",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.badgeContent,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        if (isStreaming) {
                            Text(
                                text = "در حال نوشتن...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .testTag("transcript_output_box")
                    ) {
                        if (displayText.isBlank()) {
                            Text(
                                text = stringResource(R.string.transcript_placeholder),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = scaledFontSize,
                                    lineHeight = scaledLineHeight
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            SelectionContainer {
                                Text(
                                    text = displayText,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = scaledFontSize,
                                        lineHeight = scaledLineHeight
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
