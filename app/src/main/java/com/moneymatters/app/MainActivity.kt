package com.moneymatters.app

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.HttpPriceFetcher
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.close.CleanStartRepository
import com.moneymatters.app.core.close.CloseRepository
import com.moneymatters.app.core.invest.AllocationPrefs
import com.moneymatters.app.feature.close.CleanStartViewModel
import com.moneymatters.app.feature.close.CloseViewModel
import com.moneymatters.app.core.invest.PriceSourcePrefs
import com.moneymatters.app.core.invest.PriceUpdater
import com.moneymatters.app.core.invest.PriceWorker
import com.moneymatters.app.core.market.MarketRepository
import com.moneymatters.app.core.market.MarketUpdater
import com.moneymatters.app.core.market.MarketWorker
import com.moneymatters.app.feature.market.MarketViewModel
import com.moneymatters.app.core.budget.NumbersRepository
import com.moneymatters.app.core.ledger.LedgerDatabaseProvider
import com.moneymatters.app.core.kuri.KuriRepository
import com.moneymatters.app.core.loan.LoanRepository
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.reconcile.ReconcileRepository
import com.moneymatters.app.core.recurring.RecurringRepository
import com.moneymatters.app.core.profile.ProfileStore
import com.moneymatters.app.core.security.BiometricUnlock
import com.moneymatters.app.core.security.PasscodeStore
import com.moneymatters.app.feature.books.BooksViewModel
import com.moneymatters.app.feature.invest.InvestViewModel
import com.moneymatters.app.feature.invest.SipGoal
import com.moneymatters.app.feature.lock.AppLock
import androidx.glance.appwidget.updateAll
import com.moneymatters.app.feature.widget.LaunchTarget
import com.moneymatters.app.feature.widget.NetWorthWidget
import com.moneymatters.app.feature.widget.WidgetStore
import com.moneymatters.app.feature.widget.syncNetWorthWidget
import com.moneymatters.app.feature.lock.LockScreen
import com.moneymatters.app.feature.onboarding.OnboardingSaver
import com.moneymatters.app.feature.onboarding.OnboardingScreen
import com.moneymatters.app.feature.onboarding.OnboardingWizard
import com.moneymatters.app.feature.budgets.NumbersProfile
import com.moneymatters.app.feature.budgets.NumbersViewModel
import com.moneymatters.app.feature.quickadd.QuickAddPrefs
import com.moneymatters.app.feature.quickadd.QuickAddViewModel
import com.moneymatters.app.feature.reconcile.ReconcileViewModel
import com.moneymatters.app.feature.kuri.KuriViewModel
import com.moneymatters.app.feature.loans.LoansViewModel
import com.moneymatters.app.feature.recurring.RecurringViewModel
import com.moneymatters.app.feature.reports.ReportsViewModel
import com.moneymatters.app.feature.settings.AiSettingsStore
import com.moneymatters.app.feature.settings.NumberFormat
import com.moneymatters.app.feature.settings.SettingsPrefs
import com.moneymatters.app.feature.settings.SettingsViewModel
import com.moneymatters.app.ui.MoneyMattersApp
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Same motion as the events-tracker splash: the mark breathes in a touch, then grows while the whole splash fades.
private const val SPLASH_HOLD_MS = 900L
private const val SPLASH_EXIT_MS = 600L
private const val SPLASH_BREATHE_SCALE = 1.06f
private const val SPLASH_EXIT_SCALE = SPLASH_BREATHE_SCALE * 1.5f

