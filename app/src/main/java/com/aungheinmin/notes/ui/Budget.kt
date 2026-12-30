package com.aungheinmin.notes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.ItemPay
import com.aungheinmin.notes.data.KashyException
import com.aungheinmin.notes.data.KashyState
import com.aungheinmin.notes.data.KashyWallet
import com.aungheinmin.notes.data.PaidItem
import com.aungheinmin.notes.data.Payment
import com.aungheinmin.notes.data.budgetTotals
import com.aungheinmin.notes.data.formatKyat
import com.aungheinmin.notes.data.newUid
import com.aungheinmin.notes.data.parseKyat
import java.io.Serializable

/** The budget sheet showing over the editor. Serializable so it is still there after a rotation. */
sealed interface BudgetSheet : Serializable {
    data object Amount : BudgetSheet
    data object GetKashy : BudgetSheet
    data object Payments : BudgetSheet

    /**
     * An expense being added, or edited when [editing]. A new one has its [uid] from the start, so saving again after a
     * failure can't add it twice. [itemLine] and [itemName] are the checklist item it was added from, if any.
     */
    data class Expense(
        val uid: String,
        val editing: Boolean,
        val name: String,
        val amount: Long,
        val walletUid: String?,
        val itemLine: Int?,
        val itemName: String?,
    ) : BudgetSheet {
        val item: PaidItem? get() = if (itemLine != null && itemName != null) PaidItem(itemLine, itemName) else null
    }
}

fun newExpense(item: PaidItem?) = BudgetSheet.Expense(newUid(), false, item?.name.orEmpty(), 0, null, item?.line, item?.name)

fun editExpense(p: Payment) = BudgetSheet.Expense(p.uid, true, p.name, p.amount, p.walletUid, null, null)

/** Digits of one width, so amounts line up and don't shift as they change. */
private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val ItemPayEnd = 14.dp
private val ItemPayPadding = 11.dp
private val ItemPayStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun itemPayStyle(): TextStyle = MaterialTheme.typography.labelLarge.merge(ItemPayStyle).tabular()

/** How far from the right edge of the note its text has to stop to leave the controls of [pays] free; [width] is the note's. */
@Composable
fun itemPayRoom(pays: List<ItemPay>, width: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val style = itemPayStyle()
    val add = stringResource(R.string.budget_item_add)
    val density = LocalDensity.current
    // Counted in every note with a budget, so the text doesn't shift when the last unpaid item is ticked.
    val texts = remember(pays, add) { pays.mapNotNull { it.paid }.distinct().map(::formatKyat) + add }
    val widest = remember(texts, style, density, measurer) { texts.maxOf { measurer.measure(it, style, maxLines = 1).size.width } }
    val room = with(density) { widest.toDp() } + ItemPayPadding * 2 + ItemPayEnd + 6.dp
    return room.coerceAtLeast(84.dp).coerceAtMost(width * 0.45f)
}

/** The control at the right of a checklist item: + Add, or what was paid for it. [room] is what [itemPayRoom] gave. */
@Composable
fun ItemPayButton(pay: ItemPay, room: Dp, height: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val paid = pay.paid?.let(::formatKyat)
    val description = "${pay.name}: ${paid ?: stringResource(R.string.add_expense)}"
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .height(height)
            .widthIn(max = room)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(end = ItemPayEnd),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier
                .heightIn(min = 30.dp)
                .then(
                    if (paid == null) {
                        Modifier.background(colors.primary.copy(alpha = 0.16f).compositeOver(colors.background), CircleShape)
                            .padding(horizontal = ItemPayPadding)
                    } else {
                        Modifier.padding(horizontal = 6.dp)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                paid ?: stringResource(R.string.budget_item_add),
                style = itemPayStyle(),
                color = if (paid == null) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

@Composable
private fun leftText(left: Long): String =
    if (left < 0) stringResource(R.string.budget_over, formatKyat(-left)) else stringResource(R.string.budget_left, formatKyat(left))

/** What is left of the budget, over the toolbar. Without Kashy, or when it can't be read, it says so instead. */
@Composable
fun BudgetBar(
    budget: Long,
    state: KashyState,
    onPayments: () -> Unit,
    onExpense: () -> Unit,
    onGetKashy: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val totals = (state as? KashyState.Ready)?.let { budgetTotals(budget, it.payments) }
    val open = if (totals != null) {
        Modifier.clickable(onClickLabel = stringResource(R.string.payments), role = Role.Button, onClick = onPayments)
    } else {
        Modifier
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .floatingPill(RoundedCornerShape(18.dp))
            .then(open)
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (totals != null) leftText(totals.left) else stringResource(R.string.budget_total, formatKyat(budget)),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold).tabular(),
                    color = if (totals?.over == true) colors.error else colors.onSurface,
                )
                Text(
                    when {
                        totals != null -> stringResource(R.string.budget_spent_of, formatKyat(totals.spent), formatKyat(budget))
                        state == KashyState.Missing -> stringResource(R.string.get_kashy_to_track)
                        else -> stringResource(R.string.kashy_unreachable)
                    },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.onSurfaceVariant,
                )
            }
            when {
                totals != null -> BarButton(stringResource(R.string.budget_expense), stringResource(R.string.add_expense), onExpense)
                state == KashyState.Missing -> stringResource(R.string.get_kashy).let { BarButton(it, it, onGetKashy) }
                else -> stringResource(R.string.retry).let { BarButton(it, it, onRetry) }
            }
        }
        if (totals != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(colors.onSurfaceVariant.copy(alpha = 0.28f)),
            ) {
                Box(Modifier.fillMaxWidth(totals.progress).fillMaxHeight().background(if (totals.over) colors.error else colors.primary, CircleShape))
            }
        }
    }
}

