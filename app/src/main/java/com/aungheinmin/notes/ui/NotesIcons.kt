package com.aungheinmin.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The Material icons Notes needs from outside material-icons-core, copied here so the whole
 * extended icon library (thousands of icons) isn't a dependency.
 */
object NotesIcons {
    val Folder: ImageVector by lazy {
        icon(
            "Folder",
            "M9.17 6l2 2H20v10H4V6h5.17M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8" +
                "c0-1.1-.9-2-2-2h-8l-2-2z",
        )
    }

    val NewFolder: ImageVector by lazy {
        icon(
            "NewFolder",
            "M20 6h-8l-2-2H4c-1.11 0-1.99.89-1.99 2L2 18c0 1.11.89 2 2 2h16c1.11 0 2-.89 2-2V8c0-1.11-.89-2-2-2z" +
                "m0 12H4V6h5.17l2 2H20v10zm-8-4h2v2h2v-2h2v-2h-2v-2h-2v2h-2z",
        )
    }

    val PushPin: ImageVector by lazy {
        icon(
            "PushPin",
            "M16 9V4h1c.55 0 1-.45 1-1s-.45-1-1-1H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5c0 1.66-1.34 3-3 3v2h5.97v7l1 1 1-1v-7H19v-2" +
                "c-1.66 0-3-1.34-3-3z",
        )
    }

    val PushPinOutline: ImageVector by lazy {
        icon(
            "PushPinOutline",
            "M14 4v5c0 1.12.37 2.16 1 3H9c.65-.86 1-1.9 1-3V4h4m3-2H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5c0 1.66-1.34 3-3 3v2" +
                "h5.97v7l1 1 1-1v-7H19v-2c-1.66 0-3-1.34-3-3V4h1c.55 0 1-.45 1-1s-.45-1-1-1z",
        )
    }

    val Compose: ImageVector by lazy {
        icon(
            "Compose",
            "M5 19h1.42l9.78-9.78-1.42-1.42L5 17.58zM3 21v-4.25L16.2 3.58c.2-.18.42-.33.66-.43.25-.1.5-.15.77-.15s.53.05.78.15" +
                ".25.1.46.26.64.45l1.38 1.4c.2.18.34.4.43.65.1.25.15.5.15.75 0 .27-.05.52-.15.77-.1.25-.24.47-.43.66L7.25 21z",
        )
    }

    val Checklist: ImageVector by lazy {
        icon(
            "Checklist",
            "M22 7h-9v2h9V7zm0 8h-9v2h9v-2zM5.54 11L2 7.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 11z" +
                "m0 8L2 15.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 19z",
        )
    }

    private fun icon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black))
            .build()
}
