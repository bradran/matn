package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppScreen
import com.example.ui.MainScreen
import com.example.ui.MainViewModel
import com.example.ui.SettingsScreen
import com.example.ui.theme.AvaNevisTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            AvaNevisTheme(themeId = preferences.themeId) {
                Crossfade(
                    targetState = uiState.activeScreen,
                    label = "screenTransition"
                ) { screen ->
                    when (screen) {
                        AppScreen.MAIN -> MainScreen(
                            uiState = uiState,
                            preferences = preferences,
                            onOpenSettings = viewModel::openSettings,
                            onStartOrToggle = viewModel::startOrToggleAction,
                            onStop = { viewModel.stopProcessing(gracefulStop = false) },
                            onClearTranscript = viewModel::clearTranscript,
                            onDismissError = viewModel::dismissError,
                            onSetSourceLanguage = viewModel::setSourceLanguage,
                            onSetTargetLanguage = viewModel::setTargetLanguage,
                            onSetContinuousAppend = viewModel::setContinuousAppendMode,
                            onSetAutoScroll = viewModel::setAutoScroll,
                            onSetTextScalePercent = viewModel::setTextScalePercent,
                            onSaveApiKey = viewModel::saveApiKey,
                            onTestApiKeyConnection = viewModel::testApiKeyConnection,
                            onSelectModel = viewModel::selectApiModel,
                            onStartSystemAudioCapture = viewModel::startSystemAudioCapture,
                            onReportMissingApiKey = viewModel::reportMissingApiKeyError,
                            onShowFeedback = viewModel::showFeedback,
                            onConsumeFeedback = viewModel::consumeFeedback
                        )

                        AppScreen.SETTINGS -> SettingsScreen(
                            preferences = preferences,
                            apiKeyTestState = uiState.apiKeyTestState,
                            modelLatenciesMs = uiState.modelLatenciesMs,
                            onSaveApiKey = viewModel::saveApiKey,
                            onTestApiKeyConnection = viewModel::testApiKeyConnection,
                            onSelectModel = viewModel::selectApiModel,
                            onSelectTheme = viewModel::setTheme,
                            onSetSlowInternetMode = viewModel::setSlowInternetMode,
                            onSetChunkDurationMs = viewModel::setChunkDurationMs,
                            onSetDualLanguageOutput = viewModel::setDualLanguageOutput,
                            onSetContinuousAppend = viewModel::setContinuousAppendMode,
                            onSetAutoScroll = viewModel::setAutoScroll,
                            onBack = viewModel::closeSettings
                        )
                    }
                }
            }
        }
    }
}
