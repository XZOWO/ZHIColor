package com.naivety.zhicolor.access

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.R
import com.naivety.zhicolor.localization.AppLanguage
import com.naivety.zhicolor.ui.components.background.AmbientFlowArtwork
import com.naivety.zhicolor.ui.components.background.ArtworkMusicBackground
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.LocalBackgroundCouiBackdrop
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiInfoItem
import com.naivety.zhicolor.ui.components.coui.ZhiMenu

@Composable
internal fun AccessGateScreen(state: AccessState) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val scheme = CouiTheme.colorScheme
    val surface = scheme.background
    val foreground = scheme.onSurface
    val secondary = scheme.onSurfaceVariant
    val ambientArtwork = remember(systemDark) { AmbientFlowArtwork.obtain(systemDark) }
    val bgCouiBackdrop = rememberCouiBackdrop(diagnosticName = "gate-bg")
    val scrollState = rememberScrollState()
    val overscrollEffect = rememberCouiOverscrollEffect()
    var languageVisible by rememberSaveable { mutableStateOf(false) }
    val languageAnchor = rememberCouiMenuAnchor()
    val language = AppLanguage.current(context)
    val languageLabels = listOf(stringResource(R.string.about_language_system), "简体中文", "English")
    val languageItems = remember(language, languageLabels) {
        AppLanguage.entries.mapIndexed { index, entry ->
            CouiMenuItem(
                value = entry,
                text = languageLabels[index],
                selected = language == entry,
            )
        }
    }

    ProvideCouiMenuBackdrop(isolateContent = false) { windowSource ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(windowSource)
                .clipToBounds()
                .background(surface),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .couiBackdrop(bgCouiBackdrop)
                    .background(surface),
            ) {
                ArtworkMusicBackground(
                    artwork = ambientArtwork,
                    playing = true,
                    active = true,
                    modifier = Modifier.fillMaxSize(),
                    trackKey = AmbientFlowArtwork.trackKey(systemDark),
                )
            }
            CompositionLocalProvider(
                LocalBackgroundCouiBackdrop provides bgCouiBackdrop,
                LocalArtworkBackgroundActive provides true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .couiVerticalScroll(state = scrollState, overscrollEffect = overscrollEffect)
                        .padding(horizontal = 6.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        text = "ZHIColor",
                        style = TextStyle(
                            color = foreground,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    BasicText(
                        text = stringResource(R.string.access_title),
                        modifier = Modifier.padding(top = 12.dp, start = 24.dp, end = 24.dp),
                        style = TextStyle(
                            color = foreground,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        ),
                    )
                    BasicText(
                        text = stringResource(R.string.access_description),
                        modifier = Modifier.padding(top = 8.dp, bottom = 20.dp, start = 24.dp, end = 24.dp),
                        style = TextStyle(
                            color = secondary,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            textAlign = TextAlign.Center,
                        ),
                    )
                    GlassGroup {
                        ZhiInfoItem(
                            title = stringResource(R.string.access_root),
                            value = when (state.root) {
                                AccessStatus.CHECKING, AccessStatus.UNKNOWN -> stringResource(R.string.access_checking)
                                AccessStatus.GRANTED -> stringResource(R.string.access_granted)
                                AccessStatus.REQUIRED -> stringResource(R.string.access_required)
                            },
                            valueColor = if (state.root == AccessStatus.GRANTED) {
                                scheme.accentOnSurface
                            } else {
                                scheme.onSurfaceVariant
                            },
                            position = GroupItemPosition.First,
                        )
                        ZhiDivider()
                        ZhiInfoItem(
                            title = stringResource(R.string.access_framework),
                            value = when (state.framework) {
                                AccessStatus.CHECKING, AccessStatus.UNKNOWN -> stringResource(R.string.access_checking)
                                AccessStatus.GRANTED -> stringResource(R.string.access_enabled)
                                AccessStatus.REQUIRED -> stringResource(R.string.access_required)
                            },
                            valueColor = if (state.framework == AccessStatus.GRANTED) {
                                scheme.accentOnSurface
                            } else {
                                scheme.onSurfaceVariant
                            },
                            position = GroupItemPosition.Last,
                        )
                    }
                    Spacer(Modifier.height(22.dp))
                    Box {
                        Button(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .couiMenuAnchor(languageAnchor),
                            text = stringResource(R.string.access_language),
                            onClick = { languageAnchor.open { languageVisible = true } },
                            style = CouiButtonStyle.Secondary,
                        )
                        ZhiMenu(
                            expanded = languageVisible,
                            onDismissRequest = { languageVisible = false },
                            items = languageItems,
                            onItemClick = { item ->
                                languageVisible = false
                                AppLanguage.set(context, item.value)
                            },
                            showSelectionCheckmark = true,
                            anchor = languageAnchor,
                        )
                    }
                }
            }
        }
    }
}
