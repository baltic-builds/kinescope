package com.kinescope.app

import kotlin.math.exp

// Patch 45, redrawn in patch 51: the rules behind the Home bypass dashboard, as plain data so they can be unit-tested
// on the JVM (`BypassDashboardTest`). `BypassDashboard.kt` only maps the real states into [BypassDashInputs], draws the
// [BypassDashboardModel] it gets back and forwards taps; it decides nothing itself.
//
// Patch 52: the card has ONE switch for the YouTube bypass (the "Watch YouTube" button, once "Unblock YouTube", moved below the
// card and the two no longer repeat each other), and the strategies were a drop-down with an "automatic" switch under it.
// Patch 54 removed the drop-down and stars; patch 58 restores only a compact five-entry menu while automatic is off.
// The full manual choice remains at the bottom of Settings; stars and the old dashboard model code stay gone.
// Patch 55: no speed on the card any more (neither the download's nor the tunnel's); a heartbeat line says whether the bypass
// carries traffic: a green pulse while it does, a red flat line when the connection is lost (`DashPulse`, `HeartbeatLine`).
// Patch 56: a refresh button in the card's top-right corner (`showRefresh`, `refreshEnabled`); a random check counts as a quiet
// check for the card (`searchBackground`), so the controls stay while it runs.
//
// Two different things are called "bypass" in this app:
// - DOWNLOADS: Kinescope's own downloads go through a verified ByeDPI strategy when `DpiPrefs.isEnabled` is on (the
//   default). Since patch 51 that switch lives in Settings only; the dashboard does not offer it.
// - YOUTUBE APP: the YouTube-only `VpnService` tunnel (`BypassVpnService`). The dashboard has its on/off switch.

/** The state of the YouTube-only tunnel, reduced to what the dashboard needs. */
internal enum class TunnelPhase { OFF, STARTING, ACTIVE }

/** Everything the dashboard reacts to, as primitives. [waysReady] is the size of the verified strategy chain. */
internal data class BypassDashInputs(
    val waysReady: Int,
    val tunnel: TunnelPhase,
    /** The verdict of the tunnel's last traffic window; only meaningful while the tunnel is active. */
    val flow: FlowVerdict,
    val searching: Boolean,
    /** A refresh or an update: quiet; downloads keep using the stored ways and the controls stay usable. */
    val searchBackground: Boolean,
    val activeDownloads: Int,
    /** The tunnel stopped on an error (no route, engine failed, ...) and says so; only meaningful while it is off. */
    val tunnelError: Boolean = false
)

internal enum class DashHeadline {
    /** A strategy search the user started and can see. */
    CHECKING,

    /** Nothing is verified yet and nothing is running: the only thing to do is to check the ways. */
    SETUP,
    ON,
    OFF
}

internal enum class DashTunnelState {
    OFF,
    STARTING,
    ON,

    /** The tunnel is up and the YouTube app keeps sending, but almost nothing comes back (`FlowVerdict.ONE_WAY`). */
    NO_ANSWER
}

internal enum class DashCheckHint { NONE, WAIT_DOWNLOAD }

/**
 * Patch 55: what the heartbeat line shows. [ALIVE]: the bypass carries traffic (a green pulse). [LOST]: the connection is lost
 * (a red flat line): the tunnel is up but nothing comes back, or it stopped on an error. [IDLE]: nothing to report, the bypass is
 * off by choice or still starting (a muted flat line, so a switch that was turned off on purpose does not look like an alarm).
 */
internal enum class DashPulse { ALIVE, LOST, IDLE }

internal data class BypassDashboardModel(
    val headline: DashHeadline,
    val tunnel: DashTunnelState,
    /** The "Watch YouTube" button below the card (starts the tunnel when it is off, then opens the chosen app). */
    val openEnabled: Boolean,
    /** The YouTube switch, the automatic-strategy switch and the button below the card. */
    val showControls: Boolean,
    /** Choosing a strategy: not while a search is changing the results. */
    val strategiesEnabled: Boolean,
    /** The progress strip of a running search (it always has Stop). */
    val showSearchStrip: Boolean,
    /** The primary "Check the ways" button of the not-set-up state. */
    val showSetupAction: Boolean,
    /** Whether a new check may start now (the same rule as the Test button in Settings). */
    val checkEnabled: Boolean,
    val checkHint: DashCheckHint,
    /** Patch 55: the heartbeat line of the card. */
    val pulse: DashPulse,
    /** Patch 56: the refresh button in the card's top-right corner (it checks five random ways) and whether it can be pressed now. */
    val showRefresh: Boolean,
    val refreshEnabled: Boolean
)

