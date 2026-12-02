package com.naivety.zhicolor.access

internal enum class AccessStatus { UNKNOWN, CHECKING, GRANTED, REQUIRED }

internal enum class RootCheck { NONE, INITIAL_REQUEST, RECHECK }

internal data class AccessState(
    val root: AccessStatus = AccessStatus.UNKNOWN,
    val framework: AccessStatus = AccessStatus.UNKNOWN,
    val gateLatched: Boolean = false,
) {
    val allowed: Boolean get() = AccessPolicy.mayEnter(root, framework)
    /** Only a completed negative check or a disconnected framework revokes access. */
    val accessRevoked: Boolean get() = root == AccessStatus.REQUIRED || framework == AccessStatus.REQUIRED
    /** Show the permission gate only after detecting missing access, staying latched until restored. */
    val showGate: Boolean get() = AccessPolicy.shouldShowGate(root, framework, gateLatched)

    fun updated(
        root: AccessStatus = this.root,
        framework: AccessStatus = this.framework,
    ): AccessState {
        val nextRevoked = root == AccessStatus.REQUIRED || framework == AccessStatus.REQUIRED
        val nextAllowed = AccessPolicy.mayEnter(root, framework)
        val nextLatched = when {
            nextRevoked -> true
            nextAllowed -> false
            else -> gateLatched
        }
        return copy(root = root, framework = framework, gateLatched = nextLatched)
    }
}

internal object AccessPolicy {
    /** Keep this process's verified result visible while a foreground recheck is pending. */
    fun statusDuringCheck(previous: AccessStatus): AccessStatus =
        if (previous == AccessStatus.GRANTED) AccessStatus.GRANTED else AccessStatus.CHECKING

    fun mayEnter(root: AccessStatus, framework: AccessStatus): Boolean =
        root == AccessStatus.GRANTED && framework == AccessStatus.GRANTED

    /** Keep the gate hidden during silent startup detection; only show once a missing permission is confirmed. */
    fun shouldShowGate(
        root: AccessStatus,
        framework: AccessStatus,
        gateLatched: Boolean = false,
    ): Boolean = root == AccessStatus.REQUIRED || framework == AccessStatus.REQUIRED ||
        (gateLatched && !mayEnter(root, framework))

    /**
     * An initial `active == false` emission before XposedService finishes binding is not a disconnection.
     * Only losing an already-connected service immediately revokes framework access.
     */
    fun frameworkStatusOnDisconnect(
        previous: AccessStatus,
        wasConnected: Boolean,
    ): AccessStatus = if (wasConnected) AccessStatus.REQUIRED else previous

    fun rootGranted(exitCode: Int, output: String): Boolean =
        exitCode == 0 && output.lineSequence().filter(String::isNotBlank).lastOrNull()?.trim() == "0"

    fun frameworkGranted(connected: Boolean, scopes: List<String>?): Boolean =
        connected && scopes != null && "com.android.systemui" in scopes &&
            scopes.any { it == "system" || it == "android" || it == "system_server" }

    fun rootCheck(previouslyGranted: Boolean, attemptedInProcess: Boolean, busy: Boolean): RootCheck = when {
        busy -> RootCheck.NONE
        previouslyGranted -> RootCheck.RECHECK
        !attemptedInProcess -> RootCheck.INITIAL_REQUEST
        else -> RootCheck.NONE
    }
}
