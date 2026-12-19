package com.naivety.zhicolor.bridge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.naivety.zhicolor.ui.screen.LyricsScreen
import com.naivety.zhicolor.ui.theme.AppTheme

/** Debug-only host for the actual settings composable on an isolated emulator. */
class LyricsSettingsPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BridgeSettings.initialize(this)
        setContent {
            AppTheme {
                ProvideCouiMenuBackdrop(isolateContent = false) { windowSource ->
                    Box(Modifier.fillMaxSize().then(windowSource)) {
                        LyricsScreen()
                    }
                }
            }
        }
    }
}
