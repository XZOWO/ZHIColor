package com.naivety.zhicolor.core

import org.junit.Assert.*
import org.junit.Test

class ScopeRestarterTest {
    private class Session(private val uid: CommandResult = CommandResult(0, "0"), private val failRestart: Boolean = false) : RootSession {
        val calls = mutableListOf<String>()
        var closed = false
        override fun run(command: String): CommandResult {
            calls += command
            return if (command == "id -u") uid else CommandResult(if (failRestart) 1 else 0, "")
        }
        override fun close() { closed = true }
    }
    @Test fun authorizationIsAttemptedBeforeScopeLookup() {
        val session = Session()
        val result = ScopeRestarter(RootSessionFactory { session }, {
            assertEquals(listOf("id -u"), session.calls)
            listOf("com.example.music")
        }).restart()
        assertEquals(RestartKind.FINISHED, result.kind)
        assertEquals(1, result.restarted)
        assertTrue(session.closed)
        assertEquals("am force-stop --user current 'com.example.music'", session.calls[1])
    }
    @Test fun deniedAuthorizationShowsGrantMessageAndDoesNotReadScopes() {
        val session = Session(CommandResult(1, "Permission denied"))
        val result = ScopeRestarter(RootSessionFactory { session }, { fail("scope must not be read before root grant"); null }).restart()
        assertEquals(RestartKind.ROOT_REQUIRED, result.kind)
        assertTrue(result.message().contains("授予 ZHIColor"))
        assertEquals(listOf("id -u"), session.calls)
        assertTrue(session.closed)
    }
    @Test fun noRootUidIsNotTreatedAsAuthorization() {
        val result = ScopeRestarter(RootSessionFactory { Session(CommandResult(0, "2000")) }, { emptyList() }).restart()
        assertEquals(RestartKind.ROOT_REQUIRED, result.kind)
    }
    @Test fun missingSuReturnsGrantHintWithoutManagerAssumptions() {
        val result = ScopeRestarter(RootSessionFactory { throw java.io.IOException("missing su") }, { emptyList() }).restart()
        assertEquals(RestartKind.ROOT_REQUIRED, result.kind)
    }
    @Test fun denialIsRetriedOnNextClick() {
        var opens = 0
        val restarter = ScopeRestarter(RootSessionFactory {
            opens++
            Session(CommandResult(if (opens == 1) 1 else 0, if (opens == 1) "denied" else "0"))
        }, { listOf("com.example.music") })
        assertEquals(RestartKind.ROOT_REQUIRED, restarter.restart().kind)
        assertEquals(1, restarter.restart().restarted)
        assertEquals(2, opens)
    }
    @Test fun inactiveFrameworkDoesNotUseRecommendedScopeAsActualScope() {
        val session = Session()
        val result = ScopeRestarter(RootSessionFactory { session }, { null }).restart()
        assertEquals(RestartKind.FRAMEWORK_REQUIRED, result.kind)
        assertEquals(listOf("id -u"), session.calls)
    }
    @Test fun emptyScopeDoesNotRestartAnything() {
        val session = Session()
        val result = ScopeRestarter(RootSessionFactory { session }, { emptyList() }).restart()
        assertEquals(RestartKind.EMPTY, result.kind)
        assertEquals(1, session.calls.size)
    }
    @Test fun commandFailureIsNotReportedAsRestartSuccess() {
        val result = ScopeRestarter(RootSessionFactory { Session(failRestart = true) }, { listOf("com.example.music") }).restart()
        assertEquals(0, result.restarted)
        assertEquals(1, result.failed)
        assertTrue(result.message().contains("失败"))
    }
    @Test fun scopeInputsAreValidatedAndDeduplicated() {
        val plan = ScopeRestartPolicy.plan(listOf("com.example.music", "com.example.music", "com.foo;reboot", "$(reboot)", "com.naivety.zhicolor", "android", "system"), "com.naivety.zhicolor")
        assertEquals(listOf("com.example.music"), plan.commands.map { it.packageName })
        assertTrue(plan.requiresDeviceRestart)
    }
    @Test fun systemUiUsesExactPidAndNoSystemServerKill() {
        val plan = ScopeRestartPolicy.plan(listOf("com.android.systemui", "system_server"), "com.naivety.zhicolor")
        assertEquals(1, plan.commands.size)
        assertTrue(plan.commands.single().command.contains("pidof com.android.systemui"))
        assertFalse(plan.commands.single().command.contains("system_server"))
        assertTrue(plan.requiresDeviceRestart)
    }
    @Test fun frameworkOnlyRequiresExplicitDeviceRestart() {
        val result = ScopeRestarter(RootSessionFactory { Session() }, { listOf("system") }).restart()
        assertEquals(0, result.restarted)
        assertTrue(result.requiresDeviceRestart)
        assertTrue(result.message().contains("重启设备"))
    }
    @Test fun selectiveRestartOnlyRestartsChosenActiveScopes() {
        val session = Session()
        val result = ScopeRestarter(RootSessionFactory { session }, {
            listOf("system", "com.android.systemui", "com.android.launcher", "com.coloros.smartsidebar")
        }).restart(listOf("com.coloros.smartsidebar"))
        assertEquals(RestartKind.FINISHED, result.kind)
        assertEquals(1, result.restarted)
        assertEquals(0, result.failed)
        assertFalse(result.requiresDeviceRestart)
        assertEquals(2, session.calls.size)
        assertTrue(session.calls[1].contains("com.coloros.smartsidebar:edgepanel"))
        assertFalse(session.calls[1].contains("com.android.systemui"))
    }
    @Test fun selectiveRestartIgnoresUnscopedPackages() {
        val session = Session()
        val result = ScopeRestarter(RootSessionFactory { session }, {
            listOf("com.android.systemui", "com.coloros.assistantscreen")
        }).restart(listOf("com.example.arbitrary"))
        assertEquals(RestartKind.EMPTY, result.kind)
        assertEquals(listOf("id -u"), session.calls)
    }
    @Test fun smartSideBarUsesPidofKillWithForceStopFallback() {
        val plan = ScopeRestartPolicy.plan(listOf("com.coloros.smartsidebar"), "com.naivety.zhicolor")
        assertEquals(1, plan.commands.size)
        val cmd = plan.commands.single().command
        assertTrue(cmd.contains("pidof com.coloros.smartsidebar com.coloros.smartsidebar:edgepanel com.coloros.smartsidebar:ui com.coloros.smartsidebar:setting"))
        assertTrue(cmd.contains("kill -TERM"))
        assertTrue(cmd.contains("am force-stop --user current 'com.coloros.smartsidebar'"))
        assertFalse(plan.requiresDeviceRestart)
    }
    @Test fun selectionPolicyDefaultsToAllWhenUnconfigured() {
        val available = listOf("com.android.systemui", "com.coloros.smartsidebar")
        val selected = ScopeRestartSelectionPolicy.resolveInitialSelection(
            available = available,
            configured = false,
            savedSelected = emptySet(),
        )
        assertEquals(available.toSet(), selected)
    }
    @Test fun selectionPolicyRestoresSavedIntersectionAndFallsBackWhenEmpty() {
        val available = listOf("com.android.systemui", "com.coloros.smartsidebar", "com.android.launcher")
        val restored = ScopeRestartSelectionPolicy.resolveInitialSelection(
            available = available,
            configured = true,
            savedSelected = setOf("com.coloros.smartsidebar", "com.removed.app"),
        )
        assertEquals(setOf("com.coloros.smartsidebar"), restored)

        val fallback = ScopeRestartSelectionPolicy.resolveInitialSelection(
            available = available,
            configured = true,
            savedSelected = setOf("com.removed.app"),
        )
        assertEquals(available.toSet(), fallback)
    }
}
