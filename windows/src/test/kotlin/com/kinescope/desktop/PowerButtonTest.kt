package com.kinescope.desktop

import com.kinescope.desktop.ui.HomeStatus
import com.kinescope.desktop.ui.PowerLook
import com.kinescope.desktop.ui.PowerTap
import com.kinescope.desktop.ui.powerLook
import com.kinescope.desktop.ui.powerTap
import org.junit.Assert.assertEquals
import org.junit.Test

/** Patch 90: the big round button on Home means one thing in each state, and every state has a look and a tap. */
class PowerButtonTest {
    @Test
    fun theTapMatchesTheStateOfHome() {
        assertEquals(PowerTap.ENABLE, powerTap(HomeStatus.OFF))
        assertEquals(PowerTap.SETUP_AND_ENABLE, powerTap(HomeStatus.SETUP))
        assertEquals(PowerTap.TURN_OFF, powerTap(HomeStatus.ACTIVE))
        assertEquals(PowerTap.STOP_CHECK, powerTap(HomeStatus.SEARCHING))
        assertEquals(PowerTap.CANCEL_START, powerTap(HomeStatus.STARTING))
        assertEquals(PowerTap.RETRY, powerTap(HomeStatus.FAILED))
    }

    @Test
    fun theLookMatchesTheStateOfHome() {
        assertEquals(PowerLook.IDLE, powerLook(HomeStatus.OFF))
        assertEquals(PowerLook.IDLE, powerLook(HomeStatus.SETUP))
        assertEquals(PowerLook.BUSY, powerLook(HomeStatus.SEARCHING))
        assertEquals(PowerLook.BUSY, powerLook(HomeStatus.STARTING))
        assertEquals(PowerLook.ON, powerLook(HomeStatus.ACTIVE))
        assertEquals(PowerLook.FAILED, powerLook(HomeStatus.FAILED))
    }

    @Test
    fun everyStateHasBothAnswers() {
        HomeStatus.values().forEach {
            powerTap(it)
            powerLook(it)
        }
    }
}
