package com.naivety.zhicolor.ui.components

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.input.CouiHapticFeedback
import com.itos.coui.input.performCouiHapticFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.R
import com.naivety.zhicolor.core.ScopeRestartController
import com.naivety.zhicolor.core.ScopeRestartPolicy
import com.naivety.zhicolor.core.ScopeRestartSelectionStore
import com.naivety.zhicolor.home.FrameworkBridge
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiMenu
import com.naivety.zhicolor.ui.components.coui.groupItemMinHeight
import com.naivety.zhicolor.ui.components.coui.groupItemVerticalPadding
import com.naivety.zhicolor.ui.components.coui.resolveGroupPosition
import java.util.Locale

private data class ScopeOption(val packageName: String, val label: String)

@Composable
internal fun ScopeRestartActionButton(
    modifier: Modifier = Modifier,
    iconTint: Color = CouiTheme.colorScheme.onSurface,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val busy by ScopeRestartController.busy.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var pickerVisible by remember { mutableStateOf(false) }
    var scopeOptions by remember { mutableStateOf<List<ScopeOption>>(emptyList()) }
    var selectedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }

    val menuItems = listOf(
        CouiMenuItem(
            value = Unit,
            text = stringResource(if (busy) R.string.scr_restarting else R.string.scr_restart_scope),
            enabled = !busy,
        ),
    )

    val moreLabel = stringResource(R.string.scr_more)
    val anchor = rememberCouiMenuAnchor()
    val buttonSource = remember { MutableInteractionSource() }
    val pressed by buttonSource.collectIsPressedAsState()

    Box(modifier) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .couiMenuAnchor(anchor)
                .graphicsLayer { alpha = if (pressed) 0.55f else 1f }
                .semantics { contentDescription = moreLabel }
                .clickable(
                    interactionSource = buttonSource,
                    indication = null,
                    role = Role.Button,
                    onClick = { if (expanded) expanded = false else anchor.open { expanded = true } },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(22.dp)) {
                val r = 1.95.dp.toPx()
                val cy = size.height / 2f
                drawCircle(color = iconTint, radius = r, center = Offset(size.width * 0.18f, cy))
                drawCircle(color = iconTint, radius = r, center = Offset(size.width * 0.50f, cy))
                drawCircle(color = iconTint, radius = r, center = Offset(size.width * 0.82f, cy))
            }
        }
        ZhiMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            items = menuItems,
            onItemClick = {
                expanded = false
                if (busy) return@ZhiMenu
                val activeScopes = FrameworkBridge.selectedScope()
                if (activeScopes == null) {
                    Toast.makeText(
                        context.applicationContext,
                        R.string.scr_framework_required,
                        Toast.LENGTH_LONG,
                    ).show()
                    return@ZhiMenu
                }
                val restartable = ScopeRestartPolicy.restartablePackages(activeScopes, context.packageName)
                if (restartable.isEmpty()) {
                    val messageRes = if (ScopeRestartPolicy.hasSystemFrameworkScope(activeScopes)) {
                        R.string.scr_scope_system
                    } else {
                        R.string.scr_scope_empty
                    }
                    Toast.makeText(context.applicationContext, messageRes, Toast.LENGTH_LONG).show()
                    return@ZhiMenu
                }
                val pm = context.packageManager
                val options = restartable.map { pkg ->
                    val label = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim()
                    }.getOrNull().orEmpty().ifBlank { pkg }
                    ScopeOption(pkg, label)
                }.sortedWith(compareBy({ it.label.lowercase(Locale.getDefault()) }, { it.packageName }))
                scopeOptions = options
                selectedPackages = ScopeRestartSelectionStore.resolveInitialSelection(
                    context,
                    options.map { it.packageName },
                )
                pickerVisible = true
            },
            dark = dark,
            anchor = anchor,
            offset = DpOffset(0.dp, 4.dp),
        )
    }

    ZhiBottomSheet(
        visible = pickerVisible,
        onDismissRequest = { pickerVisible = false },
        title = stringResource(R.string.scr_restart_scope),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
        ) {
            GlassGroup(insideSheet = true) {
                scopeOptions.forEachIndexed { index, option ->
                    if (index > 0) ZhiDivider()
                    val pos = resolveGroupPosition(index, scopeOptions.size)
                    val checked = option.packageName in selectedPackages
                    val source = remember(option.packageName) { MutableInteractionSource() }
                    Item(
                        modifier = Modifier
                            .defaultMinSize(minHeight = groupItemMinHeight(pos))
                            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
                            .toggleable(
                                value = checked,
                                interactionSource = source,
                                indication = null,
                                role = Role.Checkbox,
                                onValueChange = { next ->
                                    view.performCouiHapticFeedback(CouiHapticFeedback.Switch)
                                    selectedPackages = if (next) {
                                        selectedPackages + option.packageName
                                    } else {
                                        selectedPackages - option.packageName
                                    }
                                },
                            ),
                        summary = if (option.label != option.packageName) {
                            {
                                CouiText(
                                    text = option.packageName,
                                    kind = CouiTextKind.ItemSummary,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            null
                        },
                        trailing = {
                            Spacer(Modifier.width(12.dp))
                            Checkbox(checked = checked)
                        },
                        dark = dark,
                        contentPadding = groupItemVerticalPadding(pos),
                    ) {
                        CouiText(
                            text = option.label,
                            kind = CouiTextKind.ItemTitle,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
            val allSelected = scopeOptions.isNotEmpty() && selectedPackages.size == scopeOptions.size
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.horizontalMargin, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(if (allSelected) R.string.scr_deselect_all else R.string.scr_select_all),
                    onClick = {
                        selectedPackages = if (allSelected) {
                            emptySet()
                        } else {
                            scopeOptions.map { it.packageName }.toSet()
                        }
                    },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_cancel),
                    onClick = { pickerVisible = false },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_restart_action),
                    enabled = selectedPackages.isNotEmpty() && !busy,
                    onClick = {
                        val chosen = selectedPackages
                        ScopeRestartSelectionStore.saveSelection(context, chosen)
                        pickerVisible = false
                        ScopeRestartController.request(context, chosen.toList())
                    },
                    style = CouiButtonStyle.Primary,
                    dark = dark,
                )
            }
        }
    }
}