@Composable
private fun BarButton(text: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetFrame(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp).semantics { heading() },
            )
            content()
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    controller: PlatformTextInputController,
    onDone: () -> Unit,
    amount: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val style = if (amount) {
                MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodyLarge
            }
            if (amount && value.isEmpty()) Text("0", style = style, color = colors.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {})
            PlatformTextInput(
                value = value,
                onValueChange = onChange,
                textStyle = style.copy(color = colors.onSurface),
                cursorColor = colors.primary,
                wrap = !amount,
                amount = amount,
                label = label,
                onImeAction = onDone,
                onFocusChange = { focused = it },
                controller = controller,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (focused) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 12.dp)
                .offset(y = (-8).dp)
                .background(colors.surfaceContainerLow)
                .padding(horizontal = 4.dp)
                // The field itself carries it for TalkBack.
                .clearAndSetSemantics {},
        )
    }
}

@Composable
private fun ErrorText(@StringRes error: Int?) {
    if (error == null) return
    Text(
        stringResource(error),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun SheetButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) { Text(text) }
}

@Composable
private fun SheetTextButton(text: String, color: Color = MaterialTheme.colorScheme.primary, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
        Text(text, color = if (enabled) color else color.copy(alpha = 0.38f))
    }
}

@Composable
private fun FocusOnOpen(controller: PlatformTextInputController) {
    LaunchedEffect(Unit) {
        // The sheet's window attaches the field after the first frame.
        withFrameNanos {}
        controller.focus()
    }
}

/** Sets the budget; [budget] is the one there is, or 0. */
@Composable
fun BudgetAmountSheet(budget: Long, onSave: (Long) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(if (budget > 0) formatKyat(budget) else "") }
    val input = remember { PlatformTextInputController() }
    val amount = parseKyat(typed)
    val save = { if (amount > 0) onSave(amount) }
    SheetFrame(stringResource(R.string.budget), onDismiss) {
        FocusOnOpen(input)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(stringResource(R.string.amount_kyat), typed, { typed = it }, input, onDone = save, amount = true)
            Text(
                stringResource(R.string.budget_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SheetButton(stringResource(R.string.save), enabled = amount > 0, onClick = save)
            if (budget > 0) SheetTextButton(stringResource(R.string.remove_budget), MaterialTheme.colorScheme.error, onClick = onRemove)
        }
    }
}

@Composable
fun GetKashySheet(onGet: () -> Unit, onDismiss: () -> Unit) {
    SheetFrame(stringResource(R.string.kashy_title), onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.kashy_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SheetButton(stringResource(R.string.get_kashy), onClick = onGet)
            SheetTextButton(stringResource(R.string.not_now), onClick = onDismiss)
        }
    }
}

/**
 * Adds or edits an expense. The wallets are read as it opens; it starts on the payment's own, or else on [lastWallet],
 * or else on the one Kashy is on. While [busy] nothing can be pressed twice, and an [error] leaves what was typed.
 */