internal fun bypassDashboardModel(inputs: BypassDashInputs): BypassDashboardModel {
    val ready = inputs.waysReady > 0
    val tunnelOff = inputs.tunnel == TunnelPhase.OFF
    val tunnelStarting = inputs.tunnel == TunnelPhase.STARTING
    // Kinescope 001: an active connection must remain stoppable.
    val visibleCheck = inputs.searching && !inputs.searchBackground && tunnelOff
    val downloadsBusy = inputs.activeDownloads > 0
    val busyWithCheck = visibleCheck

    val headline = when {
        visibleCheck -> DashHeadline.CHECKING
        tunnelOff && !ready -> DashHeadline.SETUP
        tunnelOff -> DashHeadline.OFF
        else -> DashHeadline.ON
    }
    val controls = ready && !busyWithCheck

    // A new check needs the engine to itself: no other check, no tunnel, no running download (as in Settings).
    val checkIdle = !inputs.searching && tunnelOff
    val checkEnabled = checkIdle && !downloadsBusy

    val tunnelState = when (inputs.tunnel) {
        TunnelPhase.OFF -> DashTunnelState.OFF
        TunnelPhase.STARTING -> DashTunnelState.STARTING
        TunnelPhase.ACTIVE ->
            if (inputs.flow == FlowVerdict.ONE_WAY) DashTunnelState.NO_ANSWER else DashTunnelState.ON
    }

    return BypassDashboardModel(
        headline = headline,
        tunnel = tunnelState,
        // Patch 64: the tunnel has no switch any more ("Watch YouTube" starts it); a tunnel that is still starting is not pressed twice.
        openEnabled = controls && !tunnelStarting,
        showControls = controls,
        strategiesEnabled = controls && !inputs.searching,
        showSearchStrip = inputs.searching,
        showSetupAction = headline == DashHeadline.SETUP && !inputs.searching,
        checkEnabled = checkEnabled,
        checkHint = if (checkIdle && downloadsBusy) DashCheckHint.WAIT_DOWNLOAD else DashCheckHint.NONE,
        pulse = when (tunnelState) {
            DashTunnelState.ON -> DashPulse.ALIVE
            DashTunnelState.NO_ANSWER -> DashPulse.LOST
            DashTunnelState.STARTING -> DashPulse.IDLE
            DashTunnelState.OFF -> if (inputs.tunnelError) DashPulse.LOST else DashPulse.IDLE
        },
        // Patch 64: always there and always usable: a press stops whatever runs (downloads, the tunnel, a search), refreshes and starts
        // them again (`ForceRefresh`).
        showRefresh = true,
        refreshEnabled = true
    )
}

/**
 * The shape of one heartbeat, as a height from -0.32 (the dip after the spike) to 1.0 (the spike) for a position [t] within the
 * beat (0 to 1): a small rise (the P wave), a dip, the spike (the R wave), a dip and a broad low swell (the T wave), the rest
 * lying on the baseline. Plain maths so the shape is unit-tested (`HeartbeatShapeTest`); it lives with the dashboard's model so the drawing code (`HeartbeatLine`) has nothing to test.
 */
internal fun heartbeatSample(t: Float): Float {
    fun bump(center: Float, width: Float, height: Float): Float {
        val d = (t - center) / width
        return height * exp(-0.5f * d * d)
    }
    return bump(0.16f, 0.035f, 0.14f) +
        bump(0.36f, 0.012f, -0.20f) +
        bump(0.40f, 0.014f, 1.00f) +
        bump(0.44f, 0.012f, -0.32f) +
        bump(0.66f, 0.05f, 0.26f)
}

/** Patch 90: how the big round button on Home looks: ready to be pressed, busy (a ring turns round it), on, or failed. */
internal enum class DashPower { IDLE, BUSY, ON, FAILED }

/** Patch 90: what a tap on the big round button does. */
internal enum class DashTap { START_CHECK, STOP_CHECK, OPEN_APP, STOP_TUNNEL }

internal data class DashPowerState(val look: DashPower, val tap: DashTap, val enabled: Boolean)

/**
 * Patch 90: the one round button of the Home card, one meaning per state: it checks the ways while nothing is set up, stops a running
 * check, starts YouTube access and opens the chosen app (the same action as "Watch YouTube" below it), and turns access off while it
 * is on or starting. A failed start or a connection that sends but gets no answer shows red.
 */
internal fun dashPower(model: BypassDashboardModel, tunnelError: Boolean): DashPowerState = when {
    model.headline == DashHeadline.CHECKING -> DashPowerState(DashPower.BUSY, DashTap.STOP_CHECK, true)
    model.headline == DashHeadline.SETUP -> DashPowerState(DashPower.IDLE, DashTap.START_CHECK, model.checkEnabled)
    model.tunnel == DashTunnelState.STARTING -> DashPowerState(DashPower.BUSY, DashTap.STOP_TUNNEL, true)
    model.tunnel == DashTunnelState.ON -> DashPowerState(DashPower.ON, DashTap.STOP_TUNNEL, true)
    model.tunnel == DashTunnelState.NO_ANSWER -> DashPowerState(DashPower.FAILED, DashTap.STOP_TUNNEL, true)
    tunnelError -> DashPowerState(DashPower.FAILED, DashTap.OPEN_APP, model.openEnabled)
    else -> DashPowerState(DashPower.IDLE, DashTap.OPEN_APP, model.openEnabled)
}
