/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/**
 * The step of the Disco's compass calibration to show, from GroundSdk's
 * MagnetometerWith3StepCalibration process state given as plain values
 * (axis names), unit-tested.
 */
object CalibrationSteps {
    enum class Step { ROLL, PITCH, YAW, WAIT, FAILED, DONE }

    /** [axis] the one to turn now ("ROLL", "PITCH", "YAW", "NONE"), [calibrated] those done. */
    fun compassStep(axis: String, calibrated: Set<String>, failed: Boolean): Step = when {
        failed -> Step.FAILED
        calibrated.containsAll(listOf("ROLL", "PITCH", "YAW")) -> Step.DONE
        axis == "ROLL" -> Step.ROLL
        axis == "PITCH" -> Step.PITCH
        axis == "YAW" -> Step.YAW
        else -> Step.WAIT
    }
}
