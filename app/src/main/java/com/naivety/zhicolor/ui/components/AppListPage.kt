package com.naivety.zhicolor.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naivety.zhicolor.ui.theme.headerBlur
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.theme.headerBlurSource
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurState
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurStyle
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppListPage(
    title: String,
    bottomPadding: Dp,
    actions: @Composable RowScope.() -> Unit = {},
    background: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val header = MiuixScrollBehavior()
    val blur = rememberHeaderBlurState()
    val style = rememberHeaderBlurStyle()
    val artworkBackground = LocalArtworkBackgroundActive.current
    Box(Modifier.fillMaxSize()) {
        if (background != null) {
            Box(Modifier.fillMaxSize().headerBlurSource(blur)) { background() }
        }
        Scaffold(
            containerColor = if (background == null && !artworkBackground) MiuixTheme.colorScheme.background else Color.Transparent,
            contentWindowInsets = WindowInsets.systemBars,
            topBar = {
                val headerFg = rememberHeaderForegroundColor()
                TopAppBar(
                    title = title,
                    actions = actions,
                    scrollBehavior = header,
                    color = Color.Transparent,
                    titleColor = headerFg,
                    largeTitleColor = headerFg,
                    subtitleColor = headerFg.copy(alpha = 0.72f),
                    modifier = Modifier.headerBlur(blur, style),
                )
            },
        ) { safe ->
            val listState = rememberLazyListState()
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().headerBlurSource(blur).nestedScroll(header.nestedScrollConnection),
                    contentPadding = PaddingValues(top = safe.calculateTopPadding() + 8.dp,
                        bottom = safe.calculateBottomPadding() + bottomPadding + 20.dp),
                    content = content,
                )
                AppVerticalScrollbar(
                    state = listState,
                    topPadding = safe.calculateTopPadding() + 6.dp,
                    bottomPadding = safe.calculateBottomPadding() + bottomPadding + 8.dp,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}