@Composable
fun ExpenseSheet(
    expense: BudgetSheet.Expense,
    loadWallets: suspend () -> List<KashyWallet>,
    lastWallet: String?,
    busy: Boolean,
    @StringRes error: Int?,
    onSave: (name: String, amount: Long, walletUid: String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shownAmount = if (expense.amount > 0) formatKyat(expense.amount) else ""
    var typed by rememberSaveable(expense.uid) { mutableStateOf(shownAmount) }
    var name by rememberSaveable(expense.uid) { mutableStateOf(expense.name) }
    var walletUid by rememberSaveable(expense.uid) { mutableStateOf(expense.walletUid) }
    var wallets by remember { mutableStateOf<List<KashyWallet>?>(null) }
    var walletsFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        walletsFailed = false
        try {
            val found = loadWallets()
            wallets = found
            if (found.none { it.uid == walletUid }) {
                walletUid = (found.firstOrNull { it.uid == lastWallet } ?: found.firstOrNull { it.selected } ?: found.firstOrNull())?.uid
            }
        } catch (e: KashyException) {
            walletsFailed = true
        }
    }
    val amountInput = remember { PlatformTextInputController() }
    val nameInput = remember { PlatformTextInputController() }
    // An amount left as it was keeps any fraction the field can't show.
    val amount = if (typed == shownAmount) expense.amount else parseKyat(typed)
    val wallet = wallets?.firstOrNull { it.uid == walletUid }
    val ready = amount > 0 && wallet != null && !busy
    val save = { if (ready && wallet != null) onSave(name, amount, wallet.uid) }

    SheetFrame(stringResource(if (expense.editing) R.string.edit_expense else R.string.add_expense), onDismiss) {
        FocusOnOpen(amountInput)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(stringResource(R.string.amount_kyat), typed, { typed = it }, amountInput, onDone = save, amount = true)
            Field(stringResource(R.string.expense_for), name, { name = it }, nameInput, onDone = save)
            when {
                walletsFailed -> {
                    ErrorText(R.string.kashy_unreachable)
                    SheetTextButton(stringResource(R.string.retry)) { attempt++ }
                }
                wallets?.isEmpty() == true -> ErrorText(R.string.kashy_no_wallet)
                else -> WalletPicker(wallets.orEmpty(), wallet) { walletUid = it }
            }
            ErrorText(error)
            SheetButton(stringResource(R.string.save), enabled = ready, onClick = save)
            if (expense.editing) {
                SheetTextButton(stringResource(R.string.delete), MaterialTheme.colorScheme.error, enabled = !busy, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun WalletPicker(wallets: List<KashyWallet>, selected: KashyWallet?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.kashy_wallet), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box {
            Row(
                Modifier
                    .heightIn(min = 44.dp)
                    .widthIn(max = 220.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = wallets.isNotEmpty(), role = Role.DropdownList) { open = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    myanmarText(selected?.title.orEmpty()),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(NotesIcons.Down, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            val check: @Composable () -> Unit = {
                Icon(NotesIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                wallets.forEach { wallet ->
                    DropdownMenuItem(
                        text = { Text(myanmarText(wallet.title)) },
                        trailingIcon = if (wallet == selected) check else null,
                        onClick = {
                            open = false
                            onSelect(wallet.uid)
                        },
                    )
                }
            }
        }
    }
}

private val KashyWallet.title: String get() = "$emoji $name".trim()

/** Every payment of the note, oldest first. [payments] is null while Kashy can't be read. */
@Composable
fun PaymentsSheet(
    budget: Long,
    payments: List<Payment>?,
    onOpen: (Payment) -> Unit,
    onAdd: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SheetFrame(stringResource(R.string.payments), onDismiss) {
        if (payments == null) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ErrorText(R.string.kashy_unreachable)
                SheetButton(stringResource(R.string.retry), onClick = onRetry)
            }
            return@SheetFrame
        }
        if (payments.isEmpty()) {
            Text(
                stringResource(R.string.no_payments),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        payments.forEachIndexed { i, payment ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = colors.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = stringResource(R.string.edit_expense), role = Role.Button) { onOpen(payment) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    myanmarText(payment.name.ifBlank { stringResource(R.string.expense) }),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text("−${formatKyat(payment.amount)}", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium).tabular())
                Icon(NotesIcons.Chevron, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
        val totals = budgetTotals(budget, payments)
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val style = MaterialTheme.typography.bodyMedium.tabular()
            Text(stringResource(R.string.budget_spent), style = style, color = colors.onSurfaceVariant)
            Text(formatKyat(totals.spent), style = style, color = colors.onSurfaceVariant)
        }
        Text(
            leftText(totals.left),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold).tabular(),
            color = if (totals.over) colors.error else colors.onSurface,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp),
        )
        Column(Modifier.padding(horizontal = 20.dp)) { SheetButton(stringResource(R.string.budget_expense), onClick = onAdd) }
    }
}
