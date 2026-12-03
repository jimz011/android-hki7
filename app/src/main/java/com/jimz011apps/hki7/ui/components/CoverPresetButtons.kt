package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

private const val SUPPORT_SET_POSITION = 4

/** Whether the cover takes a position, not just open/close. */
val HAEntity.coverSupportsPosition: Boolean
    get() {
        val features = attributes?.get("supported_features")?.jsonPrimitive?.intOrNull
        return if (features != null) features and SUPPORT_SET_POSITION != 0
        else attributes?.containsKey("current_position") == true
    }

private val CoverPresets = listOf(0, 25, 75, 100)

/** Quick 0 / 25 / 75 / 100 % buttons under a cover's position slider. */
@Composable
fun CoverPresetRow(current: Int, accent: Color, onSelect: (Int) -> Unit) {
    val appColors = LocalHKIAppColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CoverPresets.forEach { preset ->
            val selected = abs(current - preset) <= 2
            Surface(
                modifier = Modifier.width(66.dp).height(36.dp),
                shape = RoundedCornerShape(18.dp),
                color = if (selected) accent.copy(alpha = 0.24f) else appColors.subtleSurface,
                border = BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.6f) else appColors.onMuted.copy(alpha = 0.12f)),
            ) {
                Box(Modifier.fillMaxSize().clickable { onSelect(preset) }, contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.ui_text_fc9db15, preset),
                        color = if (selected) appColors.onSurface else appColors.onMuted,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
