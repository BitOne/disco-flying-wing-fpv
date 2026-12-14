package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HudStyleTest {
    @Test fun batteryAgainstTheWayHome() {
        assertEquals(HudLevel.FINE, HudStyle.batteryLevel(68, 21))
        assertEquals(HudLevel.WATCH, HudStyle.batteryLevel(28, 21))
        assertEquals(HudLevel.ACT, HudStyle.batteryLevel(21, 21))
        assertEquals(HudLevel.ACT, HudStyle.batteryLevel(15, 21))
        assertEquals(HudLevel.FINE, HudStyle.batteryLevel(null, 21))
    }

    @Test fun batteryWithoutTheWayHome() {
        assertEquals(HudLevel.FINE, HudStyle.batteryLevel(50, null))
        assertEquals(HudLevel.WATCH, HudStyle.batteryLevel(20, null))
        assertEquals(HudLevel.ACT, HudStyle.batteryLevel(10, null))
    }

    @Test fun signalBars() {
        assertEquals(0, HudStyle.signalBars(null))
        assertEquals(4, HudStyle.signalBars(-45))
        assertEquals(3, HudStyle.signalBars(-65))
        assertEquals(2, HudStyle.signalBars(-80))
        assertEquals(1, HudStyle.signalBars(-88))
    }

    @Test fun wayHomeLine() {
        val e = FlightEstimator.Estimate(homeSeconds = 180.0, homeBattery = 21, spare = 47)
        assertEquals("3 min home, spare 47 %", HudStyle.homeLine(e))
        assertEquals("<1 min home, needs 5 %", HudStyle.homeLine(FlightEstimator.Estimate(homeSeconds = 20.0, homeBattery = 5)))
        assertNull(HudStyle.homeLine(FlightEstimator.Estimate()))
        assertEquals(HudLevel.ACT, HudStyle.homeLevel(e.copy(tooLow = true)))
        assertEquals(HudLevel.WATCH, HudStyle.homeLevel(e.copy(goHome = true)))
    }

    @Test fun stateIcons() {
        assertEquals(HudIcon.NO_LINK, HudStyle.stateIcon(false, "FLYING"))
        assertEquals(HudIcon.CIRCLING, HudStyle.stateIcon(true, "WAITING"))
        assertEquals(HudIcon.LANDED, HudStyle.stateIcon(true, "LANDED"))
        assertEquals(HudIcon.LANDING, HudStyle.stateIcon(true, "LANDING"))
        assertEquals(HudIcon.WING, HudStyle.stateIcon(true, "FLYING"))
    }

    @Test fun alertsHaveALevelAndAnIcon() {
        assertEquals(HudLevel.ACT, HudStyle.alertLevel(HudAlerts.WIND_BLOCKS_HOME))
        assertEquals(HudIcon.WIND, HudStyle.alertIcon(HudAlerts.WIND_BLOCKS_HOME))
        assertEquals(HudLevel.WATCH, HudStyle.alertLevel(HudAlerts.STRONG_WIND))
        assertEquals(HudLevel.WATCH, HudStyle.alertLevel(HudAlerts.GO_HOME))
        assertEquals(HudIcon.HOME, HudStyle.alertIcon(HudAlerts.BATTERY_TOO_LOW))
        assertEquals(HudLevel.ACT, HudStyle.alertLevel("MOTOR CUT OUT"))
        assertEquals(HudLevel.ACT, HudStyle.alertLevel("LAST FIX 45.18850 5.72450, 12 s ago"))
        assertEquals(HudIcon.SATELLITE, HudStyle.alertIcon("GPS LOST"))
        assertEquals(HudLevel.WATCH, HudStyle.alertLevel("RETURN HOME: LINK LOST"))
        assertEquals(HudIcon.RETURN_HOME, HudStyle.alertIcon("RETURN HOME: LINK LOST"))
        assertEquals(HudLevel.FINE, HudStyle.alertLevel("RADIO ON"))
        assertEquals(HudLevel.ACT, HudStyle.alertLevel("RADIO LOST"))
        assertEquals(HudIcon.NO_LINK, HudStyle.alertIcon("WEAK LINK"))
        assertEquals(HudIcon.WARNING, HudStyle.alertIcon("CALIBRATE COMPASS"))
    }

    @Test fun exposureFromTheSdkName() {
        assertEquals(0.0, HudStyle.ev("EV_0")!!, 1e-9)
        assertEquals(0.33, HudStyle.ev("EV_PLUS_0_33")!!, 1e-9)
        assertEquals(-2.67, HudStyle.ev("EV_MINUS_2_67")!!, 1e-9)
        assertEquals(1.0, HudStyle.ev("EV_PLUS_1")!!, 1e-9)
        assertNull(HudStyle.ev(null))
        assertNull(HudStyle.ev("AUTO"))
        assertEquals("+0.3 EV", HudStyle.evText(0.33))
        assertEquals("0.0 EV", HudStyle.evText(0.0))
        assertEquals("-1.7 EV", HudStyle.evText(-1.67))
    }

    @Test fun recordingTime() {
        assertEquals("00:00", HudStyle.recordTime(1000, 500))
        assertEquals("01:12", HudStyle.recordTime(0, 72_000))
        assertEquals("1:02:03", HudStyle.recordTime(0, 3_723_000))
    }

    @Test fun headingLabels() {
        assertEquals("N", HudStyle.headingLabel(0))
        assertEquals("W", HudStyle.headingLabel(270))
        assertEquals("24", HudStyle.headingLabel(240))
        assertEquals("N", HudStyle.headingLabel(-360))
        assertEquals("33", HudStyle.headingLabel(-30))
    }

    @Test fun windBlowsToRelativeToTheNose() {
        assertEquals(0.0, HudStyle.windTo(180.0, 0.0)!!, 1e-9)
        assertEquals(180.0, HudStyle.windTo(0.0, 0.0)!!, 1e-9)
        assertEquals(-158.0, HudStyle.windTo(270.0, 248.0)!!, 1e-9)
        assertNull(HudStyle.windTo(null, 0.0))
    }

    @Test fun numbersAndDistances() {
        assertEquals("9.4", HudStyle.number(9.4))
        assertEquals("14", HudStyle.number(14.2))
        assertEquals("--", HudStyle.number(null))
        assertEquals("420" to "m", HudStyle.distance(420.4))
        assertEquals("1.8" to "km", HudStyle.distance(1830.0))
        assertEquals("--" to "m", HudStyle.distance(null))
    }
}
