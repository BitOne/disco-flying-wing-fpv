# The test rig

The rig stands in for the real hardware, so the app (`../app`) is built
and tested in software only. It has:

- a fake SkyController 2 with a Disco
- a fake camera
- an Android emulator
- a simulated Disco flying in a 3D world

Its targets are in `rig.mk`, included by the top `Makefile`. Run them from
the repository root. `make help` lists them.

The rig also works with other apps: Parrot's FreeFlight Pro was flown
against it.

| Directory | What | Make targets |
|---|---|---|
| `fake-sc2/` | the fake SkyController 2 and Disco (C, adapted from Parrot's `arsdk-ng/examples/device.c`). See [fake-sc2/README.md](fake-sc2/README.md) | `fake-build`, `fake`, `fake-stop`, `fake-test`, `fake-android` |
| `tests/fake/` | protocol tests of the fake | `fake-test` |
| `docker/video-src/` | the fake camera: a GStreamer test pattern as RTP H.264 | `video`, `video-stop` |
| `docker/emulator/` | a headless Android 15 emulator (KVM) | `emu`, `emu-stop`, `emu-screenshot` |
| `aoa-host/` | the controller's side of Android's USB accessory protocol, in the emulator or on this PC | `aoa-host`, `aoa-host-linux`, `emu-usb` |
| `sim/`, `docker/sitl`, `docker/flightgear`, `docker/gazebo`, `docker/cesium` | the simulated Disco: ArduPilot SITL flies it, FlightGear or Gazebo films it, a TypeScript bridge links SITL to the fake | `sim-image`, `sim`, `sim-view`, `sim-crash`, `sim-stop`, `sim-unit`, `sim-world` |
| `tests/sim/` | a probe script for the simulated Disco | |
| `docker/wifi-ap/` | the PC as a Disco's Wi-Fi, for a real SkyController 2 | `wifi-ap-image`, `real-sc2`, `real-sc2-stop`, `disco-scan` |
| `fakedisco/` | a helper app that announces the fake Disco over mDNS, for FreeFlight Pro in the emulator | `freeflight-helper`, `freeflight`, `freeflight-stop` |
| `scripts/` | helper scripts for the targets above | |

The fake and the app are built from the same Ground SDK revisions
(`../sdk.lock.xml`, `../patches/`). So the fake answers the protocol the
app speaks. The end-to-end runner and its scenarios are in `../tests/`.

## Running it

    make fake video emu              # the fakes and the emulator
    make app app-install             # our app, debug build
    make e2e                         # the app's scenarios
    make sim                         # the simulated Disco instead of the test pattern (after make fake)
    make sim SIM_ENGINE=gazebo; make sim-view   # Gazebo, and the view from the ground
    make emu-usb                     # the emulator with the real USB path
    make real-sc2                    # the PC as a Disco for your real SkyController 2
    make stop                        # stop everything

More in `../NOTES.md`:

- the fake Disco follows the Disco's firmware: section 22
- the USB path: section 20
- the simulator: sections 21 and 25
- your real SkyController 2 flying the simulator: sections 43 and 44

[../docs/QUICKSTART.md](../docs/QUICKSTART.md) has the recipes, including
your own phone with the fakes.
