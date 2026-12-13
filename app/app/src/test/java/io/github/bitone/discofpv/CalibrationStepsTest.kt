/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Test

class CalibrationStepsTest {

    @Test
    fun theAxisToTurnThenDone() {
        assertEquals(CalibrationSteps.Step.WAIT, CalibrationSteps.compassStep("NONE", emptySet(), false))
        assertEquals(CalibrationSteps.Step.ROLL, CalibrationSteps.compassStep("ROLL", emptySet(), false))
        assertEquals(CalibrationSteps.Step.PITCH, CalibrationSteps.compassStep("PITCH", setOf("ROLL"), false))
        assertEquals(CalibrationSteps.Step.YAW, CalibrationSteps.compassStep("YAW", setOf("ROLL", "PITCH"), false))
        assertEquals(CalibrationSteps.Step.DONE, CalibrationSteps.compassStep("NONE", setOf("ROLL", "PITCH", "YAW"), false))
    }

    @Test
    fun aFailureWins() {
        assertEquals(CalibrationSteps.Step.FAILED, CalibrationSteps.compassStep("PITCH", setOf("ROLL"), true))
    }
}
