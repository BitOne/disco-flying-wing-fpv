# Quick start

Everything runs in Docker on a Linux PC with KVM (the Android emulator).
`make help` lists every target. This page shows how the parts fit
together, then recipes for the usual setups.

## The parts

```
 your app (emulator or phone)
     |  USB accessory (real path)      or  debug TCP bridge (debug builds)
     v
 fake SkyController 2 + Disco  (make fake, rig/fake-sc2/)  <-- control socket 127.0.0.1:4322
     ^ video (RTP)                      ^ telemetry, flying state, crashes
     |                                  |
 fake camera (make video)          simulator bridge (make sim, rig/sim/bridge/)
 or the simulator's camera              ^ MAVLink
                                   ArduPlane SITL + FlightGear or Gazebo
```

- **fake-sc2**: plays the SkyController 2 and the Disco on the ARSDK
  protocol, as the app sees them (mux over TCP port 4321). Without the
  simulator it flies a simple flight model of its own. Its control socket
  (`printf 'state\n' | nc -q1 127.0.0.1 4322`) drives it: `battery 30`,
  `gps <lat> <lon> <alt>`, `fail gps`, `drone_link lost`, `button takeoff`,
  `sticks <roll> <pitch> <gaz>`, `rc connect sbus` (a hobby radio's
  receiver), `disco` and `state` for its status. See `rig/fake-sc2/README.md`.
- **fake camera** (`make video`): a moving test pattern with a clock.
  `VIDEO_ENV="-e CLOCK_CODE=1"` draws the wall clock as a code for latency
  measurements (`make latency`).
- **simulator** (`make sim`): ArduPlane SITL flying a flying wing, and
  the bridge feeding the fake from it. The camera comes from FlightGear
  (`SIM_ENGINE=flightgear`, the default) or Gazebo (`SIM_ENGINE=gazebo`:
  real 3D objects, camera tilt and pan, crashes). It replaces the fake
  camera.
- **emulator** (`make emu`): a headless Android 15 phone. `make emu-usb`
  instead plugs the fake controller into it as a real USB accessory.
  It draws on the PC's GPU when there is one (`/dev/dri`). Without
  it, software drawing of the video takes about 6 cores and slows the
  simulator below real time.
- **e2e scenarios** (`tests/scenarios/*.yaml`, `make e2e`): drive the app
  on the emulator against the fake, with screenshots in `out/latest/`.

## Once

```sh
make sdk-sync          # the Ground SDK fork, with our patches
make sdk-eula          # read and accept Parrot's EULA (interactive)
make sdk-native sdk-aar
make sim-image         # only for the simulator (SITL, FlightGear, Gazebo)
```

## The app on the emulator, with the fakes

```sh
make fake video emu    # controller + Disco, camera, emulator
make app app-install   # debug build: reaches the fake by the debug bridge
make e2e               # all app scenarios; or SCENARIOS=tests/scenarios/app-map.yaml
make check             # everything, from the build to the scenarios
```

The real USB path instead (as on a phone plugged into the controller):
`make check-usb`, or `make emu-usb app-usb app-usb-install`.

## The app on the emulator, flying the simulator

```sh
make fake emu app app-install
make sim SIM_ENGINE=gazebo   # SITL + Gazebo + bridge; takes off by itself
make sim-view                # optional: the Disco seen from the pilot's spot, on the PC
```

Open the flight view or the headset view in the app. To fly:

- The controller's sticks: `printf 'sticks 0 50 0\n' | nc -q1 127.0.0.1 4322`
  (roll, pitch, throttle, from -100 to 100). Pitch forward dives. With
  centred sticks it circles (loiter).
- Buttons: `button takeoff`, `button rth` (return home), `axis left_slider -50`
  (camera tilt).
- A crash: `make sim-crash` (nose in): motor cut out, then the link
  lost. Or dive with the sticks: it slides to a stop, motor cut out,
  landed.
- `make sim-stop` stops the simulator and resets the fake (flight model,
  crash flags). `make stop` stops everything.

The Gazebo world is a real place: the plain around the radio mast of
Maisonnay (Deux-Sevres, France), from OpenStreetMap. The Disco starts on
a mown strip 800 m north-west of the 330 m mast. `make sim-world`
regenerates the world after changing `rig/sim/bridge/src/gazebo-world.ts`.
The map data is in `rig/sim/gazebo/osm/maisonnay.json`. To download it
again (or another place), run `node src/osm-fetch.ts <file> <lat> <lon>`
in `rig/sim/bridge`.

## The app on your own phone

### By USB, the real path (release or usb build)

The PC plays the SkyController's USB side (`aoa-host-linux`), so the app
takes exactly the path it takes on the field. Not yet tried with a real
phone: tell us how it goes.

```sh
make fake            # and make video, or make sim for the simulator
make aoa-host-linux
lsusb                # find your phone: e.g. "ID 18d1:4ee7 Google Pixel"
adb install out/disco-fpv-0.2.0.apk   # or a GitHub release; or out/disco-fpv-usb.apk
sudo out/aoa-host-linux --phone 18d1:4ee7 --host 127.0.0.1
```

