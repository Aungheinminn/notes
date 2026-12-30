package com.aungheinmin.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Lucide outline icons (ISC license), the set the mockups are drawn with: 24-unit paths stroked 2 wide with round
 * ends. Copied in as paths so no icon library is a dependency.
 */
object NotesIcons {
    val Back by lazy { outline("Back", "M20 12H4", "m10 6-6 6 6 6") }
    val Chevron by lazy { outline("Chevron", "m9 18 6-6-6-6") }
    val Up by lazy { outline("Up", "m18 15-6-6-6 6") }
    val Down by lazy { outline("Down", "m6 9 6 6 6-6") }
    val Check by lazy { outline("Check", "M20 6 9 17l-5-5") }
    val CheckBold by lazy { outline("CheckBold", "M20 6 9 17l-5-5", width = 3f) }
    val Close by lazy { outline("Close", "M18 6 6 18", "m6 6 12 12") }
    val CloseBold by lazy { outline("CloseBold", "M18 6 6 18", "m6 6 12 12", width = 3f) }
    val Plus by lazy { outline("Plus", "M5 12h14", "M12 5v14") }
    val Pencil by lazy {
        outline(
            "Pencil",
            "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32" +
                "a2 2 0 0 0 .83-.497z",
            "m15 5 4 4",
        )
    }
    val Tag by lazy {
        outline(
            "Tag",
            "M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414l8.704 8.704a2.426 2.426 0 0 0 " +
                "3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z",
            circle(7.5f, 7.5f, 0.5f),
            filled = setOf(1),
        )
    }
    val TagPlus by lazy {
        outline(
            "TagPlus",
            "M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414l8.704 8.704a2.426 2.426 0 0 0 " +
                "3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z",
            "M9 6v6",
            "M6 9h6",
        )
    }
    val Search by lazy { outline("Search", circle(11f, 11f, 8f), "m21 21-4.3-4.3", width = 2.3f) }
    val Palette by lazy {
        outline(
            "Palette",
            "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z",
            circle(13.5f, 6.5f, 0.5f),
            circle(17.5f, 10.5f, 0.5f),
            circle(6.5f, 12.5f, 0.5f),
            circle(8.5f, 7.5f, 0.5f),
            filled = setOf(1, 2, 3, 4),
        )
    }

    val Settings by lazy {
        outline(
            "Settings",
            "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38" +
                "a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38" +
                "a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18" +
                "a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08" +
                "a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08" +
                "a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
            circle(12f, 12f, 3f),
        )
    }

    private const val FOLDER =
        "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13" +
            "a2 2 0 0 0 2 2Z"
    val Folder by lazy { outline("Folder", FOLDER) }
    val NewFolder by lazy { outline("NewFolder", FOLDER, "M12 10v6", "M9 13h6") }
    val MoveToFolder by lazy { outline("MoveToFolder", FOLDER, "M8 13h7", "m12 10 3 3-3 3") }

    val Compose by lazy {
        outline(
            "Compose",
            "M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7",
            "M18.375 2.625a1 1 0 0 1 3 3l-9.013 9.014a2 2 0 0 1-.853.505l-2.873.84a.5.5 0 0 1-.62-.62l.84-2.873" +
                "a2 2 0 0 1 .506-.852z",
        )
    }

    val Delete by lazy {
        outline(
            "Delete",
            "M3 6h18",
            "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6",
            "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2",
            "M10 11v6",
            "M14 11v6",
        )
    }

    val Lock by lazy { outline("Lock", "M6 11h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2z", "M8 11V7a4 4 0 0 1 8 0v4") }
    val Unlock by lazy { outline("Unlock", "M6 11h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2z", "M8 11V7a4 4 0 0 1 7.9-1") }
    val Key by lazy { outline("Key", circle(7.5f, 15.5f, 4.5f), "m21 2-9.6 9.6", "m15.5 7.5 3 3L22 7l-3-3") }
    val Backspace by lazy { outline("Backspace", "M21 5H9l-6 7 6 7h12z", "m12 9 6 6", "m18 9-6 6") }
    val Fingerprint by lazy {
        outline(
            "Fingerprint",
            "M12 10a2 2 0 0 0-2 2c0 1.02-.1 2.51-.26 4",
            "M14 13.12c0 2.38 0 6.38-1 8.88",
            "M17.29 21.02c.12-.6.43-2.3.5-3.02",
            "M2 12a10 10 0 0 1 18-6",
            "M2 16h.01",
            "M21.8 16c.2-2 .131-5.354 0-6",
            "M5 19.5C5.5 18 6 15 6 12a6 6 0 0 1 .34-2",
            "M8.65 22c.21-.66.45-1.32.57-2",
            "M9 6.8a6 6 0 0 1 9 5.2v2",
        )
    }
    val Restore by lazy { outline("Restore", "M3 12a9 9 0 1 0 3-6.7L3 8", "M3 3v5h5") }

