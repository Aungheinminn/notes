package com.aungheinmin.notes.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.aungheinmin.notes.R
import com.aungheinmin.notes.ui.theme.ButtonBlue
import com.aungheinmin.notes.ui.theme.LocalDarkTheme
import com.aungheinmin.notes.ui.theme.OnButtonBlue

private val MenuShape = RoundedCornerShape(24.dp)
private val ItemShape = RoundedCornerShape(16.dp)
private val MenuGap = 10.dp
private val ShadowRoom = 8.dp
private const val DISMISS_GRACE_MS = 300L

private class MenuItem(val icon: ImageVector, val label: String, val run: () -> Unit)

/**
 * The round button at the end of the bottom bar. A tap does the screen's main action straight away: a new note, or a
 * new label when [labelFirst]. Holding it, or sliding off it, opens a menu of both above it with the main action
 * nearest the finger. Like an iOS menu button, sliding onto an item and letting go picks it in one gesture, and
 * letting go anywhere else closes the menu; after a hold without sliding the menu stays open to be tapped. While it
 * is open the button shows an ×, and a tap on it only closes the menu.
 */
@Composable
fun NewMenuButton(
    size: Dp,
    onNewNote: () -> Unit,
    onNewLabel: () -> Unit,
    modifier: Modifier = Modifier,
    labelFirst: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val dismissedAt = remember { longArrayOf(0L) }
    var hovered by remember { mutableIntStateOf(-1) }
    val itemBounds = remember { arrayOfNulls<Rect>(2) }
    var buttonCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val haptics = rememberHaptics()
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 1.15f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    val note = MenuItem(NotesIcons.Compose, stringResource(R.string.new_note_row), onNewNote)
    val label = MenuItem(NotesIcons.TagPlus, stringResource(R.string.new_label_row), onNewLabel)
    val main = if (labelFirst) label else note
    // The menu opens upwards, so the main action goes last, right above the finger.
    val items = if (labelFirst) listOf(note, label) else listOf(label, note)
    val latestItems by rememberUpdatedState(items)
    val latestMain by rememberUpdatedState(main)
    val pick = { i: Int ->
        open = false
        latestItems[i].run()
    }
    val showMenu = {
        open = true
        haptics.play(Buzz.Heavy)
    }
    val moreOptions = stringResource(R.string.more_options)
    val description = if (open) stringResource(R.string.close_menu) else main.label

    BackHandler(enabled = open) { open = false }

    // Only the inner circle scales, so the menu anchored to this box stays put while the button grows.
    Box(
        modifier
            .size(size)
            .onGloballyPositioned { buttonCoords = it }
            .semantics {
                role = Role.Button
                contentDescription = description
                onClick { if (open) open = false else latestMain.run(); true }
                onLongClick(moreOptions) { open = true; true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // A tap on the button while the menu is open also counts as a tap outside it, which may have
                    // closed it already; that tap only closes the menu.
                    if (!open && SystemClock.uptimeMillis() - dismissedAt[0] < DISMISS_GRACE_MS) return@awaitEachGesture
                    pressed = true
                    haptics.play(Buzz.Tap)
                    val wasOpen = open
                    var menu = wasOpen
                    var moved = false
                    var released = false
                    while (true) {
                        val event = if (menu) {
                            awaitPointerEvent()
                        } else {
                            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitPointerEvent() }
                        }
                        if (event == null) {
                            menu = true
                            showMenu()
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            released = true
                            break
                        }
                        if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            if (!menu) {
                                menu = true
                                showMenu()
                            }
                        }
                        if (moved) {
                            val at = buttonCoords?.positionOnScreen()?.plus(change.position) ?: Offset.Unspecified
                            val next = itemBounds.indexOfFirst { it != null && at != Offset.Unspecified && it.contains(at) }
                            if (next != hovered && next >= 0) haptics.play(Buzz.Tick)
                            hovered = next
                        }
                        change.consume()
                    }
                    pressed = false
                    val hit = hovered
                    hovered = -1
                    // A cancelled gesture leaves any open menu open, so it can still be used by tapping.
                    if (!released) return@awaitEachGesture
                    when {
                        !menu -> latestMain.run()
                        moved && hit >= 0 -> pick(hit)
                        moved || wasOpen -> open = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(8.dp, CircleShape, ambientColor = ButtonBlue, spotColor = ButtonBlue)
                .clip(CircleShape)
                .background(ButtonBlue),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = open, animationSpec = tween(150), label = "icon") { showClose ->
                Icon(
                    if (showClose) NotesIcons.CloseBold else main.icon,
                    contentDescription = null,
                    tint = OnButtonBlue,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        NewMenuPopup(
            open = open,
            items = items,
            hovered = hovered,
            onBounds = { i, rect -> itemBounds[i] = rect },
            onPick = pick,
            onDismiss = {
                open = false
                dismissedAt[0] = SystemClock.uptimeMillis()
            },
        )
    }
}

@Composable
private fun NewMenuPopup(
    open: Boolean,
    items: List<MenuItem>,
    hovered: Int,
    onBounds: (Int, Rect) -> Unit,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    if (!visible.currentState && !visible.targetState) return
    val density = LocalDensity.current
    val room = with(density) { ShadowRoom.roundToPx() }
    val gap = with(density) { MenuGap.roundToPx() } - room
    val position = remember(gap, room) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ) = IntOffset(anchorBounds.right + room - popupContentSize.width, anchorBounds.top - gap - popupContentSize.height)
        }
    }
    // Not focusable, so a finger still down on the + keeps sending it moves after the menu appears; Back is handled
    // by the button instead.
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = false)) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(140)) + scaleIn(tween(180), initialScale = 0.85f, transformOrigin = TransformOrigin(1f, 1f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f)),
        ) {
            val colors = MaterialTheme.colorScheme
            val surface = if (LocalDarkTheme.current) colors.surfaceContainerHigh else colors.surfaceContainerLowest
            Column(
                Modifier
                    .padding(ShadowRoom)
                    .shadow(12.dp, MenuShape)
                    .background(surface, MenuShape)
                    .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.6f), MenuShape)
                    .padding(8.dp)
                    .width(IntrinsicSize.Max),
            ) {
                items.forEachIndexed { i, item ->
                    MenuRow(
                        item = item,
                        highlighted = i == hovered,
                        onClick = { onPick(i) },
                        modifier = Modifier.fillMaxWidth().onGloballyPositioned { onBounds(i, Rect(it.positionOnScreen(), it.size.toSize())) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, highlighted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .height(52.dp)
            .clip(ItemShape)
            .background(if (highlighted) colors.onSurface.copy(alpha = 0.08f) else colors.onSurface.copy(alpha = 0f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(item.icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Text(myanmarText(item.label), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
    }
}
