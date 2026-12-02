package com.naivety.zhicolor.ui.screen

import com.naivety.zhicolor.R
import org.junit.Assert.*
import org.junit.Test

class DynamicArtworkUiLogicTest {
    @Test
    fun frameRateFormattingUsesUnlimitedAt30() {
        assertEquals(
            "不限制",
            DynamicArtworkUiLogic.formatFrameRate(30, "不限制") { "$it fps" },
        )
        assertEquals(
            "15 fps",
            DynamicArtworkUiLogic.formatFrameRate(15, "不限制") { "$it fps" },
        )
    }

    @Test
    fun cacheLimitValidationChecksBounds64To8000() {
        assertEquals(64, DynamicArtworkUiLogic.validateCacheLimitInput("64"))
        assertEquals(8000, DynamicArtworkUiLogic.validateCacheLimitInput(" 8000 "))
        assertNull(DynamicArtworkUiLogic.validateCacheLimitInput("63"))
        assertNull(DynamicArtworkUiLogic.validateCacheLimitInput("8001"))
        assertNull(DynamicArtworkUiLogic.validateCacheLimitInput("abc"))
    }

    @Test
    fun filterAndSortAppsPlacesExcludedAppsFirstAndAppliesDefaultAndUserRules() {
        val apps = listOf(
            "com.spotify.music" to "Spotify",
            "com.ximalaya.ting.android" to "喜马拉雅",
            "com.apple.android.music" to "Apple Music",
        )
        val defaultRun = DynamicArtworkUiLogic.filterAndSortApps(
            apps = apps,
            query = "",
            excludedPackages = emptySet(),
            allowedDefaultPackages = emptySet(),
        )
        assertEquals(listOf("com.ximalaya.ting.android", "com.apple.android.music", "com.spotify.music"), defaultRun.map { it.packageName })
        assertTrue(defaultRun.first().excluded)
        assertFalse(defaultRun[1].excluded)

        // Allow Ximalaya and manually exclude Spotify -> Spotify floats to excluded group
        val customRun = DynamicArtworkUiLogic.filterAndSortApps(
            apps = apps,
            query = "",
            excludedPackages = setOf("com.spotify.music"),
            allowedDefaultPackages = setOf("com.ximalaya.ting.android"),
        )
        assertEquals(listOf("com.spotify.music", "com.apple.android.music", "com.ximalaya.ting.android"), customRun.map { it.packageName })
        assertTrue(customRun.first().excluded)
        assertFalse(customRun.last().excluded)
    }

    @Test
    fun statusAndOperationErrorMappingsCoverExpectedStates() {
        assertEquals(R.string.art_status_off, DynamicArtworkUiLogic.statusStringRes(false, "playing"))
        assertEquals(R.string.art_state_playing, DynamicArtworkUiLogic.statusStringRes(true, "playing"))
        assertEquals(R.string.art_state_played, DynamicArtworkUiLogic.statusStringRes(true, "played"))
        assertEquals(R.string.art_state_excluded, DynamicArtworkUiLogic.statusStringRes(true, "app_excluded"))
        assertEquals(R.string.art_state_no_motion, DynamicArtworkUiLogic.statusStringRes(true, "no_motion:confirmed_album_no_motion"))
        assertEquals(R.string.art_state_no_motion, DynamicArtworkUiLogic.statusStringRes(true, "unsupported:no_square_motion_asset"))
        assertEquals(R.string.art_state_unmatched, DynamicArtworkUiLogic.statusStringRes(true, "no_match"))
        assertEquals(R.string.art_state_unmatched, DynamicArtworkUiLogic.statusStringRes(true, "ambiguous:editions"))
        assertEquals(R.string.art_state_unmatched, DynamicArtworkUiLogic.statusStringRes(true, "retry_later:catalog_unconfirmed"))
        assertEquals(R.string.art_state_retry, DynamicArtworkUiLogic.statusStringRes(true, "retry_later:catalog_schema_changed"))
        assertEquals(R.string.art_state_retry, DynamicArtworkUiLogic.statusStringRes(true, "retry_later:timeout"))
        assertEquals(R.string.art_state_network_blocked, DynamicArtworkUiLogic.statusStringRes(true, "network_blocked:metered"))
        assertEquals(R.string.art_state_waiting, DynamicArtworkUiLogic.statusStringRes(true, "waiting"))
        assertEquals(R.string.art_err_no_motion, DynamicArtworkUiLogic.operationErrorRes("no_motion_cover"))
        assertEquals(R.string.art_err_netease_login, DynamicArtworkUiLogic.operationErrorRes("netease_login_required"))
    }

    @Test
    fun runtimeSnapshotStatusHandlesConnectionHooksSyncAndSurfaceChecks() {
        assertEquals(
            R.string.art_status_off,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = false,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 3L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = true, revision = 3L, hooks = true, state = "playing"),
            ),
        )
        assertEquals(
            R.string.art_state_no_surface,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = false,
                immersiveEnabled = false,
                expectedRevision = 3L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = true, revision = 3L, hooks = true, state = "waiting"),
            ),
        )
        assertEquals(
            R.string.scr_loading,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 3L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = false, timedOut = false),
            ),
        )
        assertEquals(
            R.string.art_state_disconnected,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 3L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = false, timedOut = true),
            ),
        )
        assertEquals(
            R.string.art_state_unsupported,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 3L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = true, revision = 3L, hooks = false, state = "waiting"),
            ),
        )
        assertEquals(
            R.string.art_state_syncing,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 4L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = true, revision = 3L, hooks = true, state = "waiting"),
            ),
        )
        assertEquals(
            R.string.art_state_playing,
            DynamicArtworkUiLogic.statusStringRes(
                enabled = true,
                cardEnabled = true,
                immersiveEnabled = true,
                expectedRevision = 4L,
                snapshot = DynamicArtworkUiLogic.RuntimeStatusSnapshot(received = true, revision = 4L, hooks = true, active = true, state = "playing"),
            ),
        )
    }
}
