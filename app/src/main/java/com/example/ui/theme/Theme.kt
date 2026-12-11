package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import com.example.model.AppThemeId

val LocalAppPalette = staticCompositionLocalOf {
    AppThemesCatalog.getPalette(AppThemeId.OBSIDIAN_ORANGE)
}

@Composable
fun AvaNevisTheme(
    themeId: AppThemeId = AppThemeId.OBSIDIAN_ORANGE,
    content: @Composable () -> Unit
) {
    val palette = AppThemesCatalog.getPalette(themeId)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !themeId.isDark
                    isAppearanceLightNavigationBars = !themeId.isDark
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalAppPalette provides palette,
        LocalLayoutDirection provides LayoutDirection.Rtl
    ) {
        MaterialTheme(
            colorScheme = palette.colorScheme,
            typography = AppTypography,
            content = content
        )
    }
}
