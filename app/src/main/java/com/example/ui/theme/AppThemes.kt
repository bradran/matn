package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.example.model.AppThemeId

data class AppThemePalette(
    val id: AppThemeId,
    val colorScheme: ColorScheme,
    val cardBorder: Color,
    val innerSurface: Color,
    val stopContainer: Color,
    val stopContent: Color,
    val badgeContainer: Color,
    val badgeContent: Color,
    val previewBackground: Color,
    val previewCard: Color,
    val previewAccent: Color
)

object AppThemesCatalog {

    val allPalettes: List<AppThemePalette> = listOf(
        // 1. Default: Obsidian Black & Vibrant Orange
        AppThemePalette(
            id = AppThemeId.OBSIDIAN_ORANGE,
            colorScheme = darkColorScheme(
                primary = Color(0xFFFF6D1F),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF3A1D0D),
                onPrimaryContainer = Color(0xFFFFB68B),
                secondary = Color(0xFFFF9F43),
                onSecondary = Color(0xFF1A0E02),
                background = Color(0xFF0B0B0E),
                onBackground = Color(0xFFF5F5F7),
                surface = Color(0xFF15151B),
                onSurface = Color(0xFFF5F5F7),
                surfaceVariant = Color(0xFF1F1F28),
                onSurfaceVariant = Color(0xFFA8A8B8),
                error = Color(0xFFFF5252),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF282834),
            innerSurface = Color(0xFF1E1E26),
            stopContainer = Color(0xFF361D22),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF382012),
            badgeContent = Color(0xFFFF9F43),
            previewBackground = Color(0xFF0B0B0E),
            previewCard = Color(0xFF15151B),
            previewAccent = Color(0xFFFF6D1F)
        ),

        // 2. Midnight Black & Gold
        AppThemePalette(
            id = AppThemeId.MIDNIGHT_GOLD,
            colorScheme = darkColorScheme(
                primary = Color(0xFFF5B727),
                onPrimary = Color(0xFF1A1300),
                primaryContainer = Color(0xFF362908),
                onPrimaryContainer = Color(0xFFFFDF8E),
                secondary = Color(0xFFFFD166),
                onSecondary = Color(0xFF1A1300),
                background = Color(0xFF0A0A0D),
                onBackground = Color(0xFFF7F5EE),
                surface = Color(0xFF151419),
                onSurface = Color(0xFFF7F5EE),
                surfaceVariant = Color(0xFF211F27),
                onSurfaceVariant = Color(0xFFB5B0A1),
                error = Color(0xFFFF5C5C),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF2D2A33),
            innerSurface = Color(0xFF1E1C24),
            stopContainer = Color(0xFF3A2024),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF382D10),
            badgeContent = Color(0xFFFFD166),
            previewBackground = Color(0xFF0A0A0D),
            previewCard = Color(0xFF151419),
            previewAccent = Color(0xFFF5B727)
        ),

        // 3. Cosmic Violet (Studio Violet inspired by reference)
        AppThemePalette(
            id = AppThemeId.COSMIC_VIOLET,
            colorScheme = darkColorScheme(
                primary = Color(0xFF8368FF),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF2E2457),
                onPrimaryContainer = Color(0xFFD7CCFF),
                secondary = Color(0xFFA78BFA),
                onSecondary = Color(0xFF130B2E),
                background = Color(0xFF0E0C1A),
                onBackground = Color(0xFFF3F1FF),
                surface = Color(0xFF1A172B),
                onSurface = Color(0xFFF3F1FF),
                surfaceVariant = Color(0xFF26223D),
                onSurfaceVariant = Color(0xFFA8A3C4),
                error = Color(0xFFFF5E7D),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF2E2948),
            innerSurface = Color(0xFF231F38),
            stopContainer = Color(0xFF3B202C),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF312859),
            badgeContent = Color(0xFFB6A6FF),
            previewBackground = Color(0xFF0E0C1A),
            previewCard = Color(0xFF1A172B),
            previewAccent = Color(0xFF8368FF)
        ),

        // 4. Cyber Ocean Blue
        AppThemePalette(
            id = AppThemeId.CYBER_BLUE,
            colorScheme = darkColorScheme(
                primary = Color(0xFF0EA5E9),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF0C344A),
                onPrimaryContainer = Color(0xFF9CE2FF),
                secondary = Color(0xFF38BDF8),
                onSecondary = Color(0xFF041A24),
                background = Color(0xFF070F18),
                onBackground = Color(0xFFEFF8FF),
                surface = Color(0xFF101B29),
                onSurface = Color(0xFFEFF8FF),
                surfaceVariant = Color(0xFF18283B),
                onSurfaceVariant = Color(0xFF96AFC7),
                error = Color(0xFFFF5C6C),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF1F3247),
            innerSurface = Color(0xFF162436),
            stopContainer = Color(0xFF391D26),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF0E344D),
            badgeContent = Color(0xFF67D2FF),
            previewBackground = Color(0xFF070F18),
            previewCard = Color(0xFF101B29),
            previewAccent = Color(0xFF0EA5E9)
        ),

        // 5. Emerald Night
        AppThemePalette(
            id = AppThemeId.EMERALD_NIGHT,
            colorScheme = darkColorScheme(
                primary = Color(0xFF10B981),
                onPrimary = Color(0xFF022016),
                primaryContainer = Color(0xFF0B3829),
                onPrimaryContainer = Color(0xFF8DF5CE),
                secondary = Color(0xFF34D399),
                onSecondary = Color(0xFF022016),
                background = Color(0xFF08110D),
                onBackground = Color(0xFFECFDF5),
                surface = Color(0xFF111E18),
                onSurface = Color(0xFFECFDF5),
                surfaceVariant = Color(0xFF192C23),
                onSurfaceVariant = Color(0xFF98B8A9),
                error = Color(0xFFFF5C6C),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF21382D),
            innerSurface = Color(0xFF16271F),
            stopContainer = Color(0xFF381E24),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF0D3829),
            badgeContent = Color(0xFF5EEAD4),
            previewBackground = Color(0xFF08110D),
            previewCard = Color(0xFF111E18),
            previewAccent = Color(0xFF10B981)
        ),

        // 6. Crimson Carbon
        AppThemePalette(
            id = AppThemeId.CRIMSON_CARBON,
            colorScheme = darkColorScheme(
                primary = Color(0xFFF43F5E),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF47121E),
                onPrimaryContainer = Color(0xFFFFB2BE),
                secondary = Color(0xFFFB7185),
                onSecondary = Color(0xFF24040A),
                background = Color(0xFF110A0D),
                onBackground = Color(0xFFFFF1F4),
                surface = Color(0xFF1D1217),
                onSurface = Color(0xFFFFF1F4),
                surfaceVariant = Color(0xFF291A21),
                onSurfaceVariant = Color(0xFFC2A3AE),
                error = Color(0xFFFF7A7A),
                onError = Color(0xFF24040A)
            ),
            cardBorder = Color(0xFF36222B),
            innerSurface = Color(0xFF26181E),
            stopContainer = Color(0xFF3D1922),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF471522),
            badgeContent = Color(0xFFFF8DA1),
            previewBackground = Color(0xFF110A0D),
            previewCard = Color(0xFF1D1217),
            previewAccent = Color(0xFFF43F5E)
        ),

        // 7. Deep Teal
        AppThemePalette(
            id = AppThemeId.DEEP_TEAL,
            colorScheme = darkColorScheme(
                primary = Color(0xFF14B8A6),
                onPrimary = Color(0xFF03211E),
                primaryContainer = Color(0xFF0B3833),
                onPrimaryContainer = Color(0xFF8FF5EA),
                secondary = Color(0xFF2DD4BF),
                onSecondary = Color(0xFF03211E),
                background = Color(0xFF071214),
                onBackground = Color(0xFFF0FDFA),
                surface = Color(0xFF102024),
                onSurface = Color(0xFFF0FDFA),
                surfaceVariant = Color(0xFF172D33),
                onSurfaceVariant = Color(0xFF98B7BD),
                error = Color(0xFFFF5E6C),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF1E373D),
            innerSurface = Color(0xFF152A2F),
            stopContainer = Color(0xFF381E24),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF0D3834),
            badgeContent = Color(0xFF5EEAD4),
            previewBackground = Color(0xFF071214),
            previewCard = Color(0xFF102024),
            previewAccent = Color(0xFF14B8A6)
        ),

        // 8. Rose Graphite
        AppThemePalette(
            id = AppThemeId.ROSE_GRAPHITE,
            colorScheme = darkColorScheme(
                primary = Color(0xFFEC4899),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFF47142E),
                onPrimaryContainer = Color(0xFFFFB5D8),
                secondary = Color(0xFFF472B6),
                onSecondary = Color(0xFF260616),
                background = Color(0xFF120E14),
                onBackground = Color(0xFFFDF2F8),
                surface = Color(0xFF1D1720),
                onSurface = Color(0xFFFDF2F8),
                surfaceVariant = Color(0xFF2A212E),
                onSurfaceVariant = Color(0xFFBFA8BA),
                error = Color(0xFFFF6B6B),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFF362A3B),
            innerSurface = Color(0xFF261E2A),
            stopContainer = Color(0xFF3D1A28),
            stopContent = Color(0xFFFFFFFF),
            badgeContainer = Color(0xFF451630),
            badgeContent = Color(0xFFF9A8D4),
            previewBackground = Color(0xFF120E14),
            previewCard = Color(0xFF1D1720),
            previewAccent = Color(0xFFEC4899)
        ),

        // 9. Warm Daylight (Light Orange & White)
        AppThemePalette(
            id = AppThemeId.WARM_DAYLIGHT,
            colorScheme = lightColorScheme(
                primary = Color(0xFFEA580C),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFFFE5D5),
                onPrimaryContainer = Color(0xFF6B2200),
                secondary = Color(0xFFF97316),
                onSecondary = Color(0xFFFFFFFF),
                background = Color(0xFFFBF8F5),
                onBackground = Color(0xFF1C1613),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF1C1613),
                surfaceVariant = Color(0xFFF3ECE6),
                onSurfaceVariant = Color(0xFF6E625A),
                error = Color(0xFFDC2626),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFFE7DDD4),
            innerSurface = Color(0xFFF5EFEA),
            stopContainer = Color(0xFFFEE2E2),
            stopContent = Color(0xFF991B1B),
            badgeContainer = Color(0xFFFFEDD5),
            badgeContent = Color(0xFFC2410C),
            previewBackground = Color(0xFFFBF8F5),
            previewCard = Color(0xFFFFFFFF),
            previewAccent = Color(0xFFEA580C)
        ),

        // 10. Clean Frost (Light Blue & Ice)
        AppThemePalette(
            id = AppThemeId.CLEAN_FROST,
            colorScheme = lightColorScheme(
                primary = Color(0xFF2563EB),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFDBEAFE),
                onPrimaryContainer = Color(0xFF1E3A8A),
                secondary = Color(0xFF3B82F6),
                onSecondary = Color(0xFFFFFFFF),
                background = Color(0xFFF4F7FB),
                onBackground = Color(0xFF0F172A),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF0F172A),
                surfaceVariant = Color(0xFFE9EFF7),
                onSurfaceVariant = Color(0xFF64748B),
                error = Color(0xFFDC2626),
                onError = Color(0xFFFFFFFF)
            ),
            cardBorder = Color(0xFFDCE4EF),
            innerSurface = Color(0xFFEDF2F9),
            stopContainer = Color(0xFFFEE2E2),
            stopContent = Color(0xFF991B1B),
            badgeContainer = Color(0xFFDBEAFE),
            badgeContent = Color(0xFF1D4ED8),
            previewBackground = Color(0xFFF4F7FB),
            previewCard = Color(0xFFFFFFFF),
            previewAccent = Color(0xFF2563EB)
        )
    )

    fun getPalette(themeId: AppThemeId): AppThemePalette =
        allPalettes.firstOrNull { it.id == themeId } ?: allPalettes.first()
}
