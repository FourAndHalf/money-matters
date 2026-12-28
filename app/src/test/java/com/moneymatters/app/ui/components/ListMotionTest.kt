package com.moneymatters.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.LocalReducedMotion
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h852dp-xxhdpi")
class ListMotionTest {

    @get:Rule val compose = createComposeRule()

    private var rows by mutableStateOf(listOf("Dining", "Groceries", "Shopping"))

    private fun show(reducedMotion: Boolean = false, content: @Composable () -> Unit = { Rows() }) = compose.setContent {
        MoneyMattersTheme { CompositionLocalProvider(LocalReducedMotion provides reducedMotion) { Column { content() } } }
    }

    @Composable
    private fun Rows() = AnimatedRows(rows, key = { it }) { row, _ -> Text(row, Modifier.height(48.dp)) }

    /** Makes a change and stops the clock [millis] into its animation. */
    private fun midway(millis: Long = 64, change: () -> Unit) {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { change(); Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(millis)
    }

    private fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top.value

    private fun settle() { compose.mainClock.autoAdvance = true; compose.waitForIdle() }

    @Test fun `a row that goes keeps its place while it folds`() {
        assertEquals(listOf("a", "b", "c"), withLeaving(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(listOf("a", "b", "c", "d"), withLeaving(listOf("a", "b", "c"), listOf("c", "d")))
        assertEquals(listOf("a", "b"), withLeaving(listOf("a", "b"), emptyList()))
        assertEquals(listOf("b", "a"), withLeaving(listOf("a", "b"), listOf("b", "a")))
    }

    @Test fun `a row folds away and the ones below follow it up`() {
        show()
        val before = top("Shopping")
        midway { rows = listOf("Dining", "Shopping") }
        compose.onNodeWithText("Groceries").assertExists()
        assertTrue(top("Shopping") < before && top("Shopping") > top("Dining") + 48f)
        settle()
        compose.onNodeWithText("Groceries").assertDoesNotExist()
        assertEquals(48f, top("Shopping") - top("Dining"), 0.5f)
    }

    @Test fun `a new row unfolds, and one that changes its mind comes back`() {
        show()
        midway { rows = listOf("Dining", "Fuel", "Groceries", "Shopping") }
        assertTrue(top("Groceries") - top("Dining") in 48.5f..95.5f)
        midway { rows = listOf("Dining", "Groceries", "Shopping") }
        midway { rows = listOf("Dining", "Fuel", "Groceries", "Shopping") }
        settle()
        assertEquals(96f, top("Groceries") - top("Dining"), 0.5f)
    }

    @Test fun `a renamed row slides to its new place`() {
        show()
        midway { rows = listOf("Shopping", "Dining", "Groceries") }
        assertTrue("on its way, at ${top("Shopping")}", top("Shopping") in 1f..95f)
        settle()
        assertEquals(0f, top("Shopping"), 0.5f)
        assertEquals(48f, top("Dining"), 0.5f)
    }

    @Test fun `with reduced motion rows are simply in their new places`() {
        show(reducedMotion = true)
        midway(millis = 0) { rows = listOf("Shopping", "Dining", "Groceries") }
        assertEquals(0f, top("Shopping"), 0.5f)
        settle()
        midway(millis = 200) { rows = listOf("Shopping", "Groceries") }
        settle()
        assertEquals(48f, top("Groceries"), 0.5f)
    }

    @Test fun `a message folds away with its words still in it`() {
        var error by mutableStateOf<String?>("There is already one called Dining")
        show { UnfoldWith(error) { Text(it) } }
        compose.onNodeWithText("There is already one called Dining").assertIsDisplayed()
        midway(millis = 32) { error = null }
        compose.onNodeWithText("There is already one called Dining").assertExists()
        settle()
        compose.onNodeWithText("There is already one called Dining").assertDoesNotExist()
    }
}
