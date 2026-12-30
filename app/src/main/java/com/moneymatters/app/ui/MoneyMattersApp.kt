package com.moneymatters.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.RestateKind
import com.moneymatters.app.core.invest.TradeSide
import com.moneymatters.app.feature.accounts.AccountLedgerScreen
import com.moneymatters.app.feature.accounts.AccountsScreen
import com.moneymatters.app.feature.accounts.AddAccountScreen
import com.moneymatters.app.feature.accounts.EditCardScreen
import com.moneymatters.app.feature.books.BooksState
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.feature.budgets.NumbersViewModel
import com.moneymatters.app.feature.close.CleanStartScreen
import com.moneymatters.app.feature.close.CleanStartViewModel
import com.moneymatters.app.feature.close.CloseScreen
import com.moneymatters.app.feature.close.CloseViewModel
import com.moneymatters.app.feature.dashboard.NeedsYouItem
import com.moneymatters.app.feature.dashboard.NeedsYouTarget
import com.moneymatters.app.feature.dashboard.HomeScreen
import com.moneymatters.app.feature.dashboard.needsYouItems
import com.moneymatters.app.feature.invest.ActionScreen
import com.moneymatters.app.feature.invest.AddInvestmentScreen
import com.moneymatters.app.feature.invest.AllotScreen
import com.moneymatters.app.feature.invest.DepositCloseScreen
import com.moneymatters.app.feature.invest.DepositDetailScreen
import com.moneymatters.app.feature.invest.DepositScreen
import com.moneymatters.app.feature.invest.DividendScreen
import com.moneymatters.app.feature.invest.GainsScreen
import com.moneymatters.app.feature.invest.HoldingDetailScreen
import com.moneymatters.app.feature.invest.HoldingEditScreen
import com.moneymatters.app.feature.invest.InvestScreen
import com.moneymatters.app.feature.invest.InvestState
import com.moneymatters.app.feature.invest.InvestViewModel
import com.moneymatters.app.feature.invest.PriceScreen
import com.moneymatters.app.feature.invest.PricesScreen
import com.moneymatters.app.feature.invest.SipDetailScreen
import com.moneymatters.app.feature.invest.SipFormScreen
import com.moneymatters.app.feature.invest.TradeScreen
import com.moneymatters.app.feature.kuri.KuriViewModel
import com.moneymatters.app.feature.loans.LoansViewModel
import com.moneymatters.app.feature.market.MarketScreen
import com.moneymatters.app.feature.market.MarketViewModel
import com.moneymatters.app.feature.market.rememberNotificationPermissionRequest
import com.moneymatters.app.feature.quickadd.QuickAddPrefs
import com.moneymatters.app.feature.quickadd.QuickAddScreen
import com.moneymatters.app.feature.quickadd.postedMessage
import com.moneymatters.app.feature.quickadd.QuickAddViewModel
import com.moneymatters.app.feature.reconcile.ReconcileScreen
import com.moneymatters.app.feature.reconcile.ReconcileViewModel
import com.moneymatters.app.feature.recurring.RecurringViewModel
import com.moneymatters.app.feature.reports.ReportsViewModel
import com.moneymatters.app.feature.settings.MoreScreen
import com.moneymatters.app.feature.settings.MoreSection
import com.moneymatters.app.feature.settings.MoreSectionScreen
import com.moneymatters.app.feature.settings.NumberFormat
import com.moneymatters.app.feature.settings.SettingsScreen
import com.moneymatters.app.feature.settings.SettingsViewModel
import com.moneymatters.app.feature.transactions.EditEntryScreen
import com.moneymatters.app.feature.transactions.TransactionDetailScreen
import com.moneymatters.app.feature.transactions.TransactionsScreen
import com.moneymatters.app.feature.transactions.TransactionsState
import com.moneymatters.app.feature.transactions.TxnRequest
import com.moneymatters.app.feature.transactions.TxnStatus
import com.moneymatters.app.feature.widget.LaunchTarget
import com.moneymatters.app.ui.components.CircularReveal
import com.moneymatters.app.ui.components.EntranceHost
import com.moneymatters.app.ui.components.LocalSharedRoute
import com.moneymatters.app.ui.components.MoneyBottomBar
import com.moneymatters.app.ui.components.NavItem
import com.moneymatters.app.ui.components.QuickAddFab
import com.moneymatters.app.ui.components.SharedRoute
import com.moneymatters.app.ui.components.ToastHost
import com.moneymatters.app.ui.components.ToastState
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.LocalCompactNumbers
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate

private val Tabs = listOf(
    NavItem("Home", MoneyIcons.Home),
    NavItem("Txns", MoneyIcons.Transactions),
    NavItem("Accounts", MoneyIcons.Accounts),
    NavItem("Invest", MoneyIcons.Invest),
    NavItem("More", MoneyIcons.More),
)

private const val HOME_TAB = 0
private const val TXNS_TAB = 1
private const val ACCOUNTS_TAB = 2
private const val INVEST_TAB = 3

