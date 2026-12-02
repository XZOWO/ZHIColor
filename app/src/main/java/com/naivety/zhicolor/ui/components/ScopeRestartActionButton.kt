package com.naivety.zhicolor.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.naivety.zhicolor.R
import com.naivety.zhicolor.core.ScopeRestartController
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ScopeRestartActionButton(
    modifier: Modifier = Modifier,
    iconTint: Color = MiuixTheme.colorScheme.onSurface,
) {
    val context = LocalContext.current
    val busy by ScopeRestartController.busy.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Box(modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
        IconButton(onClick = { expanded = !expanded }, minHeight = 48.dp, minWidth = 48.dp) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(R.string.scr_more),
                tint = iconTint,
            )
        }
        GlassDropdownMenu(
            show = expanded,
            anchorBounds = bounds,
            minWidth = 208.dp,
            onDismissRequest = { expanded = false },
        ) {
            GlassMenuItem(
                title = stringResource(if (busy) R.string.scr_restarting else R.string.scr_restart_scope),
                onClick = {
                    expanded = false
                    if (!busy) ScopeRestartController.request(context)
                },
            )
        }
    }
}
