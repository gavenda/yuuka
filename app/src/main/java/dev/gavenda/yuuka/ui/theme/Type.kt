package dev.gavenda.yuuka.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

private val Base = Typography()

/**
 * The Material 3 Expressive type scale: baseline tiers stay regular-weight while the
 * `*Emphasized` display and headline tiers carry the heavier weights used for hero figures
 * (net worth, budgets, planned income) and the brand mark.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val Typography = Base.copy(
    displaySmallEmphasized = Base.displaySmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
    headlineLargeEmphasized = Base.headlineLargeEmphasized.copy(fontWeight = FontWeight.Bold),
    headlineMediumEmphasized = Base.headlineMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
)
