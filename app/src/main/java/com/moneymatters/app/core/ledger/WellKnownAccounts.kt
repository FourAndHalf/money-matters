package com.moneymatters.app.core.ledger

/** Where uncategorized money waits (P06's suspense inbox). Month-end close needs it empty. */
const val SUSPENSE_ACCOUNT = "Suspense"

/** Every realized gain or loss. Short or long term, and equity or not, are worked out from the lots sold, never from the category. */
const val CAPITAL_GAINS_ACCOUNT = "Income:Capital Gains"

/** How a reversal's memo starts; the reversed entry's id follows, up to a colon. */
const val REVERSAL_MEMO = "Reversal of "

/** Assets that hold money and have no terms behind them, so what they are can be corrected at any time. */
val PLAIN_KINDS = setOf(AccountKind.Bank, AccountKind.Cash, AccountKind.Broker)