The phone asks "Open Disco FPV to handle Fake SkyController 2?": OK
(tick "always" to skip it next time). Then the app connects as to a real
controller. Notes:

- `sudo`: aoa-host needs the USB device files. A udev rule giving your
  user access to the phone works too.
- `--phone` names the only device aoa-host touches. Once in accessory mode
  the phone shows up as `18d1:2d00` or `18d1:2d01`. adb over USB may then
  stop until you unplug it. Use `adb tcpip` first if you need adb
  meanwhile.
- If the app was opened before the phone was plugged, Android asks for the
  USB permission instead: allow it.

### Over Wi-Fi, with the debug build

The debug build can reach the fake over the network (the SDK's debug
bridge), with the phone and the PC on the same network:

```sh
make fake FAKE_ARGS="--mux-bind 0.0.0.0"   # TCP 4321 on all interfaces
make app DEBUG_BRIDGE=192.168.1.20  # your PC's address on that network
adb install -r out/disco-fpv-debug.apk
```

By default the fake listens on this PC only (127.0.0.1). Whoever
connects to it takes the session over. So open it to the network only for
this, on a network you trust. Let TCP 4321 through the PC's firewall for
the phone's address only. Open the app: it connects to the fake
controller over Wi-Fi, video included (the mux carries it). Rebuild with
plain `make app` for the emulator (10.0.2.2).

### With your real SkyController 2, flying the simulator

The PC plays a Disco's Wi-Fi. The controller connects to it as to a
Disco, and its sticks fly the simulated Disco. The phone on the
controller's USB shows the simulator's video and HUD, exactly as in the
field (`NOTES.md` sections 43 and 44). Nothing is installed on the
controller.

```sh
make real-sc2        # the PC as a Disco of its own, DISCO-xxxxxx
make sim             # or make video for the test pattern
```

Then switch the controller on, plug the phone, open the app. The first
time, pair the controller with the PC's Disco: Settings, Visible Discos,
tap it, Connect. The controller then joins it by itself
each time. `make real-sc2-stop` (or `make stop`) ends it. To go back to
your Disco, switch it on and pick it on the same screen.

- The PC's Disco is generated once into `out/fake-disco.env` (name,
  serial, address) and kept, so the controller knows it next time. Your
  real Disco can stay on.
- Without pairing: run `make disco-scan` once, with your real Disco on
  near the PC. It reads the Disco's name and serial from its Wi-Fi beacon
  into `out/real-disco.env`. Then run `make real-sc2 DISCO=real` with the
  real Disco off. The controller joins it as your Disco.
- The PC's Wi-Fi card runs the access point next to its own connection,
  on the same channel. Here that works only on 2.4 GHz. A connection on
  5 GHz is moved to the network's 2.4 GHz access point for the session,
  and back with `make real-sc2-stop`. The router must offer 2.4 GHz.
- Like the Disco, the access point is open (no password), unless your
  Disco has one: `make real-sc2 DISCO_KEY=...`. The fake Disco also
  answers on the PC's other networks (TCP 44444). Use it on a network you
  trust, and only while testing.
- `WIFI_IFACE=...` picks the Wi-Fi card when the PC has several.

Every session is recorded, to see all the commands the controller sends
to a Disco:

- `out/fake-sc2.log`: each command the fake Disco receives, saved by
  `make real-sc2-stop` or `make stop`. The sticks' commands (25 per
  second) show only when their values change.
- `out/real-sc2-<time>.pcap`: all the traffic on the Disco Wi-Fi, for
  Wireshark. Packets are cut at 256 bytes: whole commands, only the
  headers of the video.
- `out/real-sc2-unhandled.txt`: the commands the fake Disco does not
  handle yet.

On the phone side, the app can log every command too: Settings,
Diagnosis, check "Commands between the app, the controller and the
Disco". The other boxes add the frame rates, the app's own events, and
the Parrot SDK and Android messages. Then "Save the log to a file"
writes it, for example to Downloads. Uncheck everything once done.

## Measurements and other tools

- `make latency LATENCY_PKG=io.github.bitone.discofpv`: glass-to-glass
  video latency, CPU and memory, with the clock-coded camera
  (`NOTES.md` section 28).
- `make map-test`: renders offline map tiles from a Mapsforge file.
- `make fake-test`: the fake's protocol tests, no emulator.
- `make freeflight FREEFLIGHT_APK=<your copy>`: Parrot's FreeFlight Pro
  against the fake (not redistributed).
- `make sim-unit`, `make e2e-unit`, `make unit`: unit tests.

## A release

```sh
make release-key   # once: the signing key in ~/.config/disco-fpv-release (back it up)
make release       # out/disco-fpv-<version>.apk, signed
```

Every update must be signed with the same key: keep a copy of
`~/.config/disco-fpv-release` somewhere safe.