private enum class InvestOverlay { Trade, Price, Dividend, Action, Allot, NewDeposit, CloseDeposit, NewSip, Add, EditHolding, EditDeposit, EditSip }

/** [fromFab] pages open out of the + button and close back into it. */
private sealed class AppRoute(val depth: Int, val isModal: Boolean = false, val fromFab: Boolean = false) {
    data object Tabs : AppRoute(depth = 0)
    data class More(val section: MoreSection) : AppRoute(depth = 1)
    data object Settings : AppRoute(depth = 1)
    data object Close : AppRoute(depth = 2)
    data class TransactionDetail(val id: String) : AppRoute(depth = 1)
    data class AccountLedger(val id: String) : AppRoute(depth = 1)
    data class Reconcile(val accountId: String) : AppRoute(depth = 3)
    data object CleanStart : AppRoute(depth = 3)
    data class HoldingDetail(val id: String) : AppRoute(depth = 1)
    data class DepositDetail(val id: String) : AppRoute(depth = 1)
    data class SipDetail(val id: String) : AppRoute(depth = 1)
    data object Prices : AppRoute(depth = 1)
    data object Gains : AppRoute(depth = 1)
    data object Markets : AppRoute(depth = 1)
    data object QuickAdd : AppRoute(depth = 4, isModal = true, fromFab = true)
    data object EditEntry : AppRoute(depth = 3, isModal = true)
    data object AddAccount : AppRoute(depth = 3, isModal = true, fromFab = true)
    data object EditCard : AppRoute(depth = 3, isModal = true)
    data class InvestModal(val overlay: InvestOverlay) : AppRoute(depth = 3, isModal = true, fromFab = overlay == InvestOverlay.Add)
}

/** How far the page underneath steps back, and how much it dims, while another opens over it. */
private const val RECEDE_SCALE = 0.94f
private const val RECEDE_ALPHA = 0.45f

