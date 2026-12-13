package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Test

class HudFormatTest {
    @Test fun altitude() {
        assertEquals("ALT 42.5 m", HudFormat.altitude(42.5))
        assertEquals("ALT -0.3 m", HudFormat.altitude(-0.25))
        assertEquals("ALT --", HudFormat.altitude(null))
        assertEquals("ALT --", HudFormat.altitude(Double.NaN))
    }

    @Test fun speeds() {
        assertEquals("AIR 15.2 m/s", HudFormat.airSpeed(15.2))
        assertEquals("AIR --", HudFormat.airSpeed(null))
        assertEquals("GND 12.4 m/s", HudFormat.groundSpeed(12.369))
    }

    @Test fun battery() {
        assertEquals("BAT 73 %", HudFormat.battery("BAT", 73))
        assertEquals("RC 58 %", HudFormat.battery("RC", 58))
        assertEquals("BAT --", HudFormat.battery("BAT", null))
        assertEquals("BAT --", HudFormat.battery("BAT", 101))
    }

    @Test fun stateLine() {
        assertEquals("TAKING OFF", HudFormat.stateLine(true, "TAKING_OFF"))
        assertEquals("CIRCLING", HudFormat.stateLine(true, "WAITING"))
        assertEquals("LINK LOST", HudFormat.stateLine(false, "FLYING"))
        assertEquals("--", HudFormat.stateLine(true, null))
    }

    @Test fun lowBattery() {
        assertEquals(true, HudFormat.isLowBattery(20))
        assertEquals(true, HudFormat.isLowBattery(3))
        assertEquals(false, HudFormat.isLowBattery(21))
        assertEquals(false, HudFormat.isLowBattery(null))
    }

    @Test fun gps() {
        assertEquals("GPS 10 sat", HudFormat.gps(true, 10))
        assertEquals("GPS no fix", HudFormat.gps(false, 3))
        assertEquals("GPS --", HudFormat.gps(null, null))
    }

    @Test fun link() {
        assertEquals("LINK -62 dBm", HudFormat.link(-62))
        assertEquals("LINK --", HudFormat.link(null))
        assertEquals(true, HudFormat.isWeakLink(-88))
        assertEquals(false, HudFormat.isWeakLink(-45))
        assertEquals(false, HudFormat.isWeakLink(null))
    }

    @Test fun record() {
        assertEquals("REC 1 min", HudFormat.record(1000, 66_000, null))
        assertEquals("REC <1 min", HudFormat.record(5000, 1000, null))
        assertEquals("MEM 29.4 GB", HudFormat.record(null, 0, 29_400_000_000))
        assertEquals("MEM --", HudFormat.record(null, 0, null))
    }

    @Test fun flyingState() {
        assertEquals("FLYING", HudFormat.flyingState("FLYING"))
        assertEquals("TAKING OFF", HudFormat.flyingState("TAKING_OFF"))
        assertEquals("--", HudFormat.flyingState(null))
    }
}
