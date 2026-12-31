package com.poltavalight.ui.icons

// AUTO-GENERATED & EXTENDED from Lucide SVGs (ISC License, https://lucide.dev)

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun lucide(name: String, vararg paths: String): ImageVector {
    val b = ImageVector.Builder(
        name = "lucide.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    )
    for (p in paths) {
        b.addPath(
            pathData = addPathNodes(p),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
    }
    return b.build()
}

/** Lucide icon set used across the app. Tint with Icon(tint = ...). */
object Lucide {
    val Activity: ImageVector by lazy { lucide("activity", "M22 12h-2.48a2 2 0 0 0 -1.93 1.46l-2.35 8.36a.25 .25 0 0 1 -.48 0L9.24 2.18a.25 .25 0 0 0 -.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2") }
    val ArrowLeftRight: ImageVector by lazy { lucide("arrow-left-right", "M8 3 4 7l4 4", "M4 7h16", "m16 21 4 -4-4 -4", "M20 17H4") }
    val BatteryCharging: ImageVector by lazy { lucide("battery-charging", "m11 7 -3 5h4l-3 5", "M14.856 6H16a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-2.935", "M22 14v-4", "M5.14 18H4a2 2 0 0 1 -2-2V8a2 2 0 0 1 2 -2h2.936") }
    val BellOff: ImageVector by lazy { lucide("bell-off", "M10.268 21a2 2 0 0 0 3.464 0", "M17 17H4a1 1 0 0 1 -.74 -1.673C4.59 13.956 6 12.499 6 8a6 6 0 0 1 .258 -1.742", "m2 2 20 20", "M8.668 3.01A6 6 0 0 1 18 8c0 2.687 .77 4.653 1.707 6.05") }
    val Bell: ImageVector by lazy { lucide("bell", "M10.268 21a2 2 0 0 0 3.464 0", "M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74 -1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499 -1.411 5.956 -2.738 7.326") }
    val Bookmark: ImageVector by lazy { lucide("bookmark", "m19 21 -7-4 -7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16z") }
    val Calendar: ImageVector by lazy { lucide("calendar", "M8 2v3", "M16 2v3", "M5.0 3.0h14.0a2.0 2.0 0 0 1 2.0 2.0v14.0a2.0 2.0 0 0 1 -2.0 2.0h-14.0a2.0 2.0 0 0 1 -2.0 -2.0v-14.0a2.0 2.0 0 0 1 2.0 -2.0Z", "M3 9h18") }
    val ChartNoAxesColumn: ImageVector by lazy { lucide("chart-no-axes-column", "M5 21v-6", "M12 21V3", "M19 21V9") }
    val Check: ImageVector by lazy { lucide("check", "M20 6 9 17l-5 -5") }
    val ChevronDown: ImageVector by lazy { lucide("chevron-down", "m6 9 6 6 6 -6") }
    val ChevronRight: ImageVector by lazy { lucide("chevron-right", "m9 18 6 -6-6 -6") }
    val Clock: ImageVector by lazy { lucide("clock", "M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0", "M12 6v6l4 2") }
    val CloudOff: ImageVector by lazy { lucide("cloud-off", "M10.94 5.274A7 7 0 0 1 15.71 10h1.79a4.5 4.5 0 0 1 4.222 6.057", "M18.796 18.81A4.5 4.5 0 0 1 17.5 19H9A7 7 0 0 1 5.79 5.78", "m2 2 20 20") }
    val Compass: ImageVector by lazy { lucide("compass", "M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0", "m16.24 7.76 -1.804 5.411a2 2 0 0 1 -1.265 1.265L7.76 16.24l1.804 -5.411a2 2 0 0 1 1.265 -1.265z") }
    val Hourglass: ImageVector by lazy { lucide("hourglass", "M5 22h14", "M5 2h14", "M17 22v-4.172a2 2 0 0 0 -.586 -1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22", "M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414 -4.414A2 2 0 0 0 17 6.172V2") }
    val House: ImageVector by lazy { lucide("house", "M15 21v-8a1 1 0 0 0 -1-1h-4a1 1 0 0 0 -1 1v8", "M3 10a2 2 0 0 1 .709 -1.528l7 -6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2-2z") }
    val Info: ImageVector by lazy { lucide("info", "M2.0 12.0a10.0 10.0 0 1 0 20.0 0a10.0 10.0 0 1 0 -20.0 0", "M12 16v-4", "M12 8h.01") }
    val Layers: ImageVector by lazy { lucide("layers", "m12.83 2.18a2 2 0 0 0 -1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58 -3.9a1 1 0 0 0 0 -1.83Z", "m22 17.65 -9.17 4.16a2 2 0 0 1 -1.66 0L2 17.65", "m22 12.65 -9.17 4.16a2 2 0 0 1 -1.66 0L2 12.65") }
    val LayoutGrid: ImageVector by lazy { lucide("layout-grid", "M4.0 3.0h5.0a1.0 1.0 0 0 1 1.0 1.0v5.0a1.0 1.0 0 0 1 -1.0 1.0h-5.0a1.0 1.0 0 0 1 -1.0 -1.0v-5.0a1.0 1.0 0 0 1 1.0 -1.0Z", "M15.0 3.0h5.0a1.0 1.0 0 0 1 1.0 1.0v5.0a1.0 1.0 0 0 1 -1.0 1.0h-5.0a1.0 1.0 0 0 1 -1.0 -1.0v-5.0a1.0 1.0 0 0 1 1.0 -1.0Z", "M15.0 14.0h5.0a1.0 1.0 0 0 1 1.0 1.0v5.0a1.0 1.0 0 0 1 -1.0 1.0h-5.0a1.0 1.0 0 0 1 -1.0 -1.0v-5.0a1.0 1.0 0 0 1 1.0 -1.0Z", "M4.0 14.0h5.0a1.0 1.0 0 0 1 1.0 1.0v5.0a1.0 1.0 0 0 1 -1.0 1.0h-5.0a1.0 1.0 0 0 1 -1.0 -1.0v-5.0a1.0 1.0 0 0 1 1.0 -1.0Z") }
    val LightbulbOff: ImageVector by lazy { lucide("lightbulb-off", "M16.8 11.2c.8 -.9 1.2 -2 1.2 -3.2a6 6 0 0 0 -9.3 -5", "m2 2 20 20", "M6.3 6.3a4.67 4.67 0 0 0 1.2 5.2c.7 .7 1.3 1.5 1.5 2.5", "M9 18h6", "M10 22h4") }
    val Lightbulb: ImageVector by lazy { lucide("lightbulb", "M15 14c.2 -1 .7 -1.7 1.5 -2.5 1 -.9 1.5 -2.2 1.5 -3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5 .7 .7 1.3 1.5 1.5 2.5", "M9 18h6", "M10 22h4") }
    val List: ImageVector by lazy { lucide("list", "M3 5h.01", "M3 12h.01", "M3 19h.01", "M8 5h13", "M8 12h13", "M8 19h13") }
    val MapPin: ImageVector by lazy { lucide("map-pin", "M20 10c0 4.993 -5.539 10.193 -7.399 11.799a1 1 0 0 1 -1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0", "M9.0 10.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0") }
    val Moon: ImageVector by lazy { lucide("moon", "M20.985 12.486a9 9 0 1 1 -9.473 -9.472c.405 -.022 .617 .46 .402 .803a6 6 0 0 0 8.268 8.268c.344 -.215 .825 -.004 .803 .401") }
    val PlugZap: ImageVector by lazy { lucide("plug-zap", "M6.3 20.3a2.4 2.4 0 0 0 3.4 0L12 18l-6 -6-2.3 2.3a2.4 2.4 0 0 0 0 3.4Z", "m2 22 3 -3", "M7.5 13.5 10 11", "M10.5 16.5 13 14", "m18 3 -4 4h6l-4 4") }
    val Plus: ImageVector by lazy { lucide("plus", "M5 12h14", "M12 5v14") }
    val Radio: ImageVector by lazy { lucide("radio", "M16.247 7.761a6 6 0 0 1 0 8.478", "M19.075 4.933a10 10 0 0 1 0 14.134", "M4.925 19.067a10 10 0 0 1 0 -14.134", "M7.753 16.239a6 6 0 0 1 0 -8.478", "M10.0 12.0a2.0 2.0 0 1 0 4.0 0a2.0 2.0 0 1 0 -4.0 0") }
    val RefreshCw: ImageVector by lazy { lucide("refresh-cw", "M3 12a9 9 0 0 1 9 -9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5", "M21 12a9 9 0 0 1 -9 9 9.75 9.75 0 0 1 -6.74 -2.74L3 16", "M8 16H3v5") }
    val Share2: ImageVector by lazy { lucide("share-2", "M15.0 5.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0", "M3.0 12.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0", "M15.0 19.0a3.0 3.0 0 1 0 6.0 0a3.0 3.0 0 1 0 -6.0 0", "M8.59 13.51L15.42 17.49", "M15.41 6.51L8.59 10.49") }
    val Sparkles: ImageVector by lazy { lucide("sparkles", "M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0 -1.594 1.594l-1.051 5.558a1 1 0 0 1 -1.966 0l-1.051 -5.558a2 2 0 0 0 -1.594 -1.594l-5.558 -1.051a1 1 0 0 1 0 -1.966l5.558 -1.051a2 2 0 0 0 1.594 -1.594z", "M20 2v4", "M22 4h-4", "M2.0 20.0a2.0 2.0 0 1 0 4.0 0a2.0 2.0 0 1 0 -4.0 0") }
    val Sun: ImageVector by lazy { lucide("sun", "M8.0 12.0a4.0 4.0 0 1 0 8.0 0a4.0 4.0 0 1 0 -8.0 0", "M12 2v2", "M12 20v2", "m4.93 4.93 1.41 1.41", "m17.66 17.66 1.41 1.41", "M2 12h2", "M20 12h2", "m6.34 17.66 -1.41 1.41", "m19.07 4.93 -1.41 1.41") }
    val Timer: ImageVector by lazy { lucide("timer", "M10 2L14 2", "M12 14L15 11", "M4.0 14.0a8.0 8.0 0 1 0 16.0 0a8.0 8.0 0 1 0 -16.0 0") }
    val TrendingUp: ImageVector by lazy { lucide("trending-up", "M16 7h6v6", "m22 7 -8.5 8.5 -5-5L2 17") }
    val TriangleAlert: ImageVector by lazy { lucide("triangle-alert", "m21.73 18 -8-14a2 2 0 0 0 -3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73 -3", "M12 9v4", "M12 17h.01") }
    val WashingMachine: ImageVector by lazy { lucide("washing-machine", "M3 6h3", "M17 6h.01", "M5.0 2.0h14.0a2.0 2.0 0 0 1 2.0 2.0v16.0a2.0 2.0 0 0 1 -2.0 2.0h-14.0a2.0 2.0 0 0 1 -2.0 -2.0v-16.0a2.0 2.0 0 0 1 2.0 -2.0Z", "M7.0 13.0a5.0 5.0 0 1 0 10.0 0a5.0 5.0 0 1 0 -10.0 0", "M12 18a2.5 2.5 0 0 0 0 -5 2.5 2.5 0 0 1 0 -5") }
    val X: ImageVector by lazy { lucide("x", "M18 6 6 18", "m6 6 12 12") }
    val ZapOff: ImageVector by lazy { lucide("zap-off", "M10.768 5.111 13.44 2.44a1.5 1.5 0 0 1 2.474 1.561l-1.633 4.625", "m18.889 13.232 .672 -.672A1.5 1.5 0 0 0 18.5 10h-2.844", "m2 2 20 20", "m7.94 7.94 -3.5 3.499A1.5 1.5 0 0 0 5.5 14h4.002a.5 .5 0 0 1 .471 .666L8.086 20a1.5 1.5 0 0 0 2.475 1.56l5.5 -5.5") }
    val Zap: ImageVector by lazy { lucide("zap", "M15.914 4a1.5 1.5 0 0 0 -2.474 -1.561l-9 9A1.5 1.5 0 0 0 5.5 14h4.002a.5 .5 0 0 1 .471 .666L8.086 20a1.5 1.5 0 0 0 2.475 1.56l9 -9A1.5 1.5 0 0 0 18.5 10h-3.997a.5 .5 0 0 1 -.472 -.667z") }
}
