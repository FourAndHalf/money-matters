package com.moneymatters.app.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h852dp-xxhdpi")
class MotionKitTest {

    @get:Rule val compose = createComposeRule()

    @Test fun `digits line up from the right, so units roll into units`() {
        assertEquals(listOf(0, 1, 2), rollColumns("₹99", "₹10"))
        assertEquals(listOf(null, 0, 1, 2), rollColumns("₹99", "₹100"))
        assertEquals(listOf(1, 2, 3), rollColumns("₹100", "₹99"))
        assertEquals(listOf(null, null), rollColumns(null, "₹5"))
    }

    @Test fun `a page staggers its first modules, then anything later is simply there`() {
        var now = 1_000L
        val sequence = EntranceSequence(enabled = true, now = { now })
        assertEquals(0, sequence.claim())
        assertEquals(1, sequence.claim())
        now += ENTRANCE_WINDOW_MS + 1
        assertNull(sequence.claim())
        assertNull(EntranceSequence(enabled = false).claim())
        val long = EntranceSequence(enabled = true, now = { now })
        assertEquals(ENTRANCE_MAX, generateSequence { long.claim() }.count())
    }

    @Test fun `staggered items start in order and all finish`() {
        assertEquals(0f, staggered(0f, 0, 10))
        assertEquals(1f, staggered(1f, 9, 10))
        assert(staggered(0.4f, 0, 10) > staggered(0.4f, 5, 10))
    }

    @Test fun `an amount reads as the new figure from the first frame of its roll`() {
        var amount by mutableStateOf(Paise(9_900))
        compose.setContent { MoneyMattersTheme { MoneyText(amount, MoneyTheme.type.metricHero, showPaise = false) } }
        compose.onNodeWithText("₹99").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { amount = Paise(1_00_000); Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("₹1,000").assertIsDisplayed()
        compose.onNodeWithText("₹99").assertDoesNotExist()
    }

    @Test fun `a toast leaves by itself, and the newest one wins`() {
        val toast = ToastState()
        compose.setContent { MoneyMattersTheme { ToastHost(toast) } }
        toast.show("Draft saved")
        compose.onNodeWithText("Draft saved").assertIsDisplayed()
        toast.show("Posted ₹250 · Swiggy")
        compose.onNodeWithText("Draft saved").assertDoesNotExist()
        compose.onNodeWithText("Posted ₹250 · Swiggy").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("Posted ₹250 · Swiggy").assertDoesNotExist()
    }

    @Test fun `swiping a toast up dismisses it`() {
        val toast = ToastState()
        compose.setContent { MoneyMattersTheme { ToastHost(toast) } }
        toast.show("Account added")
        compose.onNodeWithText("Account added").performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f, durationMillis = 80) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Account added").assertDoesNotExist()
    }
}
