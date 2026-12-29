package moe.meorion.filebox.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight,
        letterSpacing = 0.sp, fontFeatureSettings = "tnum")

val Typography = Typography(
    headlineLarge = type(24, 32, FontWeight.SemiBold),
    titleLarge = type(16, 22, FontWeight.Bold),
    titleMedium = type(15, 22, FontWeight.Bold),
    bodyLarge = type(14, 22),
    bodyMedium = type(14, 20, FontWeight.Medium),
    bodySmall = type(12, 18),
    labelLarge = type(14, 22, FontWeight.Medium),
    labelMedium = type(12, 16, FontWeight.Medium),
)
