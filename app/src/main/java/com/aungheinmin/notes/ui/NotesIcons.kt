package com.aungheinmin.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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

    val Undo: ImageVector by lazy {
        icon(
            "Undo",
            "M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5" +
                "l2.37-.78C21.08 11.03 17.15 8 12.5 8z",
        )
    }

    val Redo: ImageVector by lazy {
        icon(
            "Redo",
            "M18.4 10.6C16.55 8.99 14.15 8 11.5 8c-4.65 0-8.58 3.03-9.96 7.22L3.9 16c1.05-3.19 4.05-5.5 7.6-5.5 1.95 0 3.73.72" +
                " 5.12 1.88L13 16h9V7l-3.6 3.6z",
        )
    }

    val ListBulleted: ImageVector by lazy {
        icon(
            "ListBulleted",
            "M4 10.5c-.83 0-1.5.67-1.5 1.5s.67 1.5 1.5 1.5 1.5-.67 1.5-1.5-.67-1.5-1.5-1.5zm0-6c-.83 0-1.5.67-1.5 1.5" +
                "S3.17 7.5 4 7.5 5.5 6.83 5.5 6 4.83 4.5 4 4.5zm0 12c-.83 0-1.5.68-1.5 1.5s.68 1.5 1.5 1.5 1.5-.68 1.5-1.5" +
                "-.67-1.5-1.5-1.5zM7 19h14v-2H7v2zm0-6h14v-2H7v2zm0-8v2h14V5H7z",
        )
    }

    val ListDashed: ImageVector by lazy {
        icon("ListDashed", "M2.5 5h3v2h-3zM2.5 11h3v2h-3zM2.5 17h3v2h-3zM7 5h14v2H7zM7 11h14v2H7zM7 17h14v2H7z")
    }

    val ListNumbered: ImageVector by lazy {
        icon(
            "ListNumbered",
            "M2 17h2v.5H3v1h1v.5H2v1h3v-4H2v1zm1-9h1V4H2v1h1v3zm-1 3h1.8L2 13.1v.9h3v-1H3.2L5 10.9V10H2v1zm5-6v2h14V5H7z" +
                "m0 14h14v-2H7v2zm0-6h14v-2H7v2z",
        )
    }

    val Indent: ImageVector by lazy {
        icon("Indent", "M3 21h18v-2H3v2zM3 8v8l4-4-4-4zm8 9h10v-2H11v2zM3 3v2h18V3H3zm8 6h10V7H11v2zm0 4h10v-2H11v2z")
    }

    val Outdent: ImageVector by lazy {
        icon("Outdent", "M11 17h10v-2H11v2zm-8-5l4 4V8l-4 4zm0 9h18v-2H3v2zM3 3v2h18V3H3zm8 6h10V7H11v2zm0 4h10v-2H11v2z")
    }

    val Quote: ImageVector by lazy {
        icon("Quote", "M6 17h3l2-4V7H5v6h3zm8 0h3l2-4V7h-6v6h3z")
    }

    val Table: ImageVector by lazy {
        icon(
            "Table",
            "M3 3h18v18H3V3zm2 2v5h6V5H5zm8 0v5h6V5h-6zm-8 7v7h6v-7H5zm8 0v7h6v-7h-6z",
            evenOdd = true,
        )
    }

    val Pen: ImageVector by lazy {
        icon(
            "Pen",
            "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04c.39-.39.39-1.02 0-1.41l-2.34-2.34" +
                "c-.39-.39-1.02-.39-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z",
        )
    }

    val Marker: ImageVector by lazy {
        icon(
            "Marker",
            "M7 14c-1.66 0-3 1.34-3 3 0 1.31-1.16 2-2 2 .92 1.22 2.49 2 4 2 2.21 0 4-1.79 4-4 0-1.66-1.34-3-3-3z" +
                "m13.71-9.37l-1.34-1.34c-.39-.39-1.02-.39-1.41 0L9 12.25 11.75 15l8.96-8.96c.39-.39.39-1.03 0-1.41z",
        )
    }

    val Eraser: ImageVector by lazy {
        outline(
            "Eraser",
            "M21 21H8a2 2 0 0 1-1.42-.587l-3.994-3.999a2 2 0 0 1 0-2.828l10-10a2 2 0 0 1 2.829 0l5.999 6" +
                "a2 2 0 0 1 0 2.828L12.834 21M5.082 11.09l8.828 8.828",
        )
    }

    private fun outline(name: String, pathData: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(pathData),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    private fun icon(name: String, pathData: String, evenOdd: Boolean = false): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(pathData),
                fill = SolidColor(Color.Black),
                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            )
            .build()
}
