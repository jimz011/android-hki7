package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

/** Tabs that overflow a narrow screen must not take the height of the page below them. */
class SettingsTabRowHeightTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun overflowingTabsLeaveRoomForThePage() {
        compose.setContent {
            Column(Modifier.size(width = 280.dp, height = 500.dp)) {
                SettingsTabRow(
                    tabs = (1..8).map { "t$it" to "A long tab $it" },
                    selected = "t1",
                    onSelect = {}
                )
                Box(Modifier.weight(1f).fillMaxWidth().testTag("page"))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("page").assertHeightIsAtLeast(380.dp)
    }
}