class MainActivity : ComponentActivity() {
    private val onboarding: OnboardingWizard by viewModels()
    private val profiles by lazy { ProfileStore.encrypted(applicationContext) }
    private val passcodes by lazy { PasscodeStore.encrypted(applicationContext) }
    private val ledgerRepo by lazy { LedgerRepository(LedgerDatabaseProvider.get(applicationContext)) }
    private val capitalGainsRules by lazy { CapitalGainsRules.load(applicationContext) }
    private val investRepo by lazy { InvestRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo, capitalGainsRules) }
    private val booksModel: BooksViewModel by viewModels {
        viewModelFactory {
            initializer { BooksViewModel(ledgerRepo, investRepo, monthStartDay = { profiles.profile()?.monthStartDay ?: 1 }) }
        }
    }
    private val priceSourcePrefs by lazy { PriceSourcePrefs(applicationContext.getSharedPreferences("price_sources", MODE_PRIVATE)) }
    private val allocationPrefs by lazy { AllocationPrefs(applicationContext.getSharedPreferences("allocation", MODE_PRIVATE)) }
    private val investModel: InvestViewModel by viewModels {
        viewModelFactory {
            initializer {
                InvestViewModel(
                    ledgerRepo, investRepo, capitalGainsRules,
                    // The ₹1 Crore-by-30 goal's date is the 30th birthday; 12% is a placeholder until Goals (P16) lets it be set.
                    goal = { profiles.profile()?.takeIf { it.croreByThirtyGoal }?.let { SipGoal(it.dateOfBirth.plusYears(30), 0.12) } },
                    priceUpdater = PriceUpdater(investRepo, HttpPriceFetcher(), priceSourcePrefs::sources),
                    sourcePrefs = priceSourcePrefs,
                    allocationPrefs = allocationPrefs,
                )
            }
        }
    }
    private val recurringRepo by lazy { RecurringRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo) }
    private val recurringModel: RecurringViewModel by viewModels {
        viewModelFactory { initializer { RecurringViewModel(recurringRepo, ledgerRepo) } }
    }
    private val numbersModel: NumbersViewModel by viewModels {
        viewModelFactory { initializer { NumbersViewModel(NumbersRepository(LedgerDatabaseProvider.get(applicationContext)), ledgerRepo, profile = { profiles.profile().let { NumbersProfile(it?.essentialCategories.orEmpty(), it?.monthStartDay ?: 1, it?.monthlyTakeHome) } }) } }
    }
    private val reconcileModel: ReconcileViewModel by viewModels {
        viewModelFactory { initializer { ReconcileViewModel(ledgerRepo, investRepo, ReconcileRepository(ledgerRepo, investRepo)) } }
    }
    private val reportsModel: ReportsViewModel by viewModels {
        viewModelFactory { initializer { ReportsViewModel(ledgerRepo, monthStartDay = { profiles.profile()?.monthStartDay ?: 1 }) } }
    }
    private val kuriModel: KuriViewModel by viewModels {
        viewModelFactory { initializer { KuriViewModel(KuriRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo), ledgerRepo) } }
    }
    private val loansModel: LoansViewModel by viewModels {
        viewModelFactory { initializer { LoansViewModel(LoanRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo), ledgerRepo) } }
    }
    private val marketModel: MarketViewModel by viewModels {
        viewModelFactory {
            initializer {
                val market = MarketRepository(LedgerDatabaseProvider.get(applicationContext))
                MarketViewModel(market, MarketUpdater(market, HttpPriceFetcher(), priceSourcePrefs::sources))
            }
        }
    }
    private val closeModel: CloseViewModel by viewModels {
        viewModelFactory {
            initializer { CloseViewModel(
                    ledgerRepo, investRepo, CloseRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo), monthStartDay = { profiles.profile()?.monthStartDay ?: 1 },
                    recurring = recurringRepo, loans = LoanRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo), numbers = NumbersRepository(LedgerDatabaseProvider.get(applicationContext)), essentials = { profiles.profile()?.essentialCategories.orEmpty() },
                ) }
        }
    }
    private val cleanStartModel: CleanStartViewModel by viewModels {
        viewModelFactory {
            initializer { CleanStartViewModel(ledgerRepo, investRepo, CleanStartRepository(LedgerDatabaseProvider.get(applicationContext), ledgerRepo, investRepo), monthStartDay = { profiles.profile()?.monthStartDay ?: 1 }) }
        }
    }
    private val appLock: AppLock by viewModels {
        viewModelFactory { initializer { AppLock(passcodes, startLocked = profiles.isSetupComplete() && passcodes.isSet() && passcodes.isLockEnabled()) } }
    }
    private val widgetStore by lazy { WidgetStore.encrypted(applicationContext) }
    private var launchTarget by mutableStateOf<LaunchTarget?>(null)
    private val quickAddPrefs by lazy { QuickAddPrefs(applicationContext) }
    private val quickAddModel: QuickAddViewModel by viewModels {
        viewModelFactory { initializer { QuickAddViewModel(LedgerRepository(LedgerDatabaseProvider.get(applicationContext))) } }
    }
    private val settingsModel: SettingsViewModel by viewModels {
        viewModelFactory {
            initializer {
                SettingsViewModel(
                    LedgerRepository(LedgerDatabaseProvider.get(applicationContext)),
                    profiles,
                    passcodes,
                    SettingsPrefs(applicationContext),
                    AiSettingsStore.encrypted(applicationContext),
                    onLockChanged = { lifecycleScope.launch { NetWorthWidget().updateAll(applicationContext) } },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Only runs on a cold process start; a warm resume from the background skips this entirely.
        val splashScreen = installSplashScreen()
        PriceWorker.schedule(applicationContext)
        MarketWorker.schedule(applicationContext)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // A widget button's intent; a recreation after rotation must not replay it.
        if (savedInstanceState == null) launchTarget = LaunchTarget.from(intent)
        // Books recurring entries that have come due each time the app comes to the front, once the books exist.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // A failure here must never stop the app opening; the rollback leaves the books untouched and the next open tries again.
                if (profiles.isSetupComplete()) {
                    try {
                        recurringRepo.generateDue(LocalDate.now())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }
        // Keeps the home-screen widget's figures current while the app is open.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                booksModel.books.filterNotNull().map { it.home }.filter { profiles.isSetupComplete() }.collect {
                    syncNetWorthWidget(applicationContext, widgetStore, it)
                }
            }
        }

        splashScreen.setOnExitAnimationListener { splashScreenView ->
            val icon = splashScreenView.iconView
            icon.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            icon.pivotX = icon.width / 2f
            icon.pivotY = icon.height / 2f
            // Hold: the mark swells 6% with an ease-in-out, so the splash feels alive rather than frozen.
            val breathe = ObjectAnimator.ofPropertyValuesHolder(
                icon,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, SPLASH_BREATHE_SCALE),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, SPLASH_BREATHE_SCALE),
            ).apply {
                duration = SPLASH_HOLD_MS
                interpolator = PathInterpolator(0.42f, 0f, 0.58f, 1f)
            }
            // Exit: the mark grows 1.5× while the whole splash fades, on an ease-in-out cubic, so the motion
            // slows to rest as the home screen comes through instead of being cut off at full speed.
            val grow = ObjectAnimator.ofPropertyValuesHolder(
                icon,
                PropertyValuesHolder.ofFloat(View.SCALE_X, SPLASH_BREATHE_SCALE, SPLASH_EXIT_SCALE),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, SPLASH_BREATHE_SCALE, SPLASH_EXIT_SCALE),
            )
            val fade = ObjectAnimator.ofFloat(splashScreenView.view, View.ALPHA, 1f, 0f)
            val exit = AnimatorSet().apply {
                playTogether(grow, fade)
                duration = SPLASH_EXIT_MS
                interpolator = PathInterpolator(0.645f, 0.045f, 0.355f, 1f)
            }
            AnimatorSet().apply {
                playSequentially(breathe, exit)
                doOnEnd { splashScreenView.remove() }
                start()
            }
        }

        setContent {
            MoneyMattersTheme(compactNumbers = settingsModel.prefs.numberFormat == NumberFormat.Compact) {
                var setupComplete by remember { mutableStateOf(profiles.isSetupComplete()) }
                val biometric = remember { BiometricUnlock(this) }
                val useBiometric = remember(appLock.lockCount) { passcodes.isBiometricEnabled() && biometric.isAvailable() }
                // Keeps the app's tab and scroll state while the lock screen covers it.
                val saveableState = rememberSaveableStateHolder()
                if (setupComplete && appLock.isLocked) {
                    LockScreen(
                        appLock,
                        onRequestBiometric = if (useBiometric) {
                            { biometric.prompt(onSuccess = appLock::onBiometricSuccess, onFailed = {}) }
                        } else {
                            null
                        },
                    )
                } else if (!setupComplete) {
                    OnboardingScreen(
                        wizard = onboarding,
                        onSave = { form ->
                            val saver = withContext(Dispatchers.IO) {
                                OnboardingSaver(
                                    LedgerRepository(LedgerDatabaseProvider.get(applicationContext)),
                                    passcodes,
                                    profiles,
                                )
                            }
                            saver.save(form)
                        },
                        onFinished = { setupComplete = true },
                    )
                } else {
                    saveableState.SaveableStateProvider("app") {
                        // Null only for the moment before the first ledger read lands.
                        booksModel.books.collectAsState().value?.let { MoneyMattersApp(it, quickAddModel, quickAddPrefs, settingsModel, investModel, closeModel, launchTarget, onLaunchHandled = { launchTarget = null }, recurring = recurringModel, numbers = numbersModel, reconcile = reconcileModel, reports = reportsModel, loans = loansModel, kuri = kuriModel, market = marketModel, cleanStart = cleanStartModel) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchTarget = LaunchTarget.from(intent)
    }

    override fun onStart() {
        super.onStart()
        settingsModel.refreshLockEnabled()
        appLock.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        // A rotation or theme change stops and restarts the activity; that isn't leaving the app.
        if (!isChangingConfigurations) appLock.onAppBackgrounded()
    }
}
