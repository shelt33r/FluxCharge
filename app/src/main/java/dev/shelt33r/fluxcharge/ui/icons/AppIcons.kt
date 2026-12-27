package dev.shelt33r.fluxcharge.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object AppIcons {
    val BatteryChargingFull: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppIcons.BatteryChargingFull",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(15.67f, 4f)
                horizontalLineTo(14f)
                verticalLineTo(2f)
                horizontalLineTo(10f)
                verticalLineTo(4f)
                horizontalLineTo(8.33f)
                curveTo(7.6f, 4f, 7f, 4.6f, 7f, 5.33f)
                verticalLineTo(20.67f)
                curveTo(7f, 21.4f, 7.6f, 22f, 8.33f, 22f)
                horizontalLineTo(15.67f)
                curveTo(16.4f, 22f, 17f, 21.4f, 17f, 20.67f)
                verticalLineTo(5.33f)
                curveTo(17f, 4.6f, 16.4f, 4f, 15.67f, 4f)
                close()
                moveTo(11f, 20f)
                verticalLineTo(14.5f)
                horizontalLineTo(9f)
                lineTo(13f, 7f)
                verticalLineTo(12.5f)
                horizontalLineTo(15f)
                lineTo(11f, 20f)
                close()
            }
        }.build()
    }

    val Insights: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppIcons.Insights",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(21f, 8f)
                curveTo(19.55f, 8f, 18.74f, 9.44f, 19.07f, 10.51f)
                lineTo(15.52f, 14.07f)
                curveTo(15.22f, 13.98f, 14.78f, 13.98f, 14.48f, 14.07f)
                lineTo(11.93f, 11.52f)
                curveTo(12.27f, 10.45f, 11.46f, 9f, 10f, 9f)
                curveTo(8.55f, 9f, 7.73f, 10.44f, 8.07f, 11.52f)
                lineTo(3.51f, 16.07f)
                curveTo(2.44f, 15.74f, 1f, 16.55f, 1f, 18f)
                curveTo(1f, 19.1f, 1.9f, 20f, 3f, 20f)
                curveTo(4.45f, 20f, 5.26f, 18.56f, 4.93f, 17.49f)
                lineTo(9.48f, 12.93f)
                curveTo(9.78f, 13.02f, 10.22f, 13.02f, 10.52f, 12.93f)
                lineTo(13.07f, 15.48f)
                curveTo(12.73f, 16.55f, 13.54f, 18f, 15f, 18f)
                curveTo(16.45f, 18f, 17.27f, 16.56f, 16.93f, 15.48f)
                lineTo(20.49f, 11.93f)
                curveTo(21.56f, 12.26f, 23f, 11.45f, 23f, 10f)
                curveTo(23f, 8.9f, 22.1f, 8f, 21f, 8f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(15f, 9f); lineTo(15.94f, 6.93f); lineTo(18f, 6f); lineTo(15.94f, 5.07f); lineTo(15f, 3f); lineTo(14.08f, 5.07f); lineTo(12f, 6f); lineTo(14.08f, 6.93f); close()
                moveTo(3.5f, 11f); lineTo(4f, 9f); lineTo(6f, 8.5f); lineTo(4f, 8f); lineTo(3.5f, 6f); lineTo(3f, 8f); lineTo(1f, 8.5f); lineTo(3f, 9f); close()
            }
        }.build()
    }

    val Tune: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppIcons.Tune",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 17f); verticalLineTo(19f); horizontalLineTo(9f); verticalLineTo(17f); horizontalLineTo(3f); close()
                moveTo(3f, 5f); verticalLineTo(7f); horizontalLineTo(13f); verticalLineTo(5f); horizontalLineTo(3f); close()
                moveTo(13f, 21f); verticalLineTo(19f); horizontalLineTo(21f); verticalLineTo(17f); horizontalLineTo(13f); verticalLineTo(15f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(13f); close()
                moveTo(7f, 9f); verticalLineTo(11f); horizontalLineTo(3f); verticalLineTo(13f); horizontalLineTo(7f); verticalLineTo(15f); horizontalLineTo(9f); verticalLineTo(9f); horizontalLineTo(7f); close()
                moveTo(21f, 13f); verticalLineTo(11f); horizontalLineTo(11f); verticalLineTo(13f); horizontalLineTo(21f); close()
                moveTo(15f, 9f); horizontalLineTo(17f); verticalLineTo(7f); horizontalLineTo(21f); verticalLineTo(5f); horizontalLineTo(17f); verticalLineTo(3f); horizontalLineTo(15f); verticalLineTo(9f); close()
            }
        }.build()
    }

    val WarningAmber: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppIcons.WarningAmber",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 5.99f)
                lineTo(19.53f, 19f)
                horizontalLineTo(4.47f)
                lineTo(12f, 5.99f)
                moveTo(12f, 2f)
                lineTo(1f, 21f)
                horizontalLineTo(23f)
                lineTo(12f, 2f)
                close()
                moveTo(13f, 16f); horizontalLineTo(11f); verticalLineTo(18f); horizontalLineTo(13f); verticalLineTo(16f); close()
                moveTo(13f, 10f); horizontalLineTo(11f); verticalLineTo(14f); horizontalLineTo(13f); verticalLineTo(10f); close()
            }
        }.build()
    }
}
