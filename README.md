# disco-flying-wing-fpv

<img src="docs/logo/icon.svg" alt="Disco FPV icon: the flying wing over a HUD horizon" width="96" align="right">

An open-source Android app to fly the Parrot Disco flying wing with a
SkyController 2. It shows the live video in a headset view (FPV), with a
HUD, on current Android phones. It is built on
[Unified GroundSdk](https://github.com/UnifiedGroundSdk/groundsdk-manifest),
a community fork of Parrot's GroundSDK.

Not affiliated with or endorsed by Parrot. "Parrot", "Disco",
"SkyController" and "FreeFlight" are trademarks of Parrot Drones SAS.

## Installing

1. Download the APK from the
   [releases](https://github.com/BitOne/disco-flying-wing-fpv/releases).
2. Install it on the phone (Android 7 or newer). Allow installing from
   that source when Android asks.
3. Plug the phone into the SkyController 2 by USB and open the app.

Nothing is installed on the Disco or the controller.

The app has been tried on the bench with a real Disco and SkyController
2: connection, video in both views, telemetry, camera tilt, photos and
videos. It has not flown yet. [docs/BENCH.md](docs/BENCH.md) lists what
was checked and what is left.
Every feature below also works with the test rig's fake SkyController 2
and Disco, and with the simulator.

**This code was written by an AI** (Claude, by Anthropic), under human
supervision: a person set the goals, reviewed the results and tested on
the bench. Read it and test it with that in mind before you fly.

## What it does

- **Flight view:** live video and a HUD with the flying state, altitude,
  air and ground speed, batteries and GPS. White icons and values, amber
  when something needs watching, red when it needs action now. Warnings
  show as coloured pills in the middle.
- **Headset view:** side-by-side video, corrected for the lenses, with the
  HUD in each eye. Tap the view to set the lens offsets and height. Head
  tracking moves the camera.
- **HUD modes:** switched with the controller's buttons. Classic (a row
  of icons and values along the top, with a heading strip), minimal
  (speed and height large in the corners, home and wind on a ring), and
  jet fighter (horizon, speed and altitude tapes, heading). A button
  shows a small moving map at the bottom right, over any mode and in the
  headset.
- **Maps:** aerial photos (IGN, France), satellite photos, any XYZ tile
  URL, or an offline OpenStreetMap file. You can download an area before
  the flight, to fly without network.
- **Warnings:** the Disco's alarms, the camera tilt, and the last GPS
  position after a loss.
- **Robust links:** the app recovers by itself when the Disco goes out of
  range, the controller is unplugged, or the app goes to the background.
- **Disco settings:** flying zone, return home, circling, Wi-Fi country
  and outdoor rules, firmware update from Parrot's files. Choose the Wi-Fi
  settings your local rules allow.
- **Flight plans:** tap waypoints on the map, with height, speed,
  circling time and camera action. Plans are saved by name, can be drawn
  without the Disco, and export as QGroundControl `.plan` files. The app
  checks a plan before flying it.
- **Pairing:** the Discos the controller sees (Visible Discos), and a connection to a new
  or replaced one, without FreeFlight.
- **Flight log:** every flight is recorded on the phone, with the total
  flight time. Export as GPX, KML or CSV.
- **Photos and videos:** the Disco's photos and videos, with thumbnails. Download them
  to the phone's gallery, or delete them.
- **HUD extras:** Wi-Fi signal, recording time or free storage, wind, and
  the time and battery needed to get home with what is spare, marked on
  the battery gauge. The exposure shows for a moment when the
  controller's right wheel changes it.
- **Way home warnings:** strong wind, a headwind too strong to get home,
  and a battery close to or under what the way home needs. The phone
  vibrates and beeps with them. Both can be turned off in Settings.
- **Privacy:** no account and no data sent anywhere. GroundSdk's uploads
  to Parrot's cloud are off. The only Internet requests are map tiles,
  GPS data for the Disco, and Parrot's list of firmware versions.

## Screenshots

The HUD over the simulator's video (see below), the Disco circling.

| Classic | Minimal |
|---|---|
| <img src="docs/screenshots/hud-classic.jpg" alt="Classic HUD: speeds, height and distance home on the left, heading strip in the middle, batteries, signal and GPS on the right" width="400"> | <img src="docs/screenshots/hud-minimal.jpg" alt="Minimal HUD: speed and height large in the bottom corners, home arrow on a ring around the centre" width="400"> |
| **Jet fighter** | **Headset** |
| <img src="docs/screenshots/hud-fighter.jpg" alt="Jet fighter HUD: horizon ladder, speed and altitude tapes, heading tape" width="400"> | <img src="docs/screenshots/hud-headset.jpg" alt="Headset view: the video in both eyes, corrected for the lenses, with the classic HUD" width="400"> |

## The simulator

A flying wing that crashes is broken, and each test flight needs a field,
good weather and charged batteries. So the app is tested first against a
simulator that stands in for all the hardware:

- **A fake SkyController 2 and a fake Disco.** A small program, adapted
  from Parrot's own SDK example, speaks the same protocol as the real
  ones, by USB or Wi-Fi. It reports the telemetry, takes the commands and
  can fake failures on demand: link loss, weak link, GPS loss, motor
  errors, frozen video, low battery.
- **A simulated world with real flight physics.** ArduPilot SITL flies a
  model of the Disco: take-off, circling, piloting, return home. Gazebo
  films it from its nose in a world built from OpenStreetMap, and that
  picture becomes the Disco's live video.
- **An Android emulator** runs the app, and end-to-end scenarios drive it
  and check what it shows.

Parrot's official app, FreeFlight Pro, connects to this simulator and
flies it like a real Disco: video, telemetry, piloting and return home.
That shows the simulator covers what a new app needs to be tested before
it flies.

<img src="docs/screenshots/freeflight-usb-sim-flight.png" alt="FreeFlight Pro flying the simulated Disco, connected by USB to the fake SkyController 2" width="640">

*FreeFlight Pro flying the simulated Disco, through the fake
SkyController 2 over USB. Here the video comes from FlightGear, the
simulator's other camera.*

See [rig/README.md](rig/README.md) for its parts and
[docs/QUICKSTART.md](docs/QUICKSTART.md) to run it.

## Thanks

- **Parrot**, for publishing GroundSDK, the SDK of FreeFlight 6, as open
  source. Without it this app would not exist.
- **Shell M. Shrader** ([synman](https://github.com/synman)), for
  [Unified GroundSdk](https://github.com/UnifiedGroundSdk/groundsdk-manifest):
  the fork that brings the Disco, the SkyController 2 and the other older
  Parrot drones back into GroundSDK, with more documentation. This app is
  built on it.

## Licence

BSD-3-Clause, see `LICENSE` and `NOTICE`. The app uses Parrot's Ground
SDK, distributed under the PARROT GROUND SDK End User License Agreement
(`EULA.md` in the SDK manifest). Its open-source parts are BSD-3-Clause.

Portions copyright (c) 2019–Present PARROT DRONES SAS. All rights reserved.

## The repository

| Directory | What |
|---|---|
| `app/` | the Android app (Kotlin) |
| `rig/` | the test rig: fake controller and Disco, fake camera, Android emulator, simulated Disco. See [rig/README.md](rig/README.md) |
| `tests/` | the end-to-end test runner (TypeScript) and its scenarios |
| `docs/` | [quick start](docs/QUICKSTART.md), logo, screenshots |
| `sdk.lock.xml`, `patches/` | the pinned Ground SDK revisions, and our fixes to it |

Every experiment we ran is written down in [NOTES.md](NOTES.md): the
protocol captures, the simulator trials, the bench tests with the real
Disco and controller, what worked and what did not.

## Building and testing

Everything runs in Docker, on Linux with KVM for the emulator.
[docs/QUICKSTART.md](docs/QUICKSTART.md) has the recipes:

- the app with the fakes
- flying the simulator
- your own phone, by USB or Wi-Fi
- your real SkyController 2 flying the simulator
- a release

`make help` lists the targets.

The first build needs the Ground SDK. `make sdk-sync` checks it out into
`sdk/` at the revisions in `sdk.lock.xml` and applies `patches/`. You
accept Parrot's Ground SDK EULA once, with `make sdk-eula`.

    make sdk-sync sdk-native sdk-aar   # the SDK, as AARs (long, once)
    make check                         # build and run every test
    make stop                          # stop everything the rig started

`make check` builds the app, runs the unit and protocol tests, starts the
rig and plays the scenarios in `tests/scenarios/` on the emulator. Its
exit code is the verdict. Screenshots and results go to `out/latest/`.
`make check-usb` does the same through Android's real USB path.

See also:

- `PLAN.md`: architecture, milestones, test rig
- `TASKS.md`: what is done and what is next
- `NOTES.md`: research notes and sources