    private const val PIN_HEAD =
        "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76" +
            "a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4" +
            "a1 1 0 0 1 1 1z"
    val PushPinOutline by lazy { outline("PushPinOutline", "M12 17v5", PIN_HEAD) }
    val PushPin by lazy { outline("PushPin", "M12 17v5", PIN_HEAD, filled = setOf(1)) }

    private const val STAR = "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01z"
    val Star by lazy { outline("Star", STAR) }
    val StarFilled by lazy { outline("StarFilled", STAR, filled = setOf(0)) }

    val Share by lazy {
        outline(
            "Share",
            circle(18f, 5f, 3f),
            circle(6f, 12f, 3f),
            circle(18f, 19f, 3f),
            "m8.59 13.51 6.83 3.98",
            "m15.41 6.51-6.82 3.98",
        )
    }

    val Undo by lazy { outline("Undo", "M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5a5.5 5.5 0 0 1-5.5 5.5H11") }
    val Redo by lazy { outline("Redo", "m15 14 5-5-5-5", "M20 9H9.5A5.5 5.5 0 0 0 4 14.5A5.5 5.5 0 0 0 9.5 20H13") }

    val Checklist by lazy { outline("Checklist", "m3 7 2 2 4-4", "m3 17 2 2 4-4", "M13 6h8", "M13 12h8", "M13 18h8") }
    val Table by lazy {
        outline("Table", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M3 9h18", "M3 15h18", "M12 3v18")
    }

    val Wallet by lazy {
        outline(
            "Wallet",
            "M19 7V4a1 1 0 0 0-1-1H5a2 2 0 0 0 0 4h15a1 1 0 0 1 1 1v4h-3a2 2 0 0 0 0 4h3a1 1 0 0 0 1-1v-2a1 1 0 0 0-1-1",
            "M3 5v14a2 2 0 0 0 2 2h15a1 1 0 0 0 1-1v-4",
        )
    }

    /** The editor toolbar's drawing button. */
    val Nib by lazy {
        outline(
            "Nib",
            "M15.707 21.293a1 1 0 0 1-1.414 0l-1.586-1.586a1 1 0 0 1 0-1.414l5.586-5.586a1 1 0 0 1 1.414 0l1.586 1.586" +
                "a1 1 0 0 1 0 1.414z",
            "m18 13-1.375-6.874a1 1 0 0 0-.746-.776L3.235 2.028a1 1 0 0 0-1.207 1.207L5.35 15.879a1 1 0 0 0 .776.746L13 18",
            "m2.3 2.3 7.286 7.286",
            circle(11f, 11f, 2f),
        )
    }

    val Pen by lazy {
        outline(
            "Pen",
            "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622" +
                "l4.353-1.32a2 2 0 0 0 .83-.497z",
        )
    }
    val Marker by lazy { outline("Marker", "m9 11-6 6v3h9l3-3", "m22 12-4.6 4.6a2 2 0 0 1-2.8 0l-5.2-5.2a2 2 0 0 1 0-2.8L14 4") }
    val Eraser by lazy {
        outline(
            "Eraser",
            "M21 21H8a2 2 0 0 1-1.42-.587l-3.994-3.999a2 2 0 0 1 0-2.828l10-10a2 2 0 0 1 2.829 0l5.999 6" +
                "a2 2 0 0 1 0 2.828L12.834 21",
            "m5.082 11.09 8.828 8.828",
        )
    }

    val ListBulleted by lazy { outline("ListBulleted", "M3 6h.01", "M3 12h.01", "M3 18h.01", "M8 6h13", "M8 12h13", "M8 18h13") }
    val ListDashed by lazy { outline("ListDashed", "M3 6h4", "M3 12h4", "M3 18h4", "M11 6h10", "M11 12h10", "M11 18h10") }
    val ListNumbered by lazy {
        outline("ListNumbered", "M10 12h11", "M10 18h11", "M10 6h11", "M4 10h2", "M4 6h1v4", "M6 18H4c0-1 2-2 2-3s-1-1.5-2-1")
    }
    val Quote by lazy { outline("Quote", "M17 6H3", "M21 12H8", "M21 18H8", "M3 12v6") }
    val Indent by lazy { outline("Indent", "M21 5H11", "M21 12H11", "M21 19H11", "m3 8 4 4-4 4") }
    val Outdent by lazy { outline("Outdent", "M21 5H11", "M21 12H11", "M21 19H11", "m7 8-4 4 4 4") }

    private fun circle(cx: Float, cy: Float, r: Float): String =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    /** [filled] are the indexes of [paths] that are also filled, as the pinned pin is. */
    private fun outline(name: String, vararg paths: String, width: Float = 2f, filled: Set<Int> = emptySet()): ImageVector {
        val builder = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        paths.forEachIndexed { i, data ->
            builder.addPath(
                pathData = addPathNodes(data),
                fill = if (i in filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }
}
