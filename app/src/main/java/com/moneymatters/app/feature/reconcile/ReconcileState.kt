package com.moneymatters.app.feature.reconcile

import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.parseRupees
import com.moneymatters.app.core.money.parseUnits
import com.moneymatters.app.core.reconcile.DepositView
import com.moneymatters.app.core.reconcile.DifferenceReason
import com.moneymatters.app.core.reconcile.ReconcileView
import com.moneymatters.app.core.reconcile.UnitsView
import com.moneymatters.app.core.reconcile.likelyTicks
import com.moneymatters.app.core.reconcile.reasonsFor

/** A statement balance as typed. A leading minus is allowed because an account can be overdrawn, or a card overpaid. */
fun parseSignedRupees(text: String): Paise? {
    val t = text.trim()
    val negative = t.startsWith("-") || t.startsWith("−")
    val amount = parseRupees(if (negative) t.drop(1).trim() else t) ?: return null
    return if (negative) -amount else amount
}

/** What the page shows for an account checked by its balance: a bank, card, cash, loan, EPF or PPF. */
data class ReconcileScreenState(
    val view: ReconcileView,
    val statementText: String,
    val ticked: Set<String>,
    val pickedReason: DifferenceReason? = null,
) {
    val statement: Paise? get() = parseSignedRupees(statementText)
    val difference: Paise? get() = statement?.let { view.difference(it, ticked) }
    val matches: Boolean get() = difference == Paise.Zero
    val canFinish: Boolean get() = matches
    val leftOut: Int get() = view.lines.count { it.transactionId !in ticked }
    val reasons: List<DifferenceReason> get() = difference?.takeIf { it != Paise.Zero }?.let { reasonsFor(view, it) }.orEmpty()

    /** The picked reason, while it can still explain the difference. */
    val reason: DifferenceReason? get() = pickedReason?.takeIf { it in reasons }
}

/** The entries ticked for a typed balance: the app's best match, except where the investor said otherwise. */
fun tickedFor(view: ReconcileView, statement: Paise?, choices: Map<String, Boolean>): Set<String> {
    val likely = statement?.let { likelyTicks(view, it) } ?: view.lines.map { it.transactionId }.toSet()
    return view.lines.map { it.transactionId }.filter { choices[it] ?: (it in likely) }.toSet()
}

/** Which figure a deposit's statement gives. */
enum class DepositFigure(val label: String) { Value("Value"), Interest("Interest so far") }

data class DepositCheckState(val view: DepositView, val text: String, val figure: DepositFigure) {
    /** What the deposit is worth by the statement, principal included. */
    val value: Paise? get() = parseRupees(text)?.let { if (figure == DepositFigure.Interest) view.principal + it else it }

    /** What confirming books as interest. */
    val toBook: Paise? get() = value?.let { it - view.booked }

    /** How far the statement is from what the app worked out. */
    val offBy: Paise? get() = value?.let { it - view.expected }
    val error: String? get() = when {
        text.isBlank() -> null
        value == null -> "Enter an amount"
        value!! < view.principal -> "That is less than you deposited. If this is the interest, choose Interest so far."
        else -> null
    }
    val canFinish: Boolean get() = value != null && error == null
}

data class UnitsCheckState(val view: UnitsView, val text: String) {
    val units: Units? get() = parseUnits(text)

    /** Positive when the statement holds more than the books, in millionths of a unit. */
    val offBy: Long? get() = units?.let { it.micro - view.units.micro }
    val canFinish: Boolean get() = offBy == 0L
}
