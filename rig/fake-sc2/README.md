# fake-sc2

A fake Parrot SkyController 2 with a Disco, for end-to-end tests of the
app on the Android emulator. It speaks the controller's USB protocol
("mux") over TCP. The SDK's debug USB bridge connects to it.

It is adapted from Parrot's `arsdk-ng/examples/device.c` (BSD-3-Clause,
Copyright (c) 2019 Parrot Drones SAS). `src/fake_sc2.c` keeps its original
licence header. It is built with Alchemy, through the SDK's
`olympe-linux` product:

    make fake-build   # build (Linux x86_64)
    make fake         # start in the background (container disco-fpv-fake)
    make fake-stop

`host-libs/` declares system libraries the SDK's Linux product lacks.

## Control socket

Tests drive the fake through a control socket (TCP, port 4322). The
commands are listed in the comment above `ctrl_handle_line` in
`src/fake_sc2.c`. The main ones:

- `disco`, `sc2`: print the Disco's and the controller's state.
- `button <name>`, `axis <name> <value>`: the controller's buttons and
  sticks.
- `sticks <roll> <pitch> <gaz>`: fly by hand.
- `alert <name|auto>`: force an alert.
- `fail <name> [on|off]`: a failure (motor, magnetometer, pitot, sensors,
  camera, storage, weak link, GPS, video, motor cut-out).
- `drone_link lost|ok`: the Disco leaves or comes back in range.
- `unplug <seconds>`: close the phone's session and refuse it for a while,
  like pulling the USB cable.
- `drone_add <serial> <name> [wpa2]`, `drone_remove <serial>`, `drones`:
  other Discos in the controller's range.
- `unhandled`: the commands nothing in the fake handles.

## The Disco

The Disco follows its firmware 1.7.1: the commands its flight program
reads, the events it sends, and its default settings. Commands the real
firmware ignores get no answer. The model is in `src/disco.c`:

- identity, flying zone, circling and return home settings
- camera settings, video recording, pictures, storage
- magnetometer and pitot calibrations
- Wi-Fi settings and channels. A country or outdoor change drops the link
  for 4 s, as the firmware restarts its radio. `factory_country <CC>`
  sets the factory country: CA, IL and US keep the automatic country.
- batteries, sensors, alerts, flight counters, flight plan states

The flight is simulated in `src/fake_sc2.c` (see the comment above
`flight_tick`):

- take-off by throw, climb, and circling (30 m radius, 12 m/s)
- manual flight with the sticks, or the app's commands
- loiter, and return home: over home, then circling it. It also starts
  after the link is lost for `return_home_delay`, and on a critical
  battery.
- landing in a circle on a 10 degree slope
- the flying zone, the battery drain, the flight plan state
- `circle` puts the Disco straight into its circle around home

## The controller

The controller is in `src/sc2.c`:

- its input mapper: the button and stick mappings FreeFlight shows and
  changes. The left slider tilts the camera.
- buttons the app grabs go to the app. The others act on the Disco, as on
  the real controller: `button takeoff` takes off or lands, `button rth`
  starts or stops the return home. This is how FreeFlight takes off a
  Disco.
- access point and co-piloting settings
- the drone manager: the app can search for Discos and connect to one.
  Connecting to another Disco drops the link. 2 s later the fake Disco
  comes back with that Disco's name and serial.

## A Disco over Wi-Fi

`--disco` runs only a Disco, over Wi-Fi: ARSDK network on TCP 44444, and
the video sent to the client's port. It was used to check the fake with
Parrot's FreeFlight Pro in the emulator:

    make fake-android                          # build for the x86_64 emulator
    make freeflight FREEFLIGHT_APK=<your copy> # fake in the emulator, mDNS, FreeFlight
    make e2e SCENARIOS=tests/scenarios/freeflight-*.yaml E2E_CTRL_PORT=4422
    make freeflight-stop

`rig/fakedisco` is the helper app that announces it over mDNS.

`make real-sc2` also uses `--disco`, as the Disco a real SkyController 2
joins over the PC's Wi-Fi:

- `--name` and `--serial` give it the Disco's identity, the same as in the
  access point's beacon.
- `--video-bind 127.0.0.1` keeps the camera's input port off the network.

Over the emulated USB link (`make emu-usb`), FreeFlight Pro also talks to
the fake as to a real controller (`tests/scenarios/freeflight-usb.yaml`).

## Protocol tests

`make fake-test` runs each `rig/tests/fake/*.probe` script against a fresh
fake, without the emulator. `disco-probe` (`src/probe.c`) is a scripted
controller that connects over mux like the phone. A script sends commands
by name and checks the fake's answers. The syntax is in the comment at the
top of `src/probe.c`.
