package com.imad.planner

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The computer screens' tints, light and dark (Windows dark mode). Light values are the approved design's; dark
 * ones follow DESIGN.md (surface #1E2347, text #ECEFFA, tiles at 28% of their colour over the surface).
 */
object Tones {
    val dark: Boolean @Composable get() = isSystemInDarkTheme()
    val ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
    val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    /** Calm sky containers (stats, tiles, the today box). */
    val sky: Color @Composable get() = if (dark) Color(0xFF2B3470) else Color(0xFFEAF0FF)
    /** Very light page-like boxes (other days in the week, goal cards). */
    val soft: Color @Composable get() = if (dark) Color(0xFF232955) else Color(0xFFF4F7FE)
    val faint: Color @Composable get() = if (dark) Color(0xFF1B2045) else Color(0xFFFBFCFF)
    /** The current prayer period's warm tint. */
    val warm: Color @Composable get() = if (dark) Color(0xFF3B2E35) else Color(0xFFFFF3E4)
    /** Points / rewards tint. */
    val star: Color @Composable get() = if (dark) Color(0xFF3A3626) else Color(0xFFFFF6D9)
    /** Empty part of a bar. */
    val track: Color @Composable get() = if (dark) Color(0xFF2E3460) else Color(0xFFEEF1F8)
}