/** App shell: canvas, current tab, Quick Add and the floating bottom bar. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MoneyMattersApp(books: BooksState, quickAdd: QuickAddViewModel, quickAddPrefs: QuickAddPrefs, settings: SettingsViewModel, invest: InvestViewModel, closeModel: CloseViewModel, launchTarget: LaunchTarget? = null, onLaunchHandled: () -> Unit = {}, recurring: RecurringViewModel? = null, numbers: NumbersViewModel? = null, reconcile: ReconcileViewModel? = null, reports: ReportsViewModel? = null, loans: LoansViewModel? = null, kuri: KuriViewModel? = null, market: MarketViewModel? = null, cleanStart: CleanStartViewModel? = null) {
    val accounts = books.accounts
    val ledgers = books.ledgers
    val transactions = books.transactions
    val transactionDetails = books.details
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var openTransactionId by rememberSaveable { mutableStateOf<String?>(null) }
    var showQuickAdd by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var moreSection by rememberSaveable { mutableStateOf<MoreSection?>(null) }
    var txnRequest by remember { mutableStateOf<TxnRequest?>(null) }
    var openHoldingId by rememberSaveable { mutableStateOf<String?>(null) }
    var openDepositId by rememberSaveable { mutableStateOf<String?>(null) }
    var openSipId by rememberSaveable { mutableStateOf<String?>(null) }
    var showPrices by rememberSaveable { mutableStateOf(false) }
    var showGains by rememberSaveable { mutableStateOf(false) }
    var showMarkets by rememberSaveable { mutableStateOf(false) }
    var showClose by rememberSaveable { mutableStateOf(false) }
    var reconcileId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCleanStart by rememberSaveable { mutableStateOf(false) }
    // Restored after the system closed the app: the page is still named here, but its model starts empty.
    LaunchedEffect(Unit) { reconcileId?.let { if (reconcile?.isOpen == false) reconcile.open(it) } }
    fun check(accountId: String, on: LocalDate? = null) {
        if (reconcile != null) { reconcile.open(accountId, on); reconcileId = accountId }
    }
    // Which categories are essential, the month's first day and the pay all live in the profile, which can't be watched.
    LaunchedEffect(settings.profileForm) { numbers?.refresh() }
    var showAddAccount by rememberSaveable { mutableStateOf(false) }
    var investOverlay by rememberSaveable { mutableStateOf<InvestOverlay?>(null) }
    val investState = invest.state.collectAsState().value
    // A widget button: drop whatever is open, then land on the page it names.
    LaunchedEffect(launchTarget) {
        val target = launchTarget ?: return@LaunchedEffect
        openAccountId = null; openTransactionId = null; openHoldingId = null; openDepositId = null; openSipId = null
        showSettings = false; moreSection = null; showClose = false; reconcileId = null; showCleanStart = false; showPrices = false; showGains = false; showMarkets = false; showAddAccount = false
        investOverlay = null
        when (target) {
            LaunchTarget.AddEntry -> showQuickAdd = true
            LaunchTarget.Accounts -> { showQuickAdd = false; tab = ACCOUNTS_TAB }
        }
        onLaunchHandled()
    }
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    // Keeps each tab's scroll position, search and filters while a page is open over it or another tab is showing.
    val tabStates = rememberSaveableStateHolder()
    val toast = remember { ToastState() }
    var fabCenter by remember { mutableStateOf(Offset.Unspecified) }

    CompositionLocalProvider(LocalCompactNumbers provides (MoneyTheme.compactNumbers || settings.prefs.numberFormat == NumberFormat.Compact)) {
    Box(
        Modifier
            .fillMaxSize()
            .background(c.canvas),
    ) {
        val openLedger = openAccountId?.let { ledgers[it] }
        val openTransaction = openTransactionId?.let { transactionDetails[it] }
        val openHolding = openHoldingId?.let { investState?.details?.get(it) }
        val openDeposit = openDepositId?.let { investState?.depositDetails?.get(it) }
        val openSip = openSipId?.let { investState?.sipDetails?.get(it) }
        LaunchedEffect(openHoldingId, openDepositId, openSipId) { invest.clearManageError() }
        LaunchedEffect(openTransactionId) { quickAdd.clearDeleteError(); quickAdd.clearReverseError() }

        val route: AppRoute = when {
            settings.cardEdit != null -> AppRoute.EditCard
            // Over whatever page it was opened from; Quick Add opens over it, for an entry the statement shows and the books don't.
            reconcileId != null && reconcile != null -> if (showQuickAdd) AppRoute.QuickAdd else AppRoute.Reconcile(reconcileId!!)
            showAddAccount -> AppRoute.AddAccount
            investOverlay == InvestOverlay.Add -> AppRoute.InvestModal(InvestOverlay.Add)
            investOverlay == InvestOverlay.Trade -> AppRoute.InvestModal(InvestOverlay.Trade)
            investOverlay == InvestOverlay.Price -> AppRoute.InvestModal(InvestOverlay.Price)
            investOverlay == InvestOverlay.Dividend -> AppRoute.InvestModal(InvestOverlay.Dividend)
            investOverlay == InvestOverlay.Action -> AppRoute.InvestModal(InvestOverlay.Action)
            investOverlay == InvestOverlay.EditHolding -> AppRoute.InvestModal(InvestOverlay.EditHolding)
            investOverlay == InvestOverlay.EditDeposit -> AppRoute.InvestModal(InvestOverlay.EditDeposit)
            investOverlay == InvestOverlay.EditSip -> AppRoute.InvestModal(InvestOverlay.EditSip)
            showMarkets && market != null && openHolding == null -> AppRoute.Markets
            showGains && investState != null && openHolding == null -> AppRoute.Gains
            showPrices && investState != null && openHolding == null -> AppRoute.Prices
            investOverlay == InvestOverlay.NewSip -> AppRoute.InvestModal(InvestOverlay.NewSip)
            openSip != null -> AppRoute.SipDetail(openSipId!!)
            investOverlay == InvestOverlay.NewDeposit -> AppRoute.InvestModal(InvestOverlay.NewDeposit)
            investOverlay == InvestOverlay.CloseDeposit -> AppRoute.InvestModal(InvestOverlay.CloseDeposit)
            openDeposit != null -> AppRoute.DepositDetail(openDepositId!!)
            investOverlay == InvestOverlay.Allot -> AppRoute.InvestModal(InvestOverlay.Allot)
            openHolding != null -> AppRoute.HoldingDetail(openHoldingId!!)
            openLedger != null -> AppRoute.AccountLedger(openAccountId!!)
            quickAdd.editForm != null -> AppRoute.EditEntry
            openTransaction != null -> AppRoute.TransactionDetail(openTransactionId!!)
            showQuickAdd -> AppRoute.QuickAdd
            showClose && showCleanStart && cleanStart != null -> AppRoute.CleanStart
            showClose -> AppRoute.Close
            showSettings -> AppRoute.Settings
            moreSection != null -> AppRoute.More(moreSection!!)
            else -> AppRoute.Tabs
        }

        val recede = scaleOut(targetScale = RECEDE_SCALE, animationSpec = motion.fluid) + fadeOut(motion.fluid, targetAlpha = RECEDE_ALPHA)
        val comeBack = scaleIn(initialScale = RECEDE_SCALE, animationSpec = motion.fluid) + fadeIn(motion.fluid, initialAlpha = RECEDE_ALPHA)
        SharedTransitionLayout(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = route,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val z = targetState.depth.toFloat()
                if (reducedMotion) {
                    ContentTransform(
                        targetContentEnter = fadeIn(motion.reducedFade),
                        initialContentExit = fadeOut(motion.reducedFade),
                        targetContentZIndex = z,
                    )
                } else {
                    val opensEntry = targetState is AppRoute.TransactionDetail && initialState == AppRoute.Tabs
                    val closesEntry = initialState is AppRoute.TransactionDetail && targetState == AppRoute.Tabs
                    when {
                        // The page itself draws the circle (CircularReveal); the one underneath stays put until it is covered.
                        targetState.fromFab && initialState == AppRoute.Tabs -> ContentTransform(
                            targetContentEnter = EnterTransition.None,
                            initialContentExit = recede + ExitTransition.KeepUntilTransitionsFinished,
                            targetContentZIndex = z,
                        )
                        initialState.fromFab && targetState == AppRoute.Tabs -> ContentTransform(
                            targetContentEnter = comeBack,
                            initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                            targetContentZIndex = z,
                        )
                        // The tapped row grows into the entry's amount (sharedContainer), so the page fades in around it.
                        opensEntry || closesEntry -> ContentTransform(
                            targetContentEnter = fadeIn(motion.mediumFade),
                            initialContentExit = fadeOut(motion.mediumFade),
                            targetContentZIndex = z,
                        )
                        targetState.isModal && !initialState.isModal -> ContentTransform(
                            targetContentEnter = slideInVertically(motion.fluidIntOffset) { it } + fadeIn(motion.mediumFade),
                            initialContentExit = recede,
                            targetContentZIndex = z,
                        )
                        initialState.isModal && !targetState.isModal -> ContentTransform(
                            targetContentEnter = comeBack,
                            initialContentExit = slideOutVertically(motion.fluidIntOffset) { it } + fadeOut(motion.fastFade),
                            targetContentZIndex = z,
                        )
                        targetState.isModal && initialState.isModal -> ContentTransform(
                            targetContentEnter = fadeIn(motion.mediumFade),
                            initialContentExit = fadeOut(motion.fastFade),
                            targetContentZIndex = z,
                        )
                        targetState.depth > initialState.depth -> ContentTransform(
                            targetContentEnter = slideInHorizontally(motion.navigationIntOffset) { it } + fadeIn(motion.mediumFade),
                            initialContentExit = slideOutHorizontally(motion.navigationIntOffset) { -(it * 0.2f).toInt() } + recede,
                            targetContentZIndex = z,
                        )
                        targetState.depth < initialState.depth -> ContentTransform(
                            targetContentEnter = slideInHorizontally(motion.navigationIntOffset) { -(it * 0.2f).toInt() } + comeBack,
                            initialContentExit = slideOutHorizontally(motion.navigationIntOffset) { it } + fadeOut(motion.fastFade),
                            targetContentZIndex = z,
                        )
                        else -> ContentTransform(
                            targetContentEnter = fadeIn(motion.mediumFade),
                            initialContentExit = fadeOut(motion.fastFade),
                            targetContentZIndex = z,
                        )
                    }
                }
            },
            label = "routeTransition",
        ) { activeRoute ->
            val isActive = route == activeRoute
            val shared = SharedRoute(this@SharedTransitionLayout, this@AnimatedContent, origin = tab)
            CompositionLocalProvider(LocalSharedRoute provides shared) {
            RouteFrame(activeRoute, fabCenter) {
                when (activeRoute) {
                    AppRoute.EditCard -> {
                        val live = settings.cardEdit
                        val cached = remember { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { form ->
                            BackHandler(enabled = isActive) { settings.cancelEditCard() }
                            EditCardScreen(
                                form, settings.cardEditError, settings.isSavingAccount,
                                onChange = { settings.cardEdit = it }, onSave = { settings.saveCardEdit(onSaved = { toast.show("Card updated") }) }, onClose = settings::cancelEditCard,
                            )
                        }
                    }
                    AppRoute.AddAccount -> {
                        BackHandler(enabled = isActive) { showAddAccount = false; settings.resetNewAccount() }
                        AddAccountScreen(
                            settings.newAccount, settings.newAccountError, settings.isSavingAccount,
                            onChange = { settings.newAccount = it },
                            onSave = { settings.saveNewAccount(onSaved = { showAddAccount = false; toast.show("Account added") }) },
                            onClose = { showAddAccount = false; settings.resetNewAccount() },
                        )
                    }
                    is AppRoute.InvestModal -> when (activeRoute.overlay) {
                        InvestOverlay.Add -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.depositForm = null }
                            AddInvestmentScreen(invest, onClose = { investOverlay = null; invest.depositForm = null })
                        }
                        InvestOverlay.Trade -> {
                            BackHandler(enabled = isActive) { investOverlay = null }
                            TradeScreen(invest, onClose = { investOverlay = null })
                        }
                        InvestOverlay.Price -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.priceForm = null }
                            val priceHolding = invest.priceForm?.holdingId
                            PriceScreen(invest, holdingName = investState?.details?.get(priceHolding)?.row?.name.orEmpty(), onClose = { investOverlay = null })
                        }
                        InvestOverlay.Dividend -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.dividendForm = null }
                            DividendScreen(invest, holdingName = openHolding?.row?.name.orEmpty(), symbol = openHolding?.row?.symbol.orEmpty(), onClose = { investOverlay = null }, isCoupon = openHolding?.row?.instrument == Instrument.Bond)
                        }
                        InvestOverlay.Action -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.actionForm = null }
                            ActionScreen(invest, holdingName = openHolding?.row?.name.orEmpty(), onClose = { investOverlay = null })
                        }
                        InvestOverlay.EditHolding -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.holdingEditForm = null }
                            HoldingEditScreen(invest, onClose = { investOverlay = null })
                        }
                        InvestOverlay.EditDeposit -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.depositForm = null }
                            DepositScreen(invest, onClose = { investOverlay = null })
                        }
                        InvestOverlay.EditSip -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.sipForm = null }
                            SipFormScreen(invest, funds = emptyList(), onClose = { investOverlay = null })
                        }
                        InvestOverlay.NewSip -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.sipForm = null }
                            SipFormScreen(invest, funds = investState?.holdings?.filter { it.instrument == Instrument.MutualFund }.orEmpty(), onClose = { investOverlay = null })
                        }
                        InvestOverlay.NewDeposit -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.depositForm = null }
                            DepositScreen(invest, onClose = { investOverlay = null })
                        }
                        InvestOverlay.CloseDeposit -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.closeForm = null }
                            val live = openDeposit
                            val cached = remember { mutableStateOf(live) }
                            if (live != null) cached.value = live
                            val dep = live ?: cached.value
                            if (dep != null) {
                                DepositCloseScreen(invest, dep, onClose = { investOverlay = null; openDepositId = null })
                            } else if (isActive) {
                                LaunchedEffect(Unit) { investOverlay = null }
                            }
                        }
                        InvestOverlay.Allot -> {
                            BackHandler(enabled = isActive) { investOverlay = null; invest.allotForm = null }
                            val live = investState?.pending?.firstOrNull { it.id == invest.allotForm?.pendingId }
                            val cached = remember { mutableStateOf(live) }
                            if (live != null) cached.value = live
                            val order = live ?: cached.value
                            if (order != null) {
                                AllotScreen(invest, order, onClose = { investOverlay = null })
                            } else if (isActive) {
                                LaunchedEffect(Unit) { investOverlay = null }
                            }
                        }
                    }
                    AppRoute.Markets -> if (market != null) {
                        BackHandler(enabled = isActive) { showMarkets = false }
                        val askPermission = rememberNotificationPermissionRequest()
                        MarketScreen(market, held = investState?.holdings.orEmpty(), onBack = { showMarkets = false }, onNeedNotificationPermission = askPermission)
                    }
                    AppRoute.Gains -> if (investState != null) {
                        BackHandler(enabled = isActive) { showGains = false }
                        GainsScreen(investState.gainsByYear, onBack = { showGains = false }, harvest = investState.harvest)
                    }
                    AppRoute.Prices -> if (investState != null) {
                        BackHandler(enabled = isActive) { showPrices = false }
                        PricesScreen(
                            investState.prices, invest.sources, invest.isRefreshing,
                            onBack = { showPrices = false },
                            onRefresh = invest::refreshPrices,
                            onUpdateManual = { id -> invest.startPrice(id); investOverlay = InvestOverlay.Price },
                            onConfirm = invest::confirmPrice,
                            onResolve = invest::resolveMismatch,
                            onSaveSources = invest::saveSources,
                        )
                    }
                    is AppRoute.SipDetail -> {
                        val live = investState?.sipDetails?.get(activeRoute.id)
                        val cached = remember(activeRoute.id) { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { sip ->
                            BackHandler(enabled = isActive) { openSipId = null }
                            SipDetailScreen(
                                sip,
                                onBack = { openSipId = null },
                                onPay = { invest.payInstalment(sip.row.planId, it.due) },
                                onSkip = { invest.skipInstalment(sip.row.planId, it.due) },
                                onStop = { invest.stopSip(sip.row.planId); openSipId = null },
                                onEdit = { invest.startEditSip(sip.row.planId) { investOverlay = InvestOverlay.EditSip } },
                                onDelete = { invest.deleteSip(sip.row.planId) { openSipId = null } },
                                error = invest.manageError,
                            )
                        }
                    }
                    is AppRoute.DepositDetail -> {
                        val live = investState?.depositDetails?.get(activeRoute.id)
                        val cached = remember(activeRoute.id) { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { dep ->
                            BackHandler(enabled = isActive) { openDepositId = null }
                            DepositDetailScreen(
                                dep,
                                onBack = { openDepositId = null },
                                onPostInterest = { invest.postInterest(dep.row.accountId) },
                                onCheck = { check(dep.row.accountId) },
                                onClose = { invest.startClose(dep.row.accountId); investOverlay = InvestOverlay.CloseDeposit },
                                onEdit = { invest.startEditDeposit(dep.row.accountId) { investOverlay = InvestOverlay.EditDeposit } },
                                onDelete = { invest.deleteDeposit(dep.row.accountId) { openDepositId = null } },
                                error = invest.manageError,
                            )
                        }
                    }
                    is AppRoute.HoldingDetail -> {
                        val live = investState?.details?.get(activeRoute.id)
                        val cached = remember(activeRoute.id) { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { holding ->
                            BackHandler(enabled = isActive) { openHoldingId = null }
                            HoldingDetailScreen(
                                holding,
                                onBack = { openHoldingId = null },
                                onBuy = { invest.startTrade(TradeSide.Buy, holding.row.id, holding.row.instrument); investOverlay = InvestOverlay.Trade },
                                onSell = { invest.startTrade(TradeSide.Sell, holding.row.id, holding.row.instrument); investOverlay = InvestOverlay.Trade },
                                onUpdatePrice = { invest.startPrice(holding.row.id); investOverlay = InvestOverlay.Price },
                                onDividend = { invest.startDividend(holding.row.id); investOverlay = InvestOverlay.Dividend },
                                onCorporateAction = { invest.startAction(holding.row.id, RestateKind.Split); investOverlay = InvestOverlay.Action },
                                onEdit = { invest.startEditHolding(holding.row.id) { investOverlay = InvestOverlay.EditHolding } },
                                onDelete = { invest.deleteHolding(holding.row.id) { openHoldingId = null } },
                                onEditTrade = { id -> invest.startEditTrade(id) { investOverlay = InvestOverlay.Trade } },
                                onDeleteTrade = invest::deleteTrade,
                                onDeleteIncome = invest::deleteIncome,
                                onCheck = { check(holding.row.accountId) },
                                error = invest.manageError,
                            )
                        }
                    }
                    // Drilling into an account, a transaction or Quick Add hides the tab bar.
                    is AppRoute.Reconcile -> if (reconcile != null) {
                        val back = { reconcileId = null; reconcile.close() }
                        BackHandler(enabled = isActive, onBack = back)
                        ReconcileScreen(
                            reconcile, onBack = back,
                            onDone = { message -> back(); toast.show(message) },
                            onAddEntry = { showQuickAdd = true },
                            onOpenHolding = { id -> back(); showClose = false; openHoldingId = id },
                        )
                    }
                    AppRoute.CleanStart -> if (cleanStart != null) {
                        BackHandler(enabled = isActive) { showCleanStart = false }
                        CleanStartScreen(
                            cleanStart, onBack = { showCleanStart = false },
                            onDone = { message -> showCleanStart = false; toast.show(message) },
                            onBackup = { showCleanStart = false; showClose = false; showSettings = false; moreSection = MoreSection.Backup },
                        )
                    }
                    is AppRoute.AccountLedger -> {
                        val live = ledgers[activeRoute.id]
                        val cached = remember(activeRoute.id) { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { ledger ->
                            BackHandler(enabled = isActive) { openAccountId = null }
                            AccountLedgerScreen(
                                ledger, onBack = { openAccountId = null },
                                onReconcile = { check(ledger.accountId) },
                            )
                        }
                    }
                    AppRoute.EditEntry -> {
                        val live = quickAdd.editForm
                        val cached = remember { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { form ->
                            BackHandler(enabled = isActive) { quickAdd.cancelEdit() }
                            EditEntryScreen(
                                form, quickAdd.editError, quickAdd.isSaving,
                                onChange = { quickAdd.editForm = it }, onSave = { post -> quickAdd.saveEdit(post) { toast.show(if (post) postedMessage(form.amount ?: form.total, form.payee) else "Changes saved") } }, onClose = quickAdd::cancelEdit,
                            )
                        }
                    }
                    is AppRoute.TransactionDetail -> {
                        val live = transactionDetails[activeRoute.id]
                        val cached = remember(activeRoute.id) { mutableStateOf(live) }
                        if (live != null) cached.value = live
                        cached.value?.let { txn ->
                            BackHandler(enabled = isActive) { openTransactionId = null }
                            TransactionDetailScreen(
                                txn,
                                onBack = { openTransactionId = null },
                                onEdit = { quickAdd.startEdit(txn.id) },
                                onReverse = { quickAdd.reverse(txn.id) { openTransactionId = null; toast.show("Reversal posted") } },
                                onMakeRecurring = recurring?.let { r ->
                                    { r.startFromTransaction(txn.id) { ok -> if (ok) { openTransactionId = null; moreSection = MoreSection.Recurring } } }
                                },
                                onDelete = if (txn.status == TxnStatus.Draft) {
                                    { quickAdd.deleteDraft(txn.id) { openTransactionId = null; toast.show("Draft deleted") } }
                                } else {
                                    null
                                },
                                error = quickAdd.deleteError ?: quickAdd.reverseError,
                            )
                        }
                    }
                    AppRoute.QuickAdd -> {
                        BackHandler(enabled = isActive) { showQuickAdd = false }
                        QuickAddScreen(quickAdd, quickAddPrefs, onClose = { quickAdd.reset(); showQuickAdd = false }, onSaved = toast::show)
                    }
                    AppRoute.Close -> {
                        BackHandler(enabled = isActive) { showClose = false }
                        val closeState = closeModel.state.collectAsState().value
                        if (closeState != null) {
                            CloseScreen(
                                closeState, closeModel.typedName, closeModel.error,
                                onTypedName = { closeModel.typedName = it },
                                onBack = { showClose = false },
                                onConfirm = closeModel::confirm,
                                onConfirmAll = closeModel::confirmAll,
                                onReconcile = closeModel::reconcile,
                                onPostInterest = closeModel::postInterest,
                                onOpenPrices = { showClose = false; moreSection = null; showSettings = false; tab = INVEST_TAB; showPrices = true },
                                onClose = closeModel::closeMonth,
                                onBookRecurring = closeModel::bookRecurring,
                                onConfirmUnits = closeModel::confirmUnits,
                                onCheck = { id -> check(id, closeState.period?.end) },
                                onCleanStart = { showCleanStart = true },
                            )
                        }
                    }
                    AppRoute.Settings -> {
                        BackHandler(enabled = isActive) { showSettings = false }
                        SettingsScreen(settings, onClose = { showSettings = false })
                    }
                    is AppRoute.More -> {
                        BackHandler(enabled = isActive) { moreSection = null }
                        MoreSectionScreen(activeRoute.section, settings, onBack = { moreSection = null }, recurring = recurring, numbers = numbers, reports = reports, loans = loans, kuri = kuri,
                            onMoveMoney = { number, amount, accountId ->
                                if (number == FourNumber.Savings) {
                                    quickAdd.startTransfer(amount, accountId)
                                    showQuickAdd = true
                                } else {
                                    invest.startTrade(TradeSide.Buy)
                                    invest.startDeposit()
                                    investOverlay = InvestOverlay.Add
                                }
                            })
                    }
                    AppRoute.Tabs -> {
                        // Back goes Home before it leaves the app, whichever tab you wandered to.
                        BackHandler(enabled = isActive && tab != HOME_TAB) { tab = HOME_TAB }
                        AnimatedContent(
                            targetState = tab,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(motion.reducedFade) togetherWith fadeOut(motion.reducedFade)
                                } else {
                                    val forward = targetState > initialState
                                    val enter = fadeIn(motion.mediumFade) +
                                        slideInHorizontally(motion.navigationIntOffset) { width ->
                                            val shift = (width * 0.14f).toInt()
                                            if (forward) shift else -shift
                                        }
                                    val exit = fadeOut(motion.fastFade) +
                                        slideOutHorizontally(motion.navigationIntOffset) { width ->
                                            val shift = (width * 0.14f).toInt()
                                            if (forward) -shift else shift
                                        }
                                    enter togetherWith exit
                                }
                            },
                            label = "tabTransition",
                        ) { currentTab ->
                            // Each tab names its own entries, so the same one on Home and Transactions never pairs up mid-switch.
                            CompositionLocalProvider(LocalSharedRoute provides SharedRoute(shared.transition, shared.visibility, origin = currentTab)) {
                            tabStates.SaveableStateProvider("tab-$currentTab") {
                            EntranceHost {
                            when (currentTab) {
                                HOME_TAB -> HomeScreen(
                                    books.home,
                                    onOpenAccounts = { tab = ACCOUNTS_TAB },
                                    onOpenAccount = { id -> openAccountId = id },
                                    onEditCard = { settings.startEditCard(it.id, it.name, it.cardLimit, it.statementDay) },
                                    onTogglePin = { settings.setPinned(it.id, !it.isPinned) },
                                    onOpenTransactions = { tab = TXNS_TAB },
                                    onOpenTransaction = { id -> openTransactionId = id },
                                    onOpenSettings = { showSettings = true },
                                    attention = attention(transactions, loans, kuri, investState, numbers, recurring, closeModel),
                                    numbers = numbers?.state?.collectAsState()?.value,
                                    onOpenNumbers = { moreSection = MoreSection.Numbers },
                                    onAttention = { target ->
                                        when (target) {
                                            is NeedsYouTarget.Kuri -> { kuri?.open(target.accountId); moreSection = MoreSection.Kuri }
                                            is NeedsYouTarget.Loan -> { loans?.open(target.accountId); moreSection = MoreSection.Loans }
                                            is NeedsYouTarget.Sip -> openSipId = target.planId
                                            NeedsYouTarget.Numbers -> moreSection = MoreSection.Numbers
                                            NeedsYouTarget.Uncategorized -> { txnRequest = TxnRequest(uncategorized = true); tab = TXNS_TAB }
                                            NeedsYouTarget.Drafts -> { txnRequest = TxnRequest(status = TxnStatus.Draft); tab = TXNS_TAB }
                                            NeedsYouTarget.Prices -> showPrices = true
                                            NeedsYouTarget.Recurring -> moreSection = MoreSection.Recurring
                                            NeedsYouTarget.Close -> showClose = true
                                        }
                                    },
                                    // Clears the floating bar and Quick Add.
                                    contentPadding = PaddingValues(bottom = 132.dp),
                                )
                                TXNS_TAB -> TransactionsScreen(
                                    transactions,
                                    onOpenTransaction = { id -> openTransactionId = id },
                                    contentPadding = PaddingValues(bottom = 132.dp),
                                    accountantMode = settings.prefs.accountantMode,
                                    request = txnRequest,
                                    onRequestHandled = { txnRequest = null },
                                )
                                ACCOUNTS_TAB -> AccountsScreen(
                                    accounts,
                                    onOpenAccount = { id -> openAccountId = id },
                                    onEditCard = { settings.startEditCard(it.id, it.name, it.cardLimit, it.statementDay) },
                                    onOpenLoans = loans?.let { { moreSection = MoreSection.Loans } },
                                    onTogglePin = { settings.setPinned(it.id, !it.isPinned) },
                                    contentPadding = PaddingValues(bottom = 132.dp),
                                )
                                INVEST_TAB -> investState?.let {
                                    LaunchedEffect(Unit) { invest.refreshPricesIfDue() }
                                    InvestScreen(
                                        it,
                                        onOpenHolding = { id -> openHoldingId = id },
                                        onAllot = { id -> invest.startAllot(id); investOverlay = InvestOverlay.Allot },
                                        onNewSip = { invest.startSip(); investOverlay = InvestOverlay.NewSip },
                                        onOpenPrices = { showPrices = true },
                                        onOpenGains = { showGains = true },
                                        onOpenMarkets = { showMarkets = true },
                                        onNudgeTarget = invest::nudgeTarget,
                                        onOpenSip = { id -> openSipId = id },
                                        onOpenDeposit = { id -> openDepositId = id },
                                        onCancelOrder = invest::cancelOrder,
                                        isRefreshing = invest.isRefreshing,
                                        onRefresh = invest::refreshPrices,
                                        contentPadding = PaddingValues(bottom = 132.dp),
                                    )
                                }
                                else -> MoreScreen(
                                    onOpen = { moreSection = it },
                                    onOpenClose = { showClose = true },
                                    onOpenSettings = { showSettings = true },
                                    contentPadding = PaddingValues(bottom = 132.dp),
                                    available = buildSet {
                                        if (numbers != null) add(MoreSection.Numbers)
                                        if (recurring != null) add(MoreSection.Recurring)
                                        if (loans != null) add(MoreSection.Loans)
                                        if (kuri != null) add(MoreSection.Kuri)
                                        if (reports != null) add(MoreSection.Reports)
                                    },
                                )
                            }
                            }
                            }
                            }
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 10.dp, vertical = 14.dp),
                        ) {
                            MoneyBottomBar(Tabs, tab, onSelect = { tab = it })
                        }
                    }
                }
            }
            }
        }
        }

        AnimatedVisibility(
            visible = route == AppRoute.Tabs,
            enter = if (reducedMotion) {
                fadeIn(motion.reducedFade)
            } else {
                scaleIn(initialScale = 0.4f, animationSpec = MoneyMotion.Bouncy) + fadeIn(motion.mediumFade)
            },
            exit = if (reducedMotion) {
                fadeOut(motion.reducedFade)
            } else {
                scaleOut(targetScale = 0.6f, animationSpec = motion.snappy) + fadeOut(motion.fastFade)
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 22.dp, bottom = 98.dp),
            label = "quickAddFab",
        ) {
            QuickAddFab(
                modifier = Modifier.onGloballyPositioned { if (route == AppRoute.Tabs) fabCenter = it.boundsInRoot().center },
                label = when (tab) {
                    ACCOUNTS_TAB -> "Account"
                    INVEST_TAB -> "Investment"
                    else -> null
                },
                // The + does what the page it is on needs: add an account on Accounts, an investment on Invest, an entry elsewhere.
                onClick = {
                    when (tab) {
                        ACCOUNTS_TAB -> { settings.resetNewAccount(); showAddAccount = true }
                        INVEST_TAB -> { invest.startTrade(TradeSide.Buy); invest.startDeposit(); investOverlay = InvestOverlay.Add }
                        else -> showQuickAdd = true
                    }
                },
            )
        }

        ToastHost(toast, Modifier.align(Alignment.TopCenter))
    }
    }
}

/** Gathers what is waiting across the app for Home. Collected only while Home shows, so nothing is worked out for no one. */
@Composable
private fun attention(
    transactions: TransactionsState, loans: LoansViewModel?, kuri: KuriViewModel?, invest: InvestState?, numbers: NumbersViewModel?, recurring: RecurringViewModel?, close: CloseViewModel,
): List<NeedsYouItem> {
    val loansState = loans?.state?.collectAsState()?.value
    val kuriState = kuri?.state?.collectAsState()?.value
    val numbersState = numbers?.state?.collectAsState()?.value
    val rules = recurring?.rows?.collectAsState()?.value.orEmpty()
    val period = close.state.collectAsState().value?.period
    return remember(transactions, loansState, kuriState, invest, numbersState, rules, period) {
        needsYouItems(LocalDate.now(), transactions, loansState, invest, numbersState, rules, period, kuriState)
    }
}

/** A page's canvas and opening stagger, wrapped in the circle that opens it when it comes from the + button. */
@Composable
private fun AnimatedVisibilityScope.RouteFrame(route: AppRoute, fabCenter: Offset, content: @Composable BoxScope.() -> Unit) {
    val canvas = Modifier.fillMaxSize().background(MoneyTheme.colors.canvas)
    when {
        route.fromFab && !MoneyTheme.reducedMotion -> CircularReveal(fabCenter, Modifier.fillMaxSize()) {
            Box(canvas) { EntranceHost { content() } }
        }
        // The tabs stagger one by one, each the first time it is opened.
        route == AppRoute.Tabs -> Box(canvas, content = content)
        else -> Box(canvas) { EntranceHost { content() } }
    }
}
