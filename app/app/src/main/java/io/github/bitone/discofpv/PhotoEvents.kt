/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/**
 * Whether a photo was just taken, from two successive GroundSdk photo
 * states (CameraPhoto.State.FunctionState names and latest media ids),
 * so the HUD can say so. Unit-tested.
 */
object PhotoEvents {
    fun taken(beforeState: String?, beforeId: String?, nowState: String?, nowId: String?): Boolean =
        (beforeState == "STARTED" && nowState == "STOPPED") ||
            (beforeId != null && nowId != null && nowId != beforeId)
}
