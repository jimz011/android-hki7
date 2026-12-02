package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SliderCallbackRegressionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun coverControlsUseNewCallbacksAfterAHomeAssistantConfirmation() {
        val generation = mutableIntStateOf(0)
        val position = mutableFloatStateOf(0.5f)
        val tilt = mutableFloatStateOf(0.5f)
        val positionCalls = mutableListOf<Int>()
        val tiltCalls = mutableListOf<Int>()
        compose.setContent {
            val current = generation.intValue
            MaterialTheme {
                Row {
                    VerticalSlider(position.floatValue, { position.floatValue = it },
                        { positionCalls += current }, modifier = Modifier.testTag("position"))
                    CoverTiltSlider(tilt.floatValue, { tilt.floatValue = it },
                        { tiltCalls += current }, modifier = Modifier.testTag("tilt"))
                }
            }
        }
        for (tag in listOf("position", "tilt")) compose.onNodeWithTag(tag).performTouchInput { click(center) }
        compose.runOnIdle {
            generation.intValue = 1
            position.floatValue = 0.8f
            tilt.floatValue = 0.8f
        }
        compose.waitForIdle()
        for (tag in listOf("position", "tilt")) compose.onNodeWithTag(tag).performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(listOf(0, 1), positionCalls)
            assertEquals(listOf(0, 1), tiltCalls)
        }
    }

    @Test
    fun colourWheelUsesNewCallbacksAfterRecomposition() {
        val generation = mutableIntStateOf(0)
        val changes = mutableListOf<Int>()
        val finishes = mutableListOf<Int>()
        compose.setContent {
            val current = generation.intValue
            MaterialTheme {
                ColorWheel(listOf(255, 0, 0), { changes += current }, { finishes += current },
                    modifier = Modifier.testTag("wheel"))
            }
        }
        compose.onNodeWithTag("wheel").performTouchInput { click(center) }
        compose.runOnIdle { generation.intValue = 1 }
        compose.waitForIdle()
        compose.onNodeWithTag("wheel").performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(listOf(0, 1), changes)
            assertEquals(listOf(0, 1), finishes)
        }
    }
}
