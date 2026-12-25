package com.moneymatters.app.core.ledger

/** Where uncategorized money waits (P06's suspense inbox). Month-end close needs it empty. */
const val SUSPENSE_ACCOUNT = "Suspense"

/** Every realized gain or loss. Short or long term, and equity or not, are worked out from the lots sold, never from the category. */
const val CAPITAL_GAINS_ACCOUNT = "Income:Capital Gains"
