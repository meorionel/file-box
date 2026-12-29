package moe.meorion.filebox

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import moe.meorion.filebox.ui.theme.Ink

internal enum class Glyph(data: String) {
    Back("M15 4l-8 8l8 8"),
    Globe("M22 12a10 10 0 1 1 -20 0a10 10 0 1 1 20 0 M2 12h20 M12 2c-6 5 -6 15 0 20 M12 2c6 5 6 15 0 20"),
    Attach("M8 13l7 -7a3 3 0 0 1 4 4l-9 9a5 5 0 0 1 -7 -7l10 -10 M6 15l9 -9"),
    Camera("M3 7h4l2 -3h6l2 3h4v13H3Z M16 13a4 4 0 1 1 -8 0a4 4 0 1 1 8 0"),
    Check("M5 12l4 4l10 -10"),
    Wifi("M2 8Q12 -1 22 8 M5.5 12Q12 6 18.5 12 M9 16Q12 13 15 16 M12 19.5v.3"),
    Cloud("M7 19a5 5 0 0 1 -1 -10a7 7 0 0 1 13 1a4.6 4.6 0 0 1 -1 9Z"),
    Upload("M12 20V4 M5.5 10.5L12 4l6.5 6.5"),
    Download("M12 3v12 M7 10l5 5l5 -5 M3 15v3q0 3 3 3h12q3 0 3 -3v-3"),
    Preview("M2 12Q12 -4 22 12Q12 28 2 12Z M15 12a3 3 0 1 1 -6 0a3 3 0 1 1 6 0"),
    Trash("M3 6h18 M9 6V3h6v3 M5 6l1 13q0 2 2 2h8q2 0 2 -2l1 -13 M10 10v7 M14 10v7"),
    Settings("M10 2h4l.7 2.5l2 1.2l2.5 -.6l2 3.5l-1.8 2v2.8l1.8 2l-2 3.5l-2.5 -.6l-2 1.2L14 22h-4l-.7 -2.5l-2 -1.2l-2.5 .6l-2 -3.5l1.8 -2v-2.8l-1.8 -2l2 -3.5l2.5 .6l2 -1.2Z M15.5 12a3.5 3.5 0 1 1 -7 0a3.5 3.5 0 1 1 7 0"),
    File("M5 4q0 -2 2 -2h7l5 5v13q0 2 -2 2H7q-2 0 -2 -2Z M14 2v6h5 M9 12h6 M9 16h4"),
    Image("M3 6q0 -3 3 -3h12q3 0 3 3v12q0 3 -3 3H6q-3 0 -3 -3Z M3 17l5 -5l4 4l5 -6l4 5 M10 8a1.5 1.5 0 1 1 -3 0a1.5 1.5 0 1 1 3 0"),
    Video("M3 7q0 -2 2 -2h8q2 0 2 2v10q0 2 -2 2H5q-2 0 -2 -2Z M15 10l6 -4v12l-6 -4"),
    Audio("M9 17V5l11 -2v12 M9 17a3 2.6 0 1 1 -6 0a3 2.6 0 1 1 6 0 M20 15a3 2.6 0 1 1 -6 0a3 2.6 0 1 1 6 0"),
    Box("M3 7l9 -5l9 5v10l-9 5l-9 -5Z M3 7l9 5l9 -5 M12 12v10 M7.5 4.5l9 5");

    val path = PathParser().parsePathString(data).toPath()
}

@Composable
internal fun Symbol(icon: Glyph, modifier: Modifier, color: Color = Ink, stroke: Float = 1.7f) {
    Canvas(modifier) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(icon.path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
