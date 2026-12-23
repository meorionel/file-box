package moe.meorion.filebox.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight,
        letterSpacing = 0.sp, fontFeatureSettings = "tnum")

val Typography = Typography(
    headlineLarge = type(34, 42, FontWeight.Bold),
    titleLarge = type(21, 28, FontWeight.SemiBold),
    titleMedium = type(17, 23, FontWeight.SemiBold),
    bodyLarge = type(16, 23),
    bodyMedium = type(15, 21),
    bodySmall = type(13, 18, FontWeight.Medium),
    labelLarge = type(16, 22, FontWeight.SemiBold),
    labelMedium = type(12, 16, FontWeight.Medium),
)
