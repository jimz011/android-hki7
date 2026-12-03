package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.jimz011apps.hki7.R

/** "Select all" / "Deselect all" for a multi-select list. Each button is disabled when it would
 *  change nothing. */
@Composable
fun SelectAllRow(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onSelectAll, enabled = selectedCount < totalCount) {
            Text(stringResource(R.string.select_all))
        }
        TextButton(onClick = onDeselectAll, enabled = selectedCount > 0) {
            Text(stringResource(R.string.deselect_all))
        }
    }
}
