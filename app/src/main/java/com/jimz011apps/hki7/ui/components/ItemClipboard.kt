package com.jimz011apps.hki7.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HKIButtonStack
import com.jimz011apps.hki7.data.HKICopiedItem
import com.jimz011apps.hki7.data.HKIEmptyStack
import com.jimz011apps.hki7.data.HKIPasteResult
import com.jimz011apps.hki7.data.HKIRoomWidget
import com.jimz011apps.hki7.data.HKISwipingStack
import com.jimz011apps.hki7.data.HKIUnknownWidget
import com.jimz011apps.hki7.data.fitsIn
import com.jimz011apps.hki7.ui.MainViewModel

/** Copying and pasting dashboard items in edit mode. */
class ItemClipboard(
    val item: HKICopiedItem?,
    val copy: (HKICopiedItem) -> Unit,
    val pasteInto: (stackId: String) -> Unit
)

/** Present only where items may be added, so null hides every copy and paste control. */
val LocalItemClipboard = compositionLocalOf<ItemClipboard?> { null }

@Composable
fun rememberItemClipboard(viewModel: MainViewModel, enabled: Boolean): ItemClipboard? {
    val item by viewModel.copiedItem.collectAsState()
    val context = LocalContext.current
    val copied = stringResource(R.string.item_copied)
    val duplicate = stringResource(R.string.item_paste_duplicate)
    return remember(viewModel, item, enabled, context, copied, duplicate) {
        if (!enabled) null else ItemClipboard(
            item = item,
            copy = {
                viewModel.copyItem(it)
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            },
            pasteInto = { stackId ->
                if (viewModel.pasteItemIntoStack(stackId) == HKIPasteResult.DUPLICATE) {
                    Toast.makeText(context, duplicate, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/** Edit-mode copy button, the counterpart of [EditRemoveBadge] in the opposite top corner. */
@Composable
fun BoxScope.EditCopyBadge(item: () -> HKICopiedItem) {
    val clipboard = LocalItemClipboard.current ?: return
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset(x = (-6).dp, y = (-6).dp)
            .size(20.dp)
            .zIndex(20f)
            .background(Color(0xFF3C3C3E), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape)
            .clip(CircleShape)
            .clickable { clipboard.copy(item()) },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.ContentCopy,
            contentDescription = stringResource(R.string.ui_copy_af74f7c),
            tint = Color.White,
            modifier = Modifier.size(11.dp)
        )
    }
}

/** Adds the copy button to any widget that has no header of its own to put it in. */
@Composable
fun CopyableWidget(widget: HKIRoomWidget, content: @Composable () -> Unit) {
    val hasHeaderMenu = widget is HKISwipingStack || widget is HKIEmptyStack ||
        (widget is HKIButtonStack && widget.stackType != "adaptive_lighting")
    if (LocalItemClipboard.current == null || hasHeaderMenu || widget is HKIUnknownWidget) {
        content()
        return
    }
    Box(Modifier.fillMaxWidth()) {
        content()
        EditCopyBadge { HKICopiedItem.Widget(widget) }
    }
}

/** Copy and Paste for a stack, in its edit-mode header. */
@Composable
fun StackClipboardMenu(stack: HKIRoomWidget) {
    val clipboard = LocalItemClipboard.current ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(24.dp)) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.ui_copy_af74f7c),
                tint = Color.Gray,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ui_copy_af74f7c)) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = {
                    open = false
                    clipboard.copy(HKICopiedItem.Widget(stack))
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.item_paste)) },
                leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                enabled = clipboard.item?.fitsIn(stack) == true,
                onClick = {
                    open = false
                    clipboard.pasteInto(stack.id)
                }
            )
        }
    }
    Spacer(Modifier.width(4.dp))
}

/** Pastes the copied widget into a view; shown beside "Add widget" once something is copied. */
@Composable
fun PasteWidgetButton(viewModel: MainViewModel, onPaste: () -> Unit, modifier: Modifier = Modifier) {
    val item by viewModel.copiedItem.collectAsState()
    if (item == null || item is HKICopiedItem.Badge) return
    GradientActionButton(
        onClick = onPaste,
        modifier = modifier.height(52.dp).shadow(10.dp, itemCornerShape())
    ) {
        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.item_paste), maxLines = 1)
    }
}
