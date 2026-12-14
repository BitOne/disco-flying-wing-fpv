# Parrot Disco + ArduPilot + Fairphone 5: side-by-side FPV video

Research notes, 2026-11-18.

Goal: fly a Parrot Disco on ArduPilot, with QGroundControl on a Fairphone 5,
and show the video side by side (SBS) in a headset, like the original
FreeFlight app did.

**Update 2026-11-18:** approach changed to "install nothing on the Disco or
the controller" (stock Parrot firmware, FreeFlight Pro or equivalent). See
section 10. Sections 1 to 9 cover the ArduPilot route.

## 1. FPV_VR_OS on the Fairphone 5

Repo: https://github.com/Consti10/FPV_VR_OS

What I found in the build files and on GitHub:

- **Android target:** `targetSdkVersion = 33`, `compileSdkVersion = 33`,
  `minSdkVersion = 21`, ABIs `armeabi-v7a` and `arm64-v8a`. Android 14 and
  later only refuse apps that target below SDK 23, so it should install on the
  FP5's current Android version.
- **Activity:** last push March 2024. Last GitHub release v1.15, June 2020.
  Not abandoned, but not really maintained either. The author moved on to
  OpenHD.
- **Building:** you'll probably have to build it yourself. It needs the
  sibling repos `LiveVideo10ms` and `RenderingX` cloned in the same parent
  folder, an old NDK (`20.0.5594570`) and Android Gradle Plugin 7.3.1. Expect
  some Gradle fixes with a recent Android Studio. A paid Play Store build
  ("FPV-VR") also existed, if it's still listed.
- **Fit:** it does what we want. Low-latency H.264 decoding over UDP (raw or
  RTP), SBS rendering with lens-distortion correction for a headset, and a
  MAVLink on-screen display (OSD), so flight telemetry shows in the headset
  without QGC.

Alternatives: I found no maintained Android app with a headset mode. The
OpenIPC apps (PixelPilot, FPVue) are modern but built around their own video
link. QGroundControl has no SBS mode.

Fallback: a minimal custom app is realistic. Android's hardware decoder
(MediaCodec) renders into a SurfaceTexture, which is drawn twice with a
lens-distortion shader: a few hundred lines.

## 2. Getting video out of the Disco under ArduPilot

- **No built-in video:** ArduPilot doesn't stream video on the Disco, and
  the official Disco page doesn't mention video at all. The Parrot flight
  stack (`dragon`) is not running under ArduPilot.
- **Community workaround** (tridge, ArduPilot lead developer, 2019,
  PR ArduPilot/ardupilot#10829 "Linux: added support for GPIO scripts"): a
  `gpio.sh` script runs when an RC switch toggles a relay, and calls Parrot's
  own tool:
  - `/usr/bin/pimpctl stream-start front $GCS_IP 8888`
  - `/usr/bin/pimpctl stream-stop front $GCS_IP 8888`
  - `pimpctl recording-start front`, `recording-stop front`,
    `take-picture front` (recording goes to the Disco's internal storage).
  - `GCS_IP` is taken from the first connection on UDP 14550:
    `netstat -n|grep 14550 | head -1 | awk '{print $5}'| cut -d: -f1`
  - Parameters (tridge): `RELAY_PIN=100`, `RELAY_PIN2=101`, `RELAY_PIN3=102`,
    `RC6_OPTION=28` (photo), `RC7_OPTION=34` (recording),
    `RC8_OPTION=35` (streaming). Another user used `RELAY_PIN=102`
    (streaming), `RELAY_PIN2=100` (photo), `RELAY_PIN3=101` (video).
  - Prebuilt binary from 2019: http://uav.tridgell.net/Disco/video_control/arduplane
  - I haven't checked whether the PR was merged.
- **Format:** not confirmed for port 8888. Parrot streams were RTP/H.264, so
  that's likely, but check it with `tcpdump` or `ffprobe` on a laptop first.
- One user reported that a Parrot firmware update broke the stream.

## 3. SkyController 2: not a Wi-Fi card for the phone in stock form

From Parrot's open-source SDK code (`libARDiscovery`, `libmux`):

- **Phone to controller:** the phone doesn't get a network interface.
  FreeFlight connects as a USB accessory (Android Open Accessory on Android,
  Apple's accessory framework on iOS) and runs Parrot's "mux" protocol over
  the cable, which carries commands, telemetry and video.
- **Controller to Disco:** the controller joins the Disco's Wi-Fi as a
  client, using its own antennas. It is 2.4 GHz only: unlike SkyController 1,
  it has no 5.8 GHz. It keeps a session on port 9988. That part is the
  long-range link.
- **What that means:** over the phone's USB cable, no IP traffic reaches the
  phone. Only an app built on Parrot's SDK can use that link, so QGC and
  FPV_VR can't. Also, without Parrot's software running on the Disco, the
  stock controller has nothing to talk to.
- **Exception, video over a USB-Ethernet adapter:** the stock controller also
  accepts a USB-Ethernet adapter, gives the computer an address by DHCP, and
  can resend the drone's RTP video to it. See section 8. No telemetry or
  commands go that way, only video.

The controller runs an Android-like Linux with `adb` enabled by default
(`adb connect 192.168.53.1:9050` over the Ethernet adapter).

## 4. dema-rc: SkyController 2 firmware for ArduPilot

Repo: https://github.com/ArduPilot/dema-rc (author Lucas De Marchi; moved
into the ArduPilot GitHub organization in August 2020). Docs:
https://ardupilot.github.io/dema-rc/ . Last commit July 2023, about 22 stars.

From its connection script (`distro/sc2/usr/bin/dema-rc-cm`):

- **Sticks:** read on the controller and sent to ArduPilot as UDP RC input
  (derived from Julien Beraud's `joystick_remote` Bebop protocol), shown as RC
  channels. Roll and pitch need reversing (`RC1_REVERSED=1`,
  `RC2_REVERSED=1`; QGC RC calibration handles it). RC failsafe was reported
  working. Buttons are momentary only, so ArduPilot doesn't parse them well.
- **Reconnect:** keeps the controller's Wi-Fi connected to the Disco
  (`wifid-cli connect "$ssid"`, SSID in `/data/ftp/internal_000/ssid.txt`).
  LED: blinking blue means searching, solid blue means connected.
- **MAVLink:** UDP 14550 arriving from the ground station is forwarded to
  the Disco at 192.168.42.1:
  ```
  iptables -t nat -A PREROUTING -p udp --dport 14550 -j DNAT --to-destination 192.168.42.1
  iptables -t nat -A POSTROUTING -p udp --dport 14550 -j MASQUERADE
  ```
- **Video:** it watches for the ground station's address on `eth0`, then
  forwards UDP **8888** from the Disco to the ground station:
  ```
  iptables -t nat -A PREROUTING -p udp --dport 8888 -j DNAT --to-destination $gcs_ip
  iptables -t nat -A POSTROUTING -p udp --dport 8888 -j MASQUERADE
  ```
  Port 8888 is the one tridge's `pimpctl stream-start` hook sends to. On the
  Disco, the ground station appears to be the controller (masquerade), so the
  stream goes to the controller, which passes it on to the phone. The two
  mods appear designed to work together.
- **Ground station link:** a USB-to-Ethernet adapter in the controller's USB
  port, with the controller at `192.168.53.1`. The author says only USB 2.0,
  10/100 adapters with an ASIX chip worked (gigabit and USB 3.0 didn't, even
  with ASIX). In QGC, add `192.168.53.1` as a target host on 14550.
- **Install:** laptop on the controller's Ethernet adapter, then
  `adb connect 192.168.53.1:9050`, `adb shell`, `install.sh` from
  `distro/skycontroller2`, binaries in `/data/ftp/internal_000/ardupilot/bin/`.
  Reboot the controller, then press "settings" to switch from stock to
  dema-rc.
- **Disco side:** ArduPilot 4.0.7 or later (PR #13607 for UDP RC input).
  ArduPilot started with something like
  `-A udpin:0.0.0.0:14550 ... -C udp:192.168.43.255:14550:bcast`
  (see `docs/install-ardupilot.md`).

It acts as a "long-range network card" in effect, but limited to those two
ports and wired over Ethernet.

## 5. Target setup

```
Fairphone 5 (QGC / FPV_VR_OS)
  └ USB-C Ethernet adapter ── cable ── ASIX USB2 Ethernet adapter
                                         └ SkyController 2 (dema-rc)
                                              ~~ 2.4 GHz Wi-Fi ~~ Disco (ArduPilot + pimpctl stream on 8888)
```

Android supports USB Ethernet adapters natively, so the FP5 should work.
Reported variant with no cable to the phone: a Raspberry Pi or travel router
bridges the controller's Ethernet to Wi-Fi
(phone Wi-Fi <-> Pi Wi-Fi <-> Pi Ethernet <-> controller Ethernet adapter).

### Running QGC and the headset view together

Only one app is in the foreground in the headset, and both apps want MAVLink
on UDP 14550. Options:

- **Forward from QGC:** QGroundControl can forward MAVLink to another
  address, for example `127.0.0.1:14551`. Point FPV_VR's telemetry there.
- **Second output from ArduPilot:** start ArduPilot with an extra UDP output
  on a second port.

Video on 8888 only goes to FPV_VR, which is what we want in the headset.

## 6. Open questions to check

1. **Video through the controller was never confirmed.** The forwarding rule
   exists, but the author wrote in 2023 that he didn't remember whether video
   routing worked, and nobody in the thread reported seeing it.
2. **Phone IP address:** unknown whether the controller hands out addresses
   on its Ethernet side. If not, the phone needs a static `192.168.53.x`
   address, and stock Android doesn't always expose static IP settings for
   Ethernet.
3. **Range:** nobody has published range figures for dema-rc. The radio link
   is the same controller-to-Disco Wi-Fi as stock, so it should be near
   Parrot's stock figure (around 2 km). But with ArduPilot running, Parrot's
   settings for the Disco's access point (channel, transmit power, country)
   may not be applied in the same way. Do a ground range test.
4. **Maintenance:** expect manual installation (adb, cross-compiled binaries)
   and rough edges. Early builds had GLIBC errors. The Disco build needs
   `libiio` and `libserialport`.
5. **Stream format on 8888:** confirm RTP vs raw H.264 before configuring
   FPV_VR_OS.

## 7a. Plan (dema-rc route)

1. Install ArduPilot on the Disco.
2. Bench test with a laptop on the Disco's own Wi-Fi (`DISCO-xxxxxx`,
   192.168.42.x): SSH in, run `pimpctl stream-start front <laptop_ip> 8888`,
   identify the stream with `ffprobe udp://0.0.0.0:8888` or `gst-launch`.
3. Install dema-rc on the SkyController 2, connect the laptop by Ethernet,
   confirm QGC and the sticks work, then trigger streaming and check video
   arrives on 8888 through the controller.
4. Build FPV_VR_OS and point it at port 8888 (RTP or raw H.264, whichever
   matches).
5. Swap the laptop for the Fairphone with a USB-C Ethernet adapter.
6. Range test on the ground before flying.

Fallbacks if the controller path fails: Disco's Wi-Fi straight to the phone
(short range), or 4G with uavpal's disco4g mod (Huawei E3372 modem in the
Disco, ZeroTier tunnel).

## 8. Using the stock SkyController 2 firmware with QGC (research 2026-11-18)

Question: how much work to keep the controller's stock firmware and still get
QGC plus FreeFlight-style video?

### What I checked

- Downloaded the official SkyController 2 firmware 1.0.9
  (`https://firmware.parrot.com/Drones/090f/1.0.9/ALL/mpp_update.plf`,
  MD5 `5d210e5f3221c386867b63a2288dc970`, matches the uavpal wiki) and
  extracted the gzip streams from the PLF.
- Kernel: `Linux version 3.4.11+ ... Tue Oct 30 22:17:37 UTC 2018`. USB
  controller is ChipIdea (host and gadget capable).
- Daemons: `aoad` ("Android Open Accessory manager") handles the phone, and
  `mppd` is the main daemon (ARSDK proxy to the drone, mux to the phone,
  sticks, video).
- Parrot's `libmux` git history: the IP proxy feature (`mux_ip_proxy`, generic
  TCP/UDP tunnelling over the USB link) first appears in the GroundSdk 1.8.0
  release, May 2021. The controller's firmware is from 2018 and its strings
  have no `ip_proxy`, so the stock mux can't tunnel MAVLink. Its mux channels
  are ARSDK only: transport, discovery, backend, stream data, stream control,
  RTP.

### What the stock firmware already does

From `mppd` strings and a Parrot developer forum thread (Parrot employee
"Nicolas", Oct 2016 to Feb 2017):

- **Video restream over Ethernet:**
  - Plug a USB-Ethernet adapter: 10/100 only, ASIX or similar. Gigabit and
    USB 3.0 adapters didn't work. Parrot used TrendNet TU2-ET100.
  - The computer gets a `192.168.53.x` address by DHCP (`192.168.43.x`
    before firmware 1.0.4).
  - Open `http://192.168.53.1:7711/video` in VLC.
  - `mppd` answers `GET /video` with an SDP (`m=video <port> RTP/AVP 96`,
    `a=rtpmap:96 H264/90000`). Parrot says ports 55004/55005 are in the
    SDP. It then starts copying the drone's RTP stream to the requester's
    IP.
  - Quality is the original stream, 480p or 720p.
- Parrot quote: "only the RTP stream is forwarded ... The downside is that you
  can NOT have an ARSDK connection between a PC and a SkyController 2."
- Parrot also confirmed the phone link is "a bulk USB channel between the two
  devices. There is no networking involved at all".
- `mppd` connects to the drone at the hard-coded `192.168.42.1` using the
  ARSDK handshake (TCP 44444, JSON with `c2d_port`, `d2c_port`,
  `arstream2_client_stream_port: 55004`, `arstream2_client_control_port:
  55005`). It rejects unsupported drone models.
- Parrot: "the Drone will only Stream to an ARSDK-connected device". The
  controller sends the start-stream command. The drone then sends RTP
  (ARStream2 is "a simplified implementation of RTP") to 55004.

### What's missing with ArduPilot on the Disco

With ArduPilot the Disco no longer speaks ARSDK, so the stock controller
never connects, never starts the stream, and its sticks go nowhere. And
nothing on the stock controller forwards MAVLink.

### Option S: stock controller + an ARSDK emulator on the Disco

Pieces to build:

1. **Disco side, a small "fake Parrot drone" daemon** (C, cross-compiled for
   the Disco's ARM Linux):
   - Answer the TCP 44444 JSON handshake as a Disco (product `090e`).
   - Speak ARNetwork over UDP (framing, sequence numbers, acks, ping/pong).
   - Send enough state messages for `mppd` to consider the drone connected
     (unknown list: capture a stock Disco session with `tcpdump` and replay).
   - On the video-enable command, run
     `pimpctl stream-start front <controller_ip> 55004`.
   - Decode `Ardrone3.Piloting.PCMD` (sticks) and feed ArduPilot as RC input
     (same UDP RC protocol dema-rc uses).
   - Parrot's open-source `libarsdk` (GroundSDK) has device-side pieces
     (`arsdk_publisher_*`, command codecs) that could cut the work.
2. **Controller side, MAVLink forwarding:** can't be done with the stock
   firmware untouched. Smallest change: via `adb`, add the two iptables NAT
   rules from dema-rc for UDP 14550 (and enable `ip_forward`). Without that,
   QGC gets no telemetry.
3. **Phone side:** USB-Ethernet chain as in section 5, request
   `http://192.168.53.1:7711/video` once (browser, or a tiny helper), then
   point FPV_VR_OS at the RTP port from the SDP.

Effort: the emulator is the bulk, roughly 1 to 3 weeks of evenings with
protocol captures, with real risk around which states `mppd` insists on.
Everything else is small.

### Option F: FreeFlight-style, phone on the controller's USB cable

The phone would need a custom Android app doing AOA + libmux + an ARSDK
client (Parrot's ARSDK3 Android code has this: `UsbAccessoryActivity`,
`ARDISCOVERY_MuxDiscovery`), exposing video and telemetry to QGC/FPV_VR on
localhost. Since the stock mux can't tunnel arbitrary UDP, MAVLink would
have to be translated into ARSDK messages on the Disco and back on the
phone. Plus the Disco emulator from option S. Months of work, not worth it.

### Verdict

dema-rc already does what option S needs, with open code, and uses the same
video path (pimpctl RTP forwarded over Ethernet). Option S keeps Parrot's
tuned Wi-Fi handling and LEDs but needs a protocol emulator and still needs
a small controller tweak for MAVLink. Recommendation: go with dema-rc. The
stock restream is still useful as proof that RTP over the Ethernet adapter
works, and for a first bench test with the stock Parrot Disco firmware
before installing ArduPilot.

### Side finding: maybe no Ethernet adapters at all

The controller's kernel has `cdc_ncm`, `cdc_ether` and `asix` built in, but
no sign of the RNDIS host driver. Android USB tethering presents the phone as
an RNDIS or NCM network device to a USB host. Android 12+ reportedly has a
hidden global setting for the USB tethering function (to verify). If the
Fairphone can be put in NCM tethering mode, the phone could plug straight
into the controller and appear as a network interface.

Unknowns:

- Whether `aoad` grabs the phone first. It switches AOA-capable phones to
  accessory mode.
- The addressing is reversed: the phone runs DHCP. So dema-rc's scripts
  (`eth0`, `192.168.53.1`) would need changing.

Worth a bench test with dema-rc.

## 9. Why USB isn't the bottleneck for video

- The controller is the USB **host**: its `aoad` daemon switches the phone
  into accessory mode. The phone is the device. Not the other way round.
- USB 2.0 high speed is 480 Mbit/s, tens of MB/s in practice with bulk
  transfers. The video is 480p or 720p H.264 at a few Mbit/s, a few percent
  of that.
- Nothing is transcoded: the Disco's encoder compresses, the controller just
  copies RTP packets (mux channel "RTP"), and the phone's hardware decoder
  decompresses.
- USB adds well under a millisecond. Latency comes from camera and encoder,
  Wi-Fi (retries, interference), the phone's jitter buffer, decoder and
  display. Quality is capped by the Disco's encoder settings and the Wi-Fi
  throughput.
- The same goes for a 100 Mbit/s Ethernet adapter.

## 10. Change of approach: nothing installed on the Disco or controller (2026-11-18)

New constraint: no modification of the Disco or the SkyController 2. That
means stock Parrot firmware on the Disco, so **no ArduPilot and no QGC**: the
phone app must speak Parrot's protocol (ARSDK) through the controller's USB
link (sections 3 and 8). The goal becomes running FreeFlight Pro, or an
equivalent, on the Fairphone 5 with its FPV headset view.

### FreeFlight Pro status

- Last version 5.2.7 (`com.parrot.freeflight3`), October 2019. FreeFlight 6
  (and its SDK, GroundSDK) does not support Bebop 2 or Disco, per Parrot.
- The app needs a ~158 MB Google Play expansion file
  (`main.50206202.com.parrot.freeflight3.obb`). Installed outside the Play
  Store, it can't download it and shows "Synchronization failed. Check your
  internet connection." Workaround: copy the `com.parrot.freeflight3` folder
  into internal storage `Android/obb/` (not the SD card). On Android 13+ a
  file manager can't always reach `Android/obb`, but `adb push` can.
- Parrot servers are gone: flight log upload, Follow Me and Flight Plan
  purchase no longer work through Parrot. Piloting and live video don't
  depend on servers.
- Community reports (parrotpilots.com, 2024 to 2026, anecdotal):
  - Works: Android 11, 12, 13 (including a Disco on Android 13), several
    Android 14 and 15 phones, one Android 16 report (Pixel 6, Aug 2025).
  - Problems: black live view on an Android 14 tablet (Bebop 1, Dec 2024 to
    Jun 2025, unresolved). SkyController 2 not detected over USB on some
    Android 15 phones (Feb 2026). Tips: use a data USB cable, set USB mode to
    file transfer.
  - Nobody reported on the FPV/Cockpitglasses view or on a Fairphone.

### Community "Legacy Edition" APK (Sep 2026)

parrotpilots.com threads 5930 and 5931, by "ReZulu" / "Appstudios", posted
Sep 2026: "FreeFlight Pro 5.2.7 HD - All-in-One". Downloaded from
`https://appstudios.it/freeflight/FreeFlight-Pro-5.2.7-HD-AllInOne.apk.7z` and
inspected statically (not installed, not run):

- Archive SHA-256 `1d1f2e4500962fb0458296320182bb2dc8a456092fbe79d54854e9b951a71434`,
  APK SHA-256 `ff9f033de342abf97b60cb3ac6e0b2aa63e7d1a11b36b6bdb7f918944322367e`.
- It is the original app, patched and re-signed, not a rebuild from source:
  `versionName=5.2.7`, `versionCode=50207201`, signed by a personal key
  (`CN=FreeFlight HD AllInOne, O=Personal Legacy Build, C=IT`, cert SHA-256
  `CC:F6:B2:C8:...:D9:A8`), not Parrot's.
- The OBB is embedded in `assets/`, with an added
  `com.parrot.freeflight.ObbInstaller` class that installs it, so no manual
  copy is needed.
- `minSdkVersion=17`, `targetSdkVersion=28`: installable on Android 14+
  (which only block targets below 23 to 24).
- Native libraries for both `armeabi-v7a` and `arm64-v8a` (48 each), so it
  doesn't depend on 32-bit support.
- USB accessory support declared (`android.hardware.usb.accessory`,
  `USB_ACCESSORY_ATTACHED`), which the SkyController 2 needs.
- **The FPV headset mode is there**: `FpvPilotingActivity`,
  `FpvGLRenderer`, `FpvEyesCalibrationActivity`, Cockpitglasses 1 and 2
  profiles.
- No source, no changelog, no published review. Only one Android 16 report,
  from the author. It asks for internet, location, accounts and phone state
  permissions like the original. Trust is the main issue.
- Legality: redistributing a modified Parrot app is at best grey. The author
  raised it himself.

### Options

1. **Stock FreeFlight Pro 5.2.7 + manual OBB** (Parrot-signed APK, e.g.
   from APKMirror, with its OBB). Least effort, trusted binary, FPV mode
   included. Install, then
   `adb push com.parrot.freeflight3 /sdcard/Android/obb/`. Risks: the black
   video and USB detection reports above.
2. **Legacy Edition APK**. Same app, easier install, but unknown changes by
   an anonymous person. Could be checked by diffing it against the
   Parrot-signed 5.2.7 (decompile both, compare code).
3. **Patch FreeFlight Pro yourself** (apktool or jadx, edit smali, re-sign
   with your own key) to fix a specific problem on the Fairphone. Fine for
   targeted fixes. Class names aren't obfuscated (`com.parrot.freeflight...`),
   which helps. A full rebuild from decompiled code is not realistic (big app,
   native libraries).
4. **Write a small app on Parrot's open-source ARSDK3.** Parrot's `Samples`
   repo (last push 2018) has an Android `SDKSample` with
   `SkyController2Drone.java`, USB accessory handling and an
   `H264VideoView`. The controller's sticks fly the Disco by themselves, so
   the app only needs connect, video and a HUD. Adding SBS rendering with
   lens correction is a small step. Catch: the prebuilt `com.parrot:arsdk:3.14.0`
   is gone (404 on JCenter and Maven Central), so ARSDK3 must be built from
   source (`arsdk_manifests`, `repo`, old NDK) in a container, then
   modernised for current Android (targetSdk, Gradle). Estimate: 1 to 3
   weeks of evenings, mostly fighting the 2017-era build.

Recommendation: try option 1 on the Fairphone first. Check FPV mode, live
video and USB detection. Only if something breaks, choose between a
targeted patch (3) and our own app (4).

## 11. Open-source FreeFlight replacement: options (2026-11-18)

### Decompiling FreeFlight Pro: reference only

- Useful to read how Parrot did things (FPV renderer, Cockpitglasses
  profiles, settings). Not usable as the base of an open-source project:
  - Decompiled Parrot code can't be republished under an open licence.
  - The app is large: two dex files, ~48 native libraries per ABI, OpenCV,
    a vision model.
  - The result would never be a clean source tree.
- Fine for private, targeted patches (section 10, option 3).

### Auriga Bebop: not a good base

- Closed-source paid app by "Auriga software" (Android `com.swg.andrea.auriga`,
  iOS id1455241275), FPV with HUD, head tracking, Disco ILS landing aid and
  airspeed. Last Android update July 2021 per AppFollow.
- Decompiling it has the same problems as FreeFlight, with less to gain.
- (No "Aurora" app found for Parrot drones. Auriga is probably the one.)

### AR.Pro 3: closed, but maintained and has a VR mode

- Paid app by Shell M. Shrader (Shellware, `com.shellware.arpro3`). Listing
  claims Bebop 1/2, Disco, Mambo, SkyController integration, flight plans and
  a "Cardboard VR mode". Built on his Unified GroundSdk (below). June 2026
  commits in the fork mention an "ARPro3 parity audit", so it seems alive.
  Play Store availability and Android version support not checked.
- A turnkey candidate if closed source is acceptable.
- **Play Store check (2026-11-18):** still listed, €10.99, 10K+ downloads,
  version 1.5.1.4, **last updated Sep 30, 2018** (released Jan 10, 2016).
  Description: "Disco and Mambo+MiniCam are fully supported in addition to
  the Parrot Bebop V1 and V2", "Sky Controller V1 and V2 Integration",
  "Cardboard (VR) Mode", "Disco support including Flight Plan". A June 2020
  review says the developer doesn't answer emails.
- **Fairphone 5 compatibility: unlikely through the Play Store.** A 2018
  build targets an old API level, and since Aug 31, 2024 Google Play hides
  apps targeting below API 33 from new users on devices running a newer
  Android. Expect "made for an older version of Android" on the phone
  (check in the Play app). If the APK were obtained some other way, it
  would probably install (Android only blocks targets below 23/24) and the
  native libraries' ABI would decide the rest. It predates Unified GroundSdk,
  so it runs on Parrot's old ARSDK3. The June 2026 fork commits mentioning
  "ARPro3 parity" hint at a newer version, but none is published on Play.

### Unified GroundSdk: the real open-source base

https://github.com/UnifiedGroundSdk/groundsdk-manifest , by the same
Shell M. Shrader ("synman", also seen in the 2016 Parrot SkyController 2
forum thread).

- Fork of Parrot's **GroundSDK** (the FreeFlight 6 SDK, BSD-3-Clause,
  `Copyright (C) 2019 Parrot Drones SAS`), adding back Mambo, Bebop 1/2,
  **Disco**, Bluegrass, and controllers **SkyController 1, 2 and 3**.
- Changes:
  - `arsdk-ng` provides the legacy ARStream2 RTP ports at connection.
  - `arsdk-xml` re-exposes legacy commands.
  - `groundsdk-android` holds the device, instrument and peripheral support
    for the legacy drones (e.g. `SkyController2Gamepad`,
    `BebopStreamServer`, `BebopLocalRtspServer`, Disco checks in
    `DeviceModels`).
- USB link to the controller is in the SDK
  (`sdkcore/.../backend/mux/ArsdkUsbMuxBackendController.java`).
- **Headset view is already in the SDK**: package
  `com.parrot.drone.groundsdk.hmd` (`GsdkHmdView`, `LensProjection`,
  `Compositor`, `Overlay`, lens mesh and shaders in `res/raw`, ~3,200 lines).
  It renders the live stream side by side with lens distortion, adjustable
  left/right lens offsets and vertical offset, a UI overlay layer for the HUD,
  and a see-through mode using the phone camera. Parrot built it for
  Cockpitglasses 3 (Anafi).
- The bundled demo app (`groundsdkdemo`) already has `HmdActivity`: it opens
  the drone's live stream in `GsdkHmdView` with sliders for the lens offsets.
- Activity: 2019 to 2020 initial work, then 9 commits on 2026-06-11/12
  ("Bebop family fixes + flight-data downloaders + Disco flight tuning",
  "per-device SkyController gamepad peripherals", "streaming bridge
  hardening", "10 crash/correctness hotfixes"). One-person project, no stars
  to speak of. Author called it "about 90% stable", mostly tested on Bebop 2
  and Anafi.
- Build: Parrot's `repo` + Alchemy native build, NDK r17b to r22 (pinned
  `21.4.7075529`), `minSdkVersion 24`, `targetSdkVersion 28`,
  `compileSdkVersion 28`. Linux host (Docker is fine).
  `repo init -u https://github.com/UnifiedGroundSdk/groundsdk-manifest`.

### OpenFlight

Parrot's open-source core of FreeFlight 7 (BSD-3) targets the Anafi Ai/USA
generation. Not needed here, since Unified GroundSdk already covers the
Disco.
Repo not verified.

### Proposed plan for an open-source "FreeFlight FPV" app

1. **Build the fork and its demo app** in a Docker container (Ubuntu 20.04,
   NDK r21, JDK 11). Sideload `groundsdkdemo` on the Fairphone, connect by
   USB to the SkyController 2, open the Disco and its HMD activity. This alone
   may already give side-by-side video. Estimate: a weekend or two, mostly
   the build system.
2. **Small dedicated app** on top of the fork's `groundsdk` and
   `arsdkengine` modules: auto-connect to the controller, full-screen
   `GsdkHmdView`, HUD overlay (altitude, speed, battery, GPS, link quality,
   distance home), saved lens settings, a non-VR view for preflight. The
   controller's sticks fly the Disco, so no piloting UI is needed. Estimate:
   1 to 2 weeks of evenings.
3. **Modernise**: raise targetSdk to 34/35, newer Gradle/AGP, 16 KB page
   alignment of native libraries. The alignment is needed for newer Android
   devices. The Fairphone 5 uses 4 KB pages. Publish on GitHub, possibly
   F-Droid.

Risks:

- One-maintainer fork.
- Disco + SkyController 2 over USB on recent Android untested by me.
- Lens geometry made for Cockpitglasses 3. The offsets are adjustable, but
  the distortion profile may need tuning for another headset.

## 12. Unified GroundSdk as the base of a FreeFlight replacement (2026-11-18)

Code check of `UnifiedGroundSdk/groundsdk-android` (master, June 2026):

- **Disco runs through `BebopFamilyDroneController`**, which registers what
  a HUD needs: altimeter, attitude indicator, compass, GPS, speedometer,
  battery info, flight meter, radio (`BebopRadio`), alarms, flying
  indicators, plus Disco-only `DiscoPitot` (airspeed) and
  `DiscoFlightTuning`. Also return home, flight plan, geofence, media store,
  camera, gimbal (Anafi classes reused for the shared ARSDK commands).
- **Video through the SkyController 2 is explicitly supported**:
  `BebopStreamServer` picks the "mux/arstream2" transport when the drone is
  reached through a SkyController 2/2+ over USB ("The SC2 family tunnels
  arstream2 over the MUX protocol on the USB link"), and "net/arstream2" for
  direct Wi-Fi (via a loopback RTSP bridge, `BebopLocalRtspServer`, so Parrot's
  pdraw player can consume it). Live only, no replay.
- `SkyControllerDroneFinder` and `RCController` know the Disco, so pairing
  through the controller is handled.
- Some 2026 code has `TODO(bench)` notes (e.g. SPS/PPS values in the RTSP
  bridge), i.e. not everything was verified on real hardware.
- Licence: BSD-3-Clause, so the app can be published under any open-source
  licence (keep Parrot's copyright notice).

### App architecture

- Modules from the fork: `sdkcore` (native ARSDK, mux, pdraw), `arsdkengine`
  (device support), `groundsdk` (public API, including `GsdkHmdView`).
- Screens:
  1. Connection: wait for the SkyController 2 on USB, show the Disco's
     state (controller battery, drone battery, GPS fix, calibration).
  2. Preflight / normal view: `GsdkStreamView` with a 2D HUD.
  3. **FPV headset view**: `GsdkHmdView` full screen, landscape, HUD drawn
     as the HMD overlay (altitude, airspeed, ground speed, battery, link
     quality, distance and bearing home, artificial horizon), lens offsets
     saved in preferences.
  4. Settings: a few Disco settings (return home altitude, geofence,
     video quality), lens calibration.
- The SkyController 2 sticks fly the Disco directly, so no virtual sticks.
  Controller buttons can be mapped (`SkyController2Gamepad`) to toggle
  views or start recording.
- Out of scope at first: flight plans, media download, firmware updates,
  maps.

### Effort (evenings, rough)

| Step | Work | Estimate |
|---|---|---|
| 1 | Docker build env (repo, Alchemy, NDK r21, JDK 11), build `groundsdkdemo` | 1 to 2 weekends |
| 2 | Bench test on Fairphone: SkyController 2 USB, Disco telemetry, live video, HMD activity | 1 to 2 evenings |
| 3 | Minimal FPV app (screens 1 to 3) | 1 to 2 weeks |
| 4 | HUD polish, settings, lens tuning for the headset used | 1 week |
| 5 | Modernise build (targetSdk 34+, AGP), publish | a few days to a week |

Step 2 is the go/no-go: if the demo app shows Disco video in its HMD view on
the Fairphone through the SkyController 2, the rest is ordinary Android work.

### Risks

- Single maintainer fork. Fixes for Disco + SkyController 2 issues may be on
  us (possibly upstreamed to the fork).
- The native build is the most fragile part (old toolchain).
- Untested combination: Disco + SkyController 2 + recent Android.
- Lens distortion mesh made for Cockpitglasses 3. Other headsets may need a
  different mesh.

## 13. Parrot Sphinx simulator (2026-11-18)

- Sphinx is Parrot's drone simulator, not a hardware emulator board. It runs
  the **real drone firmware** compiled for PC (`*-pc.ext2` images, managed
  by a `firmwared` daemon) inside a simulated world. The world is Gazebo 7
  in Sphinx 1.x, and Unreal Engine in today's Sphinx for the Anafi
  generation. Apps connect to the simulated drone over the network as if it
  were the real one.
- Sphinx 1.x supported Bebop 2 and Disco (firmware index listed Disco
  1.3.0 to 1.7.1). A Nov 2022 forum reply: "sphinx 1.8 and Bebop2 are not
  supported anymore". The firmware host `plf.parrot.com` no longer resolves
  (checked 2026-11-18) and the Wayback Machine has no copy of those images.
  Current Sphinx only simulates Anafi-family drones.
- The fork's author used "a VM based instance of Sphinx" and has a 2020
  commit "Sphinx compatibility for legacy drones", so he still has a working
  setup. The images might be obtainable from him.
- Limit for us: a simulated drone is reached over the network, so Sphinx
  can't test the SkyController 2 USB path, which is the riskiest part. It
  would only help develop HUD/telemetry and the direct Wi-Fi video path.

## 14. Open-source way to simulate the Disco (2026-11-18)

No open-source simulator runs Parrot's firmware. But we don't need the
firmware: the app only sees the ARSDK protocol, telemetry and an RTP H.264
stream. So build a **"virtual Disco"** from open-source parts:

1. **Protocol: Parrot's `arsdk-ng`** (BSD-3, also in the Unified GroundSdk
   manifest). It contains the device side, not just the controller side:
   `arsdk_backend_net` (listens on TCP 44444 for the handshake),
   `arsdk_publisher_net` / `arsdk_publisher_avahi` (discovery),
   `arsdk_peer_accept` with the JSON reply, `arsdk_cmd_itf` to send events.
   `examples/device.c` (674 lines) is a ready-made fake drone (declared as
   `ARSDK_DEVICE_TYPE_BEBOP_2`). Changes: declare a Disco, add the ARStream2
   ports to the JSON, send the Disco's state events, answer the video-enable
   command by starting the stream.
2. **Flight data: ArduPilot SITL** (plane, flying-wing model; ArduPilot has
   Disco parameters). A small bridge turns MAVLink (attitude, altitude,
   airspeed, GPS, battery) into ARSDK events. Simpler first step: scripted or
   replayed telemetry.
3. **Video:** GStreamer `x264enc ! rtph264pay` to the client's port 55004.
   Source: a test pattern or a recorded Disco video at first, later a camera
   rendered by **Gazebo** (`ardupilot_gazebo` plugin) or **FlightGear**
   following the SITL flight.

Two ways to use it:

- **PC only:** the phone connects to the PC over Wi-Fi as if it were the
  Disco (direct Wi-Fi path). Tests HUD, telemetry, video decode and SBS, not
  the SkyController 2 USB path.
- **With the real SkyController 2:** the PC runs a Wi-Fi access point
  (`hostapd`, 2.4 GHz) with the paired Disco's SSID (`DISCO-xxxxxx`, open)
  and the address `192.168.42.1`. The controller connects to it as if it
  were the Disco, and the phone uses the controller's USB link as in flight.
  Tests the full chain. Unknowns: which state messages `mppd` waits for
  (capture a real session with `tcpdump` to copy them) and its product
  checks (it rejects unsupported models, so the fake must say Disco).

Effort (evenings): fake Disco with test video and scripted telemetry, a few
evenings; SITL bridge, about a week; Gazebo camera video, about another week.

Value: the real Disco on the bench (propeller off) already tests connection
and video. The virtual Disco adds flight-like telemetry for HUD work,
repeatable tests, link-loss scenarios, and development without the
hardware at hand.

Other open-source simulators (Gazebo, ArduPilot or PX4 SITL, FlightGear,
JSBSim) can supply physics and imagery but none speaks ARSDK, so the
`arsdk-ng` fake device is needed in any case.

## 15. Software-only test rig findings (2026-11-18)

- `sdkcore` has `ArsdkDebugMuxBackendController`: the SkyController's USB
  "mux" protocol over TCP to `arsdk_debug_usb_bridge_address`:
  `arsdk_debug_usb_bridge_port` (default 13579), enabled by
  `gsdk_usb_debug_enabled` (true in `groundsdkdemo`), or found by DNS-SD
  service `_arsdk-mux._tcp.`. An emulated app can use the same mux code path
  as the real controller.
- `arsdk-ng/examples/device.c` can serve mux over TCP (accept + `mux_new`)
  and the Wi-Fi protocol. Used as the reference for our TypeScript fake
  SkyController 2 + Disco (new software is TypeScript, not C).
- The fork builds `x86_64` native libraries (`groundsdk-product/buildcfg.py`).
- Host: `/dev/kvm` usable, Docker, 8 cores, 30 GB RAM, 116 GB free.
- Full plan: `PLAN.md`.

## 16. Parrot Ground SDK EULA (2026-11-18)

The Unified GroundSdk manifest carries Parrot's `EULA.md` ("PARROT GROUND
SDK End User License Agreement", version 1.1, June 2020). It applies to the
SDK as a whole; components such as Ground SDK Mobile, PDrAW and Olympe are
BSD-3-Clause (EULA 2.3). What matters for us (my reading, not legal advice):

- 2.1: we may use the SDK to build an "Application Product" and distribute
  it, "for use with the Parrot Drone". An app for the Disco qualifies.
- 2.2(1): don't distribute, link or integrate the SDK "such that the SDK
  becomes subject to another open source license". Our BSD-3 licence is
  fine; never pull GPL code into the app.
- 2.2(2): don't reverse engineer or decompile parts of the SDK that aren't
  provided as source. We only use source.
- 2.2(3): our source must carry "Portions copyright (c) 2019–Present PARROT
  DRONES SAS. All rights reserved." where our own copyright notice is.
  It is in `NOTICE` and `README.md`. It is kept out of `LICENSE` so
  GitHub detects plain BSD-3-Clause. It should also go in source file
  headers.
- Sphinx has its own licence (testing only, no modification); not used.
- 4.3: Parrot warns that modifying the SDK may affect drone control and
  cause damage or injury; relevant once we patch the fork.

**Acceptance (2026-11-18):** Parrot's build tool (`dragon_build`) requires
accepting the EULA on first run and stores a marker
`~/.config/dragon_build/EULA-<md5 of EULA.md>`. The user accepted the EULA
explicitly in the chat (no terminal access at the time); the marker
`EULA-9f6684a0241a5a845bfc8395aaec0886` was created in the
`disco-fpv-dragon` Docker volume on their behalf. If the EULA text changes
(new md5), the build will ask again: re-confirm with the user, or they run
`make sdk-eula`.

**FreeFlight Pro conditions of use (2026-11-18):** the user accepted
Parrot's "Conditions of use of the Parrot FreeFlight Pro application" in
the chat, to use the community FreeFlight Pro 5.2.7 build in the test
emulator for validating the fakes; "Accept" was tapped on their behalf.
A fresh emulator needs it tapped again (the FreeFlight scenario assumes it
was).

## 17. Fakes available in the SDK (2026-11-18)

- **No protocol-level fake SkyController in the fork.** What exists:
- **`MockArsdkCore`** (`groundsdk-android/sdkcore/testing`, module
  `sdkcore-testing`): Java replacement of the native ARSDK core for tests.
  API: `addDevice(uid, type, name, ...)`, `deviceConnecting/Connected/
  Disconnected(handle)`, `commandReceived(handle, ArsdkCommand...)` to inject
  events, `expect(Expectation)` / `assertExpectation` / `assertNoExpectation`
  to check commands sent, `ArsdkCommandEncoder`/`Decoder` helpers. Parrot's
  full test suite wasn't published: only
  `arsdkengine/src/androidTest/.../AnafiBatteryGaugeUpdaterTests.java` uses
  it. Bypasses native code, mux and video.
- **`arsdk-ng/examples/device.c`** (674 lines): Alchemy module
  `arsdk-ng-device`; sends a Bebop 2 identity and one GPS event by default;
  supports mux over TCP and the Wi-Fi backend. `examples/controller.c`
  (2,421 lines, module `arsdk-ng-controller`) is the matching controller.
- `arsdk-ng/tests` has protocol encode/decode tests (`tst-arsdk`).
- Decision (2026-11-18): adapt `device.c` (C) for the end-to-end fake;
  `MockArsdkCore` for fast tests; new tools in TypeScript. See `PLAN.md`
  section 2a.

## 18. Findings from building the test rig and app (2026-11-18)

- **Parrot's stream receiver and periodic IDR frames.** libvideo-streaming
  (`vstrm_rtp_h264_rx_check_missing_frames`) treats the H.264 `frame_num`
  reset at an IDR as missing frames ("TODO: handle reset to 0 for IDR
  frame"), and the decoder then hides frames. A stream with periodic IDRs
  plays black or frozen at random. Parrot's drones stream with intra
  refresh; the fake camera now does too.
- **GroundSdk HMD shaders are invalid GLSL ES 3.00** (explicit uniform
  locations need 3.10): black headset view on strict GL implementations
  (emulator SwiftShader and ANGLE). Phone drivers may tolerate it. Fixed by
  our SDK patch (`patches/packages/groundsdk-android/`). Worth checking on
  the Fairphone 5 (Adreno 643) at checkpoint A whether FreeFlight-era
  Parrot code would have worked there unpatched.
- **Parrot's example device accepted one mux session at a time** and
  refused newcomers until pings timed out: fixed in fake-sc2 (a new
  connection replaces the old session).
- **Targeting Android 15 with the 2020 SDK** needed only
  `android:exported` on the SDK's `RcAccessoryBootstrapActivity`.

## 19. FreeFlight Pro against the fakes (2026-11-18)

- FreeFlight Pro 5.2.7 (ARSDK3) runs on the Android 15 x86_64 emulator via
  ARM translation. It talks to a SkyController 2 only through
  `UsbManager.openAccessory`, so only the Wi-Fi Disco path is testable.
- Discovery: NSD/mDNS `_arsdk-090e._udp`; the TXT record must be the raw
  string `{"device_id":"<serial>"}` (Android NSD: an attribute with that
  name and no value), else FreeFlight crashes in
  `UserProduct.extractUidFromTxtRecord`.
- Handshake (TCP 44444): FreeFlight sends its JSON with
  `arstream2_client_stream_port` / `arstream2_client_control_port`; the
  fake answers with `status`, `c2d_port`, `arstream_max_ack_interval -1`,
  `arstream2_server_stream_port 5004`, `arstream2_server_control_port
  5005`, and sends RTP to the client's stream port.
- The emulator's user-mode network can't deliver guest UDP to arbitrary
  host ports reliably, so the fake Disco runs inside the emulator (NDK
  build) and the host's fake camera reaches it through `adb emu redir`.
  `adb shell` with an inline background job never returns: start it from a
  script on the device.
- Needed for a clean HUD: `MagnetoCalibrationStateChanged(1,1,1,0)` and
  `MagnetoCalibrationRequiredState(0)`.
- Only one controller at a time: other GroundSdk apps on the emulator auto
  connect to the in-emulator Disco over Wi-Fi, so they are force-stopped.
- Piloting from FreeFlight over Wi-Fi: there is no take-off button for a
  Disco without a SkyController ("A remote controller is required to pilot
  the drone"). LANDING (with a dropdown) and return home / STOP RTH work.
  They send `Ardrone3.Piloting.Landing` and `NavigateHome(1/0)`. FreeFlight
  also streams PCMD at about 25 Hz while connected. Its HUD shows altitude
  only with a GPS fix, and the distance from the phone's own location.
- GroundSdk (demo HUD, `ManualFlightPilotingItf.smartTakeOffLand`) sends
  `TakeOff` for the Disco. When the drone reports it is moving, it sends
  `UserTakeOff(1)` instead, for a thrown take-off. The cut-out button sends
  `Emergency`. Its return home sends `NavigateHome(1)` and needs
  `NavigateHomeStateChanged` to be available.
- FPV mode (Cockpitglasses 1/2, manual/auto) is in Interface settings. On a
  Disco it is toggled from the SkyController, so it can't be shown here.

## 20. Emulating the SkyController 2 USB link in the emulator (2026-11-19)

Goal: the app's real USB path (`UsbManager` accessory, `openAccessory`,
mux over the accessory's bulk endpoints), not the debug TCP bridge.
Findings on the Android 15 x86_64 emulator (kernel 6.6 GKI):

- The kernel loads `dummy_hcd`: a virtual USB device controller
  (`/sys/class/udc/dummy_udc.0`) wired to a virtual host controller
  (`usb1`, "Dummy host controller"). It also has USB/IP's `vhci_hcd`.
- The Android accessory gadget function is built in (kernel symbols
  `accessoryusb_func`, `acc_ctrlrequest`), although no `F_ACC` option
  shows in `/proc/config.gz`. `mkdir functions/accessory.gs2` in the
  configfs gadget `g1` creates `/dev/usb_accessory`.
- The USB Gadget HAL is the AOSP example stub and `sys.usb.configfs=0`.
  Nothing configures the gadget. `UsbDeviceManager` uses its legacy
  handler: properties `sys.usb.config` / `sys.usb.state`, set by
  `init.usb.rc`. The sysfs writes fail harmlessly.
- `UsbDeviceManager` ignores accessories unless the
  `android.hardware.usb.accessory` feature is declared. The emulator
  image doesn't declare it, so we added it to `/system/etc/permissions`.
  Steps: start the emulator with `-writable-system`, run `adb remount`
  twice with a reboot, then reboot to load it.
- With the gadget bound to `dummy_udc.0`, the phone appears to itself as
  USB device 18d1:2d01 on `usb1`. A host program (root, usbfs) can then
  do the AOA handshake (51 protocol, 52 strings, 53 start). Then:
  - the kernel raises `ACCESSORY=START`;
  - Android switches to `accessory,adb`;
  - after a re-enumeration (UDC unbind/bind, the HAL's job on a phone),
    it reports "entering USB accessory mode", broadcasts
    `USB_ACCESSORY_ATTACHED` and shows "Open Disco FPV to handle ...?".

  GroundSdk then opens the accessory and runs mux on it.
- Each USB function change restarts `adbd` (through `none`), and init
  kills everything in adbd's cgroup. So a helper started from `adb shell`
  must move itself out (`/sys/fs/cgroup/cgroup.procs`). The test runner's
  adb calls retry once after `wait-for-device`.
- Result: `aoa-host/aoa_host.c` (NDK, runs in the emulator) plays the
  SkyController's USB side and relays to `fake-sc2 --mux`. `make
  check-usb` runs all app scenarios this way, green. This includes a real
  unplug and replug: `unplug` on the fake closes the session, and
  aoa-host unbinds and rebinds the gadget and does the handshake again.

- **FreeFlight Pro over the emulated USB** (2026-11-19): with
  `make emu-usb`, our app uninstalled and FreeFlight installed, Android
  offers "Open FreeFlight Pro to handle Fake SkyController 2". FreeFlight
  then connects to the fake SkyController 2 and the Disco behind it. It
  shows the controller page (USB icon, battery, serial, versions), live
  video and telemetry. With a controller present, it also shows its
  hand-launch and Cockpitglasses buttons. Gaps it showed, fixed in the
  fake: controller serial (`ProductSerialChanged`) and magnetometer
  calibration (`MagnetoCalibrationState` and `V2`, else a red CALIBRATION
  alert). FreeFlight keeps a stuck frame when the stream's resolution
  changes mid-stream (test pattern 1280x720 to another size), so the
  simulator's camera is 1280x720 too. FreeFlight takes off a Disco from
  the controller's own take-off button, with no app command. So
  fake-sc2's `button takeoff` / `button rth` on a button the app didn't
  grab now act on the drone like the real controller. Reference
  screenshots of FreeFlight's
  Cockpitglasses mode flying the simulated Disco:
  `docs/screenshots/freeflight-cockpitglasses-sim.png` (small central
  green text cluster, dashed horizon, centre marker, home arrows).

## 21. Simulated Disco with a camera (2026-11-19)

Chosen stack (all in Docker, `make sim`):

- **ArduPilot SITL, ArduPlane 4.5.7**, model `plane-elevon` (flying wing),
  `sim/disco.parm`: take-off to 50 m, 80 m circles, return home at 50 m,
  simulated 3S 2700 mAh battery, no failsafes. ArduPilot is GPLv3 and
  FlightGear GPLv2: separate programs in containers, not linked into the
  BSD app. ArduPilot flew on the real Disco (community port), so its
  flight behaviour is a fair stand-in.
- **FlightGear 2020.3** as a pure viewer (`--fdm=external`, native-fdm from
  SITL), invisible `ufo` aircraft, view from the nose = the Disco's camera.
  Findings:
  - Mesa's software rasterizer (llvmpipe) is unusable for FlightGear's
    scenery: about one frame per five minutes (main thread blocked on
    texture uploads), even with 3D clouds and random objects off.
  - The host has an Intel Arc iGPU (Lunar Lake): VirtualGL 3.1's EGL back
    end (`vglrun -d /dev/dri/card1`) renders on it and draws into Xvfb;
    15 fps (the throttle) at 960x540. Lunar Lake needs Mesa 24.1+, hence
    Debian trixie (Mesa 25); EGL wants the card device, not the render node.
  - trixie's `flightgear-data-base` (2020.3.19+dfsg) has no terrain at all;
    bookworm's (2020.3.17) ships Hawaii and Iceland: copied in a build
    stage. Home is Kapiolani Park, Honolulu (Waikiki towers, Diamond Head,
    coast). FlightGear starts at the home position so its tiles are loaded.
  - SITL sends a native-fdm packet every physics step; FlightGear reads one
    per frame and lags by minutes (full UDP queue). The bridge keeps only
    the latest packet (5503) and forwards it at the frame rate (5504).
  - FlightGear asserts in D-Bus without a session bus:
    `DBUS_FATAL_WARNINGS=0`.
  - GStreamer captures the Xvfb display (ximagesrc), H.264 intra-refresh,
    RTP to fake-sc2's video input: the same path as the test pattern.
- **Bridge** (`sim/bridge`, TypeScript, own minimal MAVLink codec, no npm
  runtime dependency). It sends SITL telemetry (attitude, position,
  speeds, VFR_HUD, battery, GPS, home) to fake-sc2's control socket at
  10 Hz (`sim external`). It sends the app's piloting commands, queued by
  fake-sc2 (`events`), to ArduPlane:
  - take-off = mode TAKEOFF + arm, then LOITER at 50 m (circling, the
    Disco's "hovering");
  - return home = RTL, stop = LOITER;
  - landing = a two-item mission (home, NAV_LAND at home) in AUTO;
  - emergency = forced disarm.

  Flying states map Disco semantics (`model.ts`, unit-tested).
  `--auto-takeoff` takes off once the EKF uses GPS.
- fake-sc2's control socket now takes several clients (tests and the
  bridge at once).
- Check: `tests/scenarios/sim-flight.yaml` (circling at about 50 m, live
  camera video, fighter HUD, headset with the same picture in both eyes),
  green over the emulated USB accessory as well.

## 22. Disco firmware and FreeFlight vs the fake (2026-11-19)

Question: which features of the real Disco the fake lacked, and adding
them.

### Sources examined (static analysis only)

- **Disco firmware 1.7.1**, `https://firmware.parrot.com/Drones/090e/1.7.1/ALL/disco_update.plf`
  (41,222,212 bytes, SHA-256 `f52f226d04c986b69e4962247d09b95ac634116a5eae7d183523ce9e7f70a056`;
  1.7.0 is at the same path). The PLF's entries are gzip streams, each
  starting with its file path: `usr/bin/dragon-prog` (the flight program),
  `etc/default-dragon.conf` (default settings), `etc/parameters.conf`
  (flight controller tuning), `usr/lib/libarsdk.so`, `libarcommands.so`.
- `dragon-prog` keeps the ARSDK3 generator and decoder symbol names:
  `ARCOMMANDS_Decoder_Set<Command>Cb` lists the **79 commands it handles**,
  `ARCOMMANDS_Generator_Generate<Event>` the **104 events it sends**. The
  flight program is shared with the Bebop line, so animations, headlights
  and Sequoia appear too; the Disco-specific ones include
  `PilotingSettings.CirclingDirection/CirclingAltitude/PitchMode`,
  `Piloting.Circle`, `Calibration.PitotCalibration`, `Mavlink.Start/Pause/Stop`,
  `PilotingState.LandingStateChanged`, the `Rc` feature (RC receiver).
  Not decoded, so never answered: `PilotingSettings.CirclingRadius`,
  `MaxTilt`, `BankedTurn`, `Antiflickering.SetMode`.
- `default-dragon.conf`: max altitude 150, min altitude 5, max distance
  2000 with no-fly-over on, circling clockwise at 50 m, pitch mode normal,
  return home delay 10 s, home type take-off, video auto-record on,
  stabilisation off, 30 fps, picture format snapshot, Wi-Fi auto 2.4 GHz
  channel 1, outdoor, country US with auto-country.
- `parameters.conf` (flight controller): take-off transition at 50 m, cruise
  `NAV_DEFAULT_AIRSPEED` 12 m/s (2 to 20 m/s in flight), default circle
  radius 30 m (home and landing too), max turn rate 35 deg/s, circular
  landing by default (radius 30 m, 10 m/s, 10 deg slope), battery
  percentage table for the 3S pack, pre-flight checks (battery 10 %).
- Setting **ranges** are computed at run time (only "cannot be set to %f.
  Max value is %f." strings): not in any file. The fake uses plausible
  ones (max altitude 25 to 150, min altitude 5 to 50, max distance 10 to
  2000, circling altitude 25 to 150, camera tilt and pan +-80): to check on
  the bench.
- **FreeFlight Pro 5.2.7** (the community re-signed APK, section 19): its
  dex has `$SwitchMap` tables only where its own code switches on an ARSDK
  enum, which shows what it really uses for a Disco: circling direction,
  pitch mode, landing state, alert state, home type chosen, picture and
  video record states and events, video settings, Wi-Fi selection,
  security and authorised channels, pitot and magnetometer calibration
  states, sensors list, Mavlink playing state, RC receiver states, motor
  errors. Its classes `FixedWingSettingsBuilder`, `CirclingDirectionState`,
  `PitchModeState`, `LoiterSwitchButtonValueChangedListener` (the loiter
  button: `Piloting.Circle`) match. Earlier fake logs showed FreeFlight
  pushing its stored settings (max altitude, circling, home type, return
  home delay 3 s, picture format) since the fake never reported any.
- GroundSdk builds for a Disco (`BebopFamilyDroneController`): geofence,
  `DiscoFlightTuning` (circling), `DiscoPitot`, return home, flight meter,
  system info, magnetometer, motors, sensors state, media store, removable
  storage, Wi-Fi access point, camera, gimbal, alarms: all fed by the
  events above.
- Decompiling FreeFlight with jadx was not done (running the downloaded
  decompiler was refused by the session's permission check); the string
  analysis was enough.

### What the fake now does (`fake-sc2/src/disco.c`, flight in `fake_sc2.c`)

- Answers AllSettings and AllStates like the Disco: identity (serial
  high/low, CPU id, motor and GPS versions, ARCommands version, run id),
  all piloting, return home, camera, Wi-Fi and flight plan settings, motor
  error states, flight meter, sensors, internal storage (32 GB, photo and
  video counters), picture and video states, alert, calibrations, home type
  availability, camera orientation and velocity range, flight plan
  availability and components, Mavlink state.
- Every setting the firmware decodes is stored (kept across connections),
  clamped to its range and echoed; `Common.Settings.Reset` restores the
  defaults.
- Media: `PictureV2` (busy, taken, ready, counters), `VideoV2` start/stop
  with events and timestamps; video auto-record from take-off to landing.
- Calibrations: magnetometer axis by axis, pitot in progress then done;
  flat trim.
- Wi-Fi: scan results, authorised channels (US), manual or automatic
  channel, WPA2 key.
- Alerts from the battery level (low 20 %, critical 10 %, almost empty 5 %:
  assumed thresholds), or forced (`alert`).
- Flight:
  - the controller's sticks (`sticks`) or the app's PCMD fly it manually
    (bank to turn, pitch to climb, throttle for speed, inverted pitch
    mode);
  - `Piloting.Circle` circles where it is;
  - return home flies over home then circles it. It starts when asked,
    after `return_home_delay` without the controller, or on a critical
    battery;
  - circular landing at the firmware's speed and slope with
    `LandingStateChanged SPIRAL`;
  - geofence, battery drain (45 min);
  - flight plan playing/paused/stopped (takes off if needed, then circles
    home);
  - `Common.Reboot` (the Disco gone for 15 s).
- With the simulator (`sim external`): `Piloting.Circle` = LOITER, the
  sticks = ArduPlane FBWB with RC overrides (checked: stick back climbs,
  centred holds altitude and heading), the circling settings become
  `TKOFF_ALT`, `ALT_HOLD_RTL` and the sign of `WP_LOITER_RAD`/`RTL_RADIUS`,
  and the link-loss and critical-battery returns are sent as `home_start`.

### Still missing

- Flight plan files: GroundSdk and FreeFlight upload the Mavlink file by
  FTP before `Mavlink.Start`; the fake has no FTP server, so a plan's
  waypoints are not flown (only its playing state).
- Media download (FTP or HTTP listing), the RC receiver feature (`Rc.*`,
  for a hobby radio on the Disco), over-heat events,
  `Common.Network.Disconnect`: not modelled.
- Real ranges and alert thresholds: assumed values, see above.

### GroundSdk crash on a malformed value

The first `make check` with the new states failed every app scenario: the
app crashed on connection (`ArrayIndexOutOfBoundsException` in GroundSdk's
`AnafiMotors`), which parses `MotorSoftwareVersionChanged` as
`major.minor.type.count` and indexes the fourth field when there are at
least three. The fake sent "1.0.0"; it now sends "1.0.0.1" (one motor),
and the settings probe checks the format. The protocol tests can't see
such crashes: values GroundSdk parses need the app scenarios too. Also seen
since the Disco reports its internal storage: GroundSdk's media store tries
an FTP session through the controller, which times out (no FTP in the
fake; a warning, not a failure).

### Test rig finding: TCP_NODELAY (see below for the USB link)

A fresh fake took 5.6 s to answer AllStates when telemetry had just been
sent: ARSDK sends acknowledged commands one at a time, each waiting for a
small ACK frame, and with Nagle's algorithm plus delayed ACKs on the mux
TCP socket each waited about 80 ms (a USB link has no such delay). The
fake's mux socket and the probe now set `TCP_NODELAY` (aoa-host already
did): 63 ms. GroundSdk's own debug bridge socket still uses Nagle on the
app's side.

### Protocol tests

`make fake-test` (part of `make check`, no emulator): `disco-probe`
(`fake-sc2/src/probe.c`), a scripted ARSDK controller connecting over mux
like the phone, runs `tests/fake/disco-settings.probe`,
`disco-states.probe` and `disco-flight.probe` against a fresh fake each
(about 90 s). `tests/sim/sim-disco.probe` checks the same piloting through
the simulator (`make fake sim`, then run it with disco-probe by hand).

## 23. FreeFlight against the fakes, controller mapper, failures, map (2026-11-19)

### FreeFlight Pro decompiled (jadx 1.5.1) and exercised

- Its device controllers (`com.parrot.controller.devicecontrollers`) map
  each user action (`userRequested*`, 98 of them) to an ARSDK command: the
  static list of everything FreeFlight can send. For the SkyController 2 it
  includes the Mapper (`MapButtonAction`, `MapAxisAction`, `SetExpo`,
  `ResetMapping`, `Grab`), `Skyctrl` access point, Wi-Fi, calibration and
  co-piloting commands; for the Disco, the settings, media, calibrations,
  Mavlink, `Rc.*` (an RC receiver) and `Piloting.Circle`.
- The SkyController 2 firmware's daemon (`mppd`, firmware 1.0.9) uses 85
  ARSDK commands: the Mapper feature, access point settings, co-piloting,
  its own GPS and battery, Wi-Fi country, drone manager; it also sends
  `Camera.Velocity` and `Orientation` to the drone itself (its sliders).
- In flight FreeFlight grabs nothing and relies on the controller's own
  mapping (Mapper lists); on its control mapping screen it grabs buttons
  0xF018 and the sticks, then all inputs while waiting for one.
- Driven over the emulated USB link (all screens: piloting, recording,
  photo mode, settings Interface, Piloting, Safety, Video, Network, the
  controller's page, buttons mapping and reset, calibration), FreeFlight
  sent 34 distinct commands; the fake handles all of them but
  `Ardrone3.Antiflickering.SetMode` and `PilotingSettings.MaxTilt`, which
  the real Disco's flight program doesn't decode either (no answer is the
  right answer). Its mapping screen shows the fake controller's mapping
  (throttle and loiter on J1, pitch and roll on J2, camera tilt on L1,
  take-off/land), and its pictures show the exposure on R1: the assumed
  default mapping matches. Its calibration page reads the fake controller
  as calibrated. FreeFlight pushes its own stored settings on each
  connection (return home delay 3 s, picture format...).
- `unhandled` on the fake's control socket lists the commands nothing
  handles, for finding gaps with any app.

### FreeFlight's acknowledgement latency (investigated 2026-11-20)

Symptom: over the emulated USB link FreeFlight logs most acknowledged
commands as cancelled after its 5 retries, and the fake logs late
acknowledgements ("ACK: Bad seq"); FreeFlight's UI can lag. Our app
(GroundSdk) on the same link: no timeout, no late acknowledgement.

Measured (aoa-host `AOA_TRACE=1` now decodes the mux stream and logs each
ARSDK frame and acknowledgement with its time):
- FreeFlight command to the fake's acknowledgement back on the USB link:
  median 9 ms, max 33 ms. The relay and the fake are not the problem;
  aoa-host's USB writes stay under 20 ms but for a handful.
- The fake's frame on the USB link to FreeFlight's acknowledgement:
  median 16 ms, but growing by about 100 ms a second after the first slow
  moment, up to 4.8 s. FreeFlight's receiver logs each frame within 1 ms
  of aoa-host writing it: the frames are received at once, the
  acknowledgements leave late.
- The cause is in FreeFlight's network library (ARSDK3 libARNetwork,
  open source, read on GitHub):
  - an acknowledgement wakes the sender thread only when the
    acknowledgement queue was empty;
  - queued acknowledgements then go out one per sender cycle (130 to
    155 ms here, the wait being its own commands' 150 ms acknowledgement
    timeout);
  - it acknowledges duplicates too;
  - acknowledgements of its own commands are only noticed at the next
    cycle. So its commands "time out" although the acknowledgement came
    back in about 10 ms, and it re-sends them.
- The fake retries after 150 ms. It uses arsdk-ng, like the real
  SkyController 2: its firmware's libarsdk has the same table, 150 ms and
  5 retries. Once one acknowledgement is late (FreeFlight's slow start in
  the emulator), each retry adds a duplicate acknowledgement to
  FreeFlight's queue. The queue never empties, and the lag only grows.
  FreeFlight's repeated requests feed it: the Wi-Fi channel list, 21
  acknowledged answers each, asked again every few seconds.

Whether a real phone falls into the same trap is for the bench: it should
be faster to start, but the library behaves the same. For the test rig,
`make fake FAKE_ENV="-e ARSDK_D2C_ACK_TIMEOUT_MS=500"` (arsdk-ng patch
`patches/packages/common/arsdk-ng/0001-peer-ack-timeout-override.patch`)
removes the retry storm: no timeout on the fake's side, FreeFlight's lag
stays around a second instead of several. The default stays 150 ms, as
on the real controller.

### SkyController 2 mapper in the fake (`fake-sc2/src/sc2.c`)

Mapping lists (button, axis, expo, inverted, active product) on
connection, `Map_button_action`, `Map_axis_action`, `Reset_mapping`,
`Set_expo`, `Set_inverted`, grabbed inputs (`Grab_button_event`,
`Grab_axis_event`), mapped actions (return home, take-off/land, record,
picture, exposure, emergency, centre camera, `APP_n` to the app), access
point SSID and channel, co-piloting source. Physical inputs on the control
socket: `button <name>`, `axis <name> <value>`. The Disco's default
mapping is assumed (sticks in mode 2, left slider = camera tilt, right
slider ends = exposure, front buttons = picture and record, settings, B, A
for the app): FreeFlight shows the same.

### The fisheye and the camera tilt

The Disco's 1080p camera has a fisheye lens; the stream is a crop that the
camera tilt moves (digital, no gimbal). The controller's left slider sends
`Camera.Velocity`; the fake Disco moves the tilt at up to 20 deg/s
(`max_camera_velocity_tilt`) within +-80 deg (assumed) and reports
`OrientationV2`. With the simulator, the bridge sets FlightGear's view
pitch offset (`--telnet` property server), so the picture follows. The
app shows the tilt ("CAM -20") and the fighter HUD's horizon uses the
camera's view pitch (attitude plus tilt). The test pattern (video-src)
does not move.

### Failures (`fail <name> [on|off]`)

Fake Disco: motor error, magnetometer needing calibration, pitot needing
calibration, overheat, camera KO, storage full, IMU, barometer,
ultrasound and vertical camera sensors, weak Wi-Fi signal; plus the GPS fix
lost, the video stream lost and a motor cut-out (alert, then a gliding
descent). The app shows warnings from GroundSdk's Alarms instrument
(motor cut-out, motor error, emergency, battery...), its Magnetometer,
Pitot, Radio (RSSI below -80 dBm) and GPS, with the last GPS position.
Not shown by the app yet: overheat, camera KO, storage full (no
GroundSdk component exposes them for this drone), a frozen video.

### HUD in the headset

FreeFlight's Cockpitglasses view keeps its HUD in the middle of the
picture (about 40 % of the width and 25 % of the height of each eye): the
lenses only show the middle, and the bands outside the video are not seen.
The app's headset HUD now stays in a centred area of the video (60 % by
default, a setting from 40 to 100 %), and `app-headset` checks the bands
stay black.

### Moving map

Track-up moving map: the trail, home, north, range ring. It shows in HUD
mode, or over any mode with the controller's map button (B by default),
while held or until pressed again. The last GPS position is kept (saved
every 2 s, a setting). It is shown with its age when the fix or the link
is lost, and also in the settings screen after a restart. Map backgrounds
are XYZ Web Mercator tiles, drawn by the app, rotated with the map and
cached on disk for offline use:
- OpenStreetMap: tiles as viewed only; its tile usage policy forbids bulk
  downloads, so no "download ahead";
- IGN aerial photos of France (Géoplateforme WMTS, Licence Ouverte, about
  20 cm): download ahead allowed;
- any XYZ URL, for example a satellite layer with your own key (MapTiler,
  Mapbox, Esri: their terms apply).
"Download the map around the last GPS position": 1.5 km, zoom 12 to 19, at
most 2000 tiles. Tests use the runner's own tile server (checkerboard
tiles) through 10.0.2.2, allowed in cleartext in debug builds only.

### Head tracking

The Disco's camera is a 1080p fisheye. The stream is a window in it,
moved digitally (`Camera.OrientationV2`, tilt and pan, GroundSdk's
Gimbal pitch and yaw). In the headset view, the phone's game rotation
vector (gyroscope and accelerometer, no compass) points it
(`HeadTracker`, `HeadMath`):
- it follows the head's look direction (the phone's -Z axis), relative
  to the pose when tracking starts or is recentred;
- within the camera's range (+-80 deg assumed);
- at most 10 orientations a second, on changes of 1 deg.

The HUD's centre indicator (`CenterIndicatorView`) shows where the
centred view is: a ring at the nose's place in the picture, or an arrow
and CENTER on the edge of the HUD area when it is out of sight. The
fighter horizon follows the view (roll and pitch for the look direction,
`HeadMath.viewAttitude`). The recentre button (A by default, a setting)
makes the current head pose the centred view and centres the camera.
Outside the headset it just centres the camera. The controller's slider
still moves the camera too, and the head's next move takes over. In the
simulator, the pan turns FlightGear's view (heading offset).

## 24. A better simulator view than FlightGear (research, 2026-11-19)

Question: FlightGear is heavy and shows little near the ground: flat
textured terrain, coarse photos, no buildings or trees at 50 m. This was
web research only, nothing installed. Intel GPU and headless feasibility
come from documentation and forums, not tried.

- **Google Photorealistic 3D Tiles** (in any 3D Tiles renderer): not
  available to projects with an EEA billing address since July 2025
  (HTTP 403). The terms forbid caching beyond the headers and offline
  use, and require the Google attribution on screen. Users report blurry,
  late-loading meshes at drone heights (10 to 500 ft). Even where
  available, it is not a fix for take-off and landing heights.
- **French open data** is the realistic source: IGN BD ORTHO 20 cm photos
  (Etalab 2.0, WMTS), LiDAR HD terrain (50 cm, Etalab 2.0), BD TOPO
  buildings with heights (no official 3D Tiles stream: to convert).
  Grenoble-Alpes Métropole publishes a 1 m terrain model (licence not
  stated).
- **CesiumJS in Chromium** (Apache 2.0): SITL stays the only physics. A
  page sets the camera from SITL's pose over a WebSocket (MAVLink or the
  native-fdm packets we already relay). It shows IGN photos on LiDAR
  terrain and extruded buildings as 3D Tiles. The existing GStreamer
  pipeline captures it from Xvfb. Headless Chromium falls back to
  software rendering unless told otherwise (`--enable-gpu`,
  `--use-angle=vulkan`): to check on this Intel iGPU in Docker first.
  Cesium ion's free plan is non-commercial (15 GB a month). Self-hosting
  the IGN data avoids it. Lowest effort, TypeScript, about 1 GB of
  memory.
- **osgEarth** (MIT): OpenSceneGraph like FlightGear, so the same
  VirtualGL EGL path should work. 3D Tiles through Cesium Native. Needs a
  small C++ viewer.
- **Unreal Engine 5** with Cesium for Unreal (AirSim / Colosseum or a pose
  driven camera): the best photorealism (vegetation). But it is multi-GB
  and fragile headless in containers, there are Intel Arc crash reports
  on Linux, and Colosseum's maintenance is uneven. AirSim flies no
  planes.
- **Gazebo** with ardupilot_gazebo (LGPL): computes its own physics (the
  Disco would need modelling). No 3D Tiles: heightmaps with photos near
  the ground. Not clearly better.
- Rejected: **X-Plane 12** (commercial, Intel Arc on Linux unreliable, no
  headless), **RealFlight** (Windows) and **Webots** (no fixed wing with
  ArduPilot).
- **FlightGear** with photoscenery (orthophotos as terrain textures) and
  osm2city buildings: the cheapest step, terrain stays coarse.

Recommendation: CesiumJS in Chromium with IGN data, moved by the bridge.
Fallback: osgEarth. Interim step: FlightGear with IGN photoscenery.
Unreal only if photorealism with vegetation becomes a must. First step:
check WebGL on the GPU in the container (`chrome://gpu`).

Sources: https://developers.google.com/maps/communications/eea/map-tiles ,
https://developers.google.com/maps/documentation/tile/policies ,
https://community.cesium.com/t/cesium-isaac-sim-terrain-goes-black-at-drone-scale-10-500ft-google-photorealistic-3d-tiles-not-loading-close-up/45997 ,
https://www.data.gouv.fr/fr/datasets/bd-ortho-r/ ,
https://www.data.gouv.fr/datasets/mnt-lidar-hd ,
https://www.data.gouv.fr/datasets/bd-topo-r ,
https://chromium.googlesource.com/chromium/src.git/+/main/docs/gpu/using-gpu-hardware-in-headless-chrome.md ,
https://cesium.com/platform/cesium-ion/pricing/ ,
https://cesium.com/blog/2023/10/05/osgearth-adds-support-for-cesium-native/ ,
https://github.com/ArduPilot/ardupilot_gazebo ,
https://forums.unrealengine.com/t/unreal-engine-5-5-1-segmentation-fault-on-linux-ubuntu-24-10-kernel-6-11-intel-arc-a770/2227491 ,
https://ardupilot.org/dev/docs/sitl-with-realflight.html ,
https://ardupilot.org/dev/docs/sitl-with-webots.html ,
https://wiki.flightgear.org/Photoscenery , https://wiki.flightgear.org/OSM2City

## 25. FlightGear, Gazebo and CesiumJS tried (2026-11-20)

Tried on this PC (Intel Lunar Lake iGPU, `xe` driver, Mesa 25.2), all in
Docker on the GPU, the simulated Disco circling at 50 m:

| | FlightGear (`make sim`) | Gazebo Harmonic (`SIM_ENGINE=gazebo`) | CesiumJS in Chromium (`sim/cesium`) |
|---|---|---|---|
| near the ground | flat terrain with painted textures, no objects | real 3D houses, trees, lamp posts, water tower, with shadows; a made-up place | the real place: IGN 20 cm photos (cars visible), the OSM building footprints and heights as plain boxes; trees only flat in the photos, no relief (no terrain without Cesium ion) |
| flight physics | SITL's plane-elevon model | Gazebo's (ArduPilot's Zephyr, lift and drag per surface), SITL as the autopilot through its JSON interface | SITL (the view only) |
| camera rate | 15 frames/s (configured) | 25 of 30 frames/s (real-time factor 0.88) | 60 frames/s (uncapped) |
| CPU, memory | 43 %, 1.6 GB | 220 % (1 kHz physics in lock step with SITL, rendering), 1.0 GB; the view 0.8 GB more | 80 to 120 %, 0.3 to 0.6 GB |
| line-of-sight view | no | yes (`make sim-view`) | possible (a second camera) |
| state | integrated | integrated | probe only |

Screenshots: `docs/screenshots/flightgear-onboard.jpg`,
`gazebo-onboard.jpg`, `gazebo-line-of-sight.jpg`, `gazebo-chase.jpg`,
`cesium-onboard.jpg`.

Conclusion: Gazebo for now. Near the ground it is the only one with real
objects to fly around and judge height by. It gives the line-of-sight
view. Its flight is physical (a wing with lift, drag and a thrown
launch), not a view moved by SITL. CesiumJS is the way to fly a real
place. The two can meet: the world generator can place OSM buildings and
lay the IGN photos as the ground of a Gazebo world (T6.7).

How the Gazebo simulator works (`docker/gazebo`, `sim/gazebo`):

- Image: Ubuntu 24.04, Gazebo Harmonic (8.15) from OSRF's apt repository,
  ardupilot_gazebo built at a pinned commit (LGPL-3.0: its plugins run
  inside Gazebo, a separate program), the Fuel models downloaded at build
  time. gz-transport's CMake files want `cppzmq-dev`.
- SITL runs ArduPlane with `--model JSON:127.0.0.1` and ArduPilot's
  `gazebo-zephyr.parm` (plus `sim/disco.parm`). Gazebo's ArduPilotPlugin
  exchanges servo outputs and sensor data with it on UDP 9002/9003 in lock
  step. `docker/sitl/run-sitl.sh` takes `SITL_MODEL` and `SITL_DEFAULTS`.
- `sim/gazebo/models/disco_zephyr`: ardupilot_gazebo's Zephyr with its
  links inlined (a DetachableJoint cannot name a link inside an included
  model). It has a nose camera (1280x720, 80 degrees, 5 degrees down),
  streamed by ardupilot_gazebo's GstCameraPlugin (RTP H.264 to
  127.0.0.1:5600) once enabled. `run-gazebo.sh` re-encodes it like the
  Disco's stream (intra refresh, RTCP) to fake-sc2's 55004/55005 and
  keeps a frame a second in `/tmp/camera.jpg`.
- The Zephyr's frame is x left, y back, z up, as the plugin says. Its
  worlds spawn it rolled -90 degrees, standing on its tail (pitch 90), and
  the take-off check refuses with "Bad launch AUTO". Flat on its belly it
  rests 17 degrees nose down and only skids when the motor runs, so it
  cannot take off by rolling either.
- Hand launch, like the real Disco: the world's "hand" model (fixed to the
  world, 1.5 m up) holds the Zephyr level with a DetachableJoint. After
  arming in TAKEOFF, the bridge sends `throw <heading>` over UDP 5410 to
  `gz-helper.py`. The helper is Python because Gazebo's transport has
  Python bindings in the image, none for Node. It releases the Zephyr and
  pushes it for 0.3 s with the ApplyLinkWrench system to 13 m/s, 12
  degrees up. It climbs to 50 m and circles. Without Gazebo nobody listens
  and SITL's own model rolls.
- The world is generated (`sim/bridge/src/gazebo-world.ts`, `make
  sim-world`, fixed seed): a 4 km ground plane (low friction), a road and
  two rows of houses 250 m north, a wood south-west, a hedgerow of oaks,
  scattered trees. Fuel's Open Robotics models (CC-BY 4.0) were made for
  Gazebo Classic. They colour their meshes with Ogre material scripts,
  which Harmonic ignores (black shapes). So the generator writes wrappers
  (`models/fuel_*`) that use their meshes with the textures as PBR albedo
  maps. The water tower's mesh names a texture file Fuel does not
  resolve, so it shows untextured.
- `make sim-view`: Gazebo's GUI in a container on the host's X display
  (`DISPLAY`, `XAUTHORITY` mounted; XWayland here). It uses a minimal GUI
  configuration with the CameraTracking plugin. Its camera moves to the
  pilot's position (`PILOT=0,-15,1.7`) through `/gui/move_to/pose`. Then
  `/gui/track` in TRACK mode turns it to keep the Disco in view.
  MinimalScene's `horizontal_fov` is in degrees. 40 is about the angle a
  monitor fills in the eyes, so the Disco shows at its true apparent size
  (a speck at 300 m, as in real line-of-sight flying). `VIEW=chase`:
  FOLLOW_LOOK_AT 8 m behind, 2 m up, pgains 0.5 and 1 (0.05 lags tens of
  metres behind).
- Gazebo's transport partition defaults to hostname:username. The server
  and the view (run as the host user for the X display) did not see each
  other until both set `GZ_PARTITION=disco-fpv`.
- Rendering is on the GPU: the server opens `/dev/dri/renderD128` and
  loads Mesa's gallium driver (EGL headless).

CesiumJS probe (`sim/cesium`, `docker/cesium`): Playwright's image with
Mesa's Vulkan driver added. Without it Chromium falls back to SwiftShader
(3.4 frames/s). `--use-angle=vulkan` then renders on the iGPU ("ANGLE
(Intel, Vulkan 1.4.318 (Intel(R) Graphics (LNL)))"). It shows IGN's WMTS
orthophotos as imagery and OSM buildings from Overpass, extruded: height,
or levels x 3 + 2 m, else 8 m. Overpass answers 502 when busy: retried. A
camera flies an 80 m circle at 50 m. Not wired to the bridge nor
streamed.

Sources: https://github.com/ArduPilot/ardupilot_gazebo ,
https://gazebosim.org/docs/harmonic/install_ubuntu ,
https://github.com/gazebosim/gz-gui/blob/gz-gui8/src/plugins/camera_tracking/CameraTracking.cc ,
https://github.com/gazebosim/gz-msgs/blob/gz-msgs10/proto/gz/msgs/cameratrack.proto ,
https://app.gazebosim.org/OpenRobotics/fuel/models ,
https://ardupilot.org/dev/docs/sitl-with-gazebo.html ,
https://cesium.com/learn/cesiumjs/ref-doc/WebMapTileServiceImageryProvider.html ,
https://wiki.openstreetmap.org/wiki/Overpass_API

### Camera tilt and pan, textured world (2026-11-20)

Camera tilt and pan in Gazebo: the nose camera sits on a gimbal of two
revolute joints. Pan turns about the wing's up axis, tilt carries
`camera_link`. The links weigh 5 g, and the 5 degree nose down offset is
kept. Each joint is driven by a JointPositionController in velocity mode,
so it moves straight to its target without springiness. Gazebo asks for
an effort limit on such joints, or it ignores their range. The bridge
sends `cam <tilt> <pan>` (degrees, positive up and right) to
`gz-helper.py` every 0.5 s, so a restarted Gazebo or a lost datagram
catches up. The helper publishes the joint targets on
`/disco/camera/tilt` and `/disco/camera/pan`. Checked in flight: the
controller's tilt slider (fake `axis left_slider`) took the view straight
down. Pan was checked with `cam -10 70` sent to the helper directly,
since the fake's control socket cannot set it.

The ground is now textured. `gazebo-world.ts` writes `models/disco_ground`
with flat OBJ meshes whose UVs are world coordinates. So ambientCG
textures (CC0, 1K colour maps, downloaded into the image under
`/opt/disco-textures`) repeat every 4 to 10 m. A plain SDF plane
stretches one texture over all of it. The ground has a meadow, a
patchwork of fields turned 12 degrees (lush, dry, ploughed, stubble,
mown) with grass margins and oak hedgerows near the field, the mown
take-off strip, dirt tracks, an asphalt road, a gravel forecourt and a
pond with trees. The layers sit at heights of 4 to 10 cm so they do not
flicker.

Cost: 232 trees instead of 155. Gazebo 231 % CPU and 1.16 GB (was 220 %
and 1.0 GB), camera 23.8 fps, real-time factor mostly 0.95 to 1.0. Seen
from 50 m the textures blur to an even colour. The stubble texture shows
10 m stripes (a large-scale colour variation would help). The water
tower's texture still fails to load. Screenshots:
`docs/screenshots/gazebo-onboard*.jpg`, `gazebo-chase.jpg`.

Note: after a `make sim`, the fake's own flight model stays off (the
bridge drove it). So scenarios that rely on it (`app-map`: the Disco
circling home) fail until the fake is restarted (`make fake`).

### A nicer world to fly in (2026-11-20)

`gazebo-world.ts` now lays out about 6 by 6 km of detailed countryside.
Fields, roads and river lie within 3 km of the strip. The meadow goes on
to 10 km so its edge isn't seen. The world has:

- fields in one of four tints each, so the patchwork reads from altitude
- crop and stubble textures, coarser and turned with the fields (rows
  instead of 10 m stripes)
- a meandering river with a tree line, and a lake
- two crossing roads with the village and a new hamlet
- two dark forests with trees on their edges
- three gentle hills with mesh collision, more than 1 km away (the
  take-off area stays flat)
- as landmarks, a 60 m red and white radio mast, and a red barn with a
  silo west of the strip
- the strip itself, 380 by 26 m, in lighter mown grass with white
  threshold bars and centreline dashes.

The water tower (its mesh points at a texture that isn't there) and the
untextured grey office building are gone. The mast and the farm, built
from plain shapes, replace them. Objects stay off water, roads, the strip
and the hills. The generator clears its old output first. Trees went from
232 to 274.

Flown back to back on the same loaded machine: Gazebo used about the
same CPU (132 to 147 % against 134 %), the camera gave 15 to 16 fps
against 13, and memory rose from 1.25 to 1.46 GB. Screenshots:
`docs/screenshots/gazebo-onboard.jpg`, `gazebo-strip.jpg`,
`gazebo-overview.jpg`, `gazebo-chase.jpg`, `gazebo-line-of-sight.jpg`.
Left: far woods are dark ground with trees on their edges only. The GUI
views' sky is plain grey.

## 26. Offline OpenStreetMap maps for the app (2026-11-20)

Question: the app's moving map may not prefetch OpenStreetMap's tiles,
yet OsmAnd downloads whole countries. Both are true: the restriction is on
one server, not on the data.

- **tile.openstreetmap.org** (the OSMF's servers, run on donations):
  "Offline use is not permitted", no "bulk download (scrape) tiles or
  offer prefetch features", and "Download city/country for offline use"
  is named as prohibited. Viewed tiles must be cached (HTTP headers, else
  7 days), which the app does. The policy itself points elsewhere: "If you
  require offline maps, use self-hosted tiles or a provider that
  explicitly allows offline/prefetching."
- **The data** is ODbL: anyone may copy it, convert it and ship it, with
  attribution ("© OpenStreetMap contributors"). OsmAnd does that: it
  builds its own OBF files from OSM extracts and serves them from its own
  servers. Its free plan is limited to a few maps, and an installation id
  is sent with downloads. Its format and servers are OsmAnd's (GPLv3
  code), not meant for other apps.
- **Mapsforge**: prebuilt offline vector maps from OSM (ODbL), per country
  and per region, at download.mapsforge.org/maps/v5. For example
  france.map is 3.3 GB. Per former region: rhone-alpes.map 343 MB,
  ile-de-france.map 201 MB, corse.map 26 MB. The server is "not suitable
  for mass downloads"; a fast mirror is at ftp-stud.hs-esslingen.de.
  Hillshading data is at /maps/dem. The Android library renders the maps
  offline (XML render themes, hillshading). It is LGPL v3 with §4(d) and
  §4(e) waived, so a BSD app can use it. Used by OruxMaps, Locus, c:geo.
- **Protomaps / PMTiles**: daily OSM vector basemap builds (planet about
  120 GB, ODbL produced work). `pmtiles extract --bbox=... --maxzoom=...`
  cuts a region into one file (Berlin about 84 MB). Hotlinking their
  builds is discouraged: extract and host or copy the file. MapLibre
  Native Android 11.7.0+ reads a local file
  (`pmtiles://file://<absolute path>`). But it is a full GL map view with
  no offline packs for PMTiles.
- **Geofabrik** .osm.pbf extracts: raw data for building any of the above.

Fit with the app: the moving map draws 256 px raster tiles into a rotating
disc on a Canvas (twice in the headset). Mapsforge renders tiles to
bitmaps from a local .map file. So it can be one more TileSource next to
OSM, IGN photos and custom URLs. The user downloads a region once, or the
app fetches it from the mirror on request (one file, not a scrape). Then
the map works with no network at the flying field. MapLibre would mean a
second map view (or snapshots) for the same disc: heavier for this use.
IGN's photos (France) already allow prefetching (section 23).

Recommendation: a Mapsforge TileSource (T4.x). Pick a .map file (or
download a region), render tiles on the tile threads, keep the disk
cache, put the attribution on the map.

### Built (T6.8)

- `MapsforgeTiles` (app): Mapsforge 0.25.0 (`mapsforge-map-android`,
  `mapsforge-themes`, plus AndroidSVG; NOTICE updated). It opens the
  picked file in place through its document URI (`openFileDescriptor`,
  then `MapFile(FileInputStream, 0, null)`), so a 343 MB file is not
  copied. `DatabaseRenderer.executeJob` renders one 256 px tile with the
  built-in default theme. The bitmap is copied and the renderer's
  released.
- Drawn without labels and symbols, at scale 1. `AndroidGraphicFactory.
  createInstance` sets the device scale to the screen density (2.6 on the
  emulator). That drew POI icons and street names about 3 times too big
  in 256 px tiles. And on a small disc that turns with the track, text
  can't be read anyway. Roads, water, woods, fields and buildings remain.
  The default theme has no style menu to switch POIs off selectively.
- In `TileLayer`, a source with a `mapFile` renders on a single thread
  (the renderer isn't thread-safe). It uses the memory cache only: no
  disk cache, since rendering is fast enough. No prefetch: there is
  nothing to download. Outside the file's area a tile is simply empty.
  Max zoom 18.
- Settings: "Map background" gains "offline map file", after custom URL
  so the existing scenario's cycle still holds. "Offline map file" opens
  Android's document picker (`ACTION_OPEN_DOCUMENT`, persistable read
  permission) and selects it.
- Measured on the emulator (`make map-test`, Lyon, rhone-alpes.map): the
  first tile 316 ms (theme and file index loading), then 54 ms at zoom 15
  and 26 ms at zoom 17.
- Tests: a JVM unit test for the setting. `make map-test` is an
  instrumented test: it renders zooms 13, 15, 17 in Lyon from the real
  file, checks Paris is outside it and pulls the PNGs to out/map-tiles.
  The scenario `tests/scenarios/map-offline.yaml` shows the moving map
  near Grenoble over the file. It is not in the default set: it needs the
  343 MB file on the emulator. The androidTest build needed hamcrest-core
  excluded (duplicate classes with the SDK testing AAR's hamcrest 2.1).

Sources: https://operations.osmfoundation.org/policies/tiles/ ,
https://wiki.openstreetmap.org/wiki/OsmAndMapCreator ,
https://f-droid.org/en/packages/net.osmand.plus/ ,
https://download.mapsforge.org/ , https://download.mapsforge.org/maps/v5/europe/france/ ,
https://github.com/mapsforge/mapsforge ,
https://docs.protomaps.com/basemaps/downloads ,
https://maplibre.org/maplibre-native/android/examples/data/PMTiles/

## 27. Satellite view for the moving map, worldwide (2026-11-20)

Goal: satellite or aerial photos under the moving map anywhere, usable
offline (downloaded ahead), with terms that allow it in this app.

Ruled out:
- **Esri World Imagery**: offline use only through Esri content packages
  with Esri software, otherwise an ArcGIS subscription. Gaia GPS had to
  set its offline download limit to 0 tiles from 2025. Online it also
  wants an ArcGIS account. Still possible as the custom URL with your own
  key, online only.
- **Google, Bing, Mapbox, MapTiler**: keys, and offline caching needs a
  paid licence or their own SDK.
- **EOX Sentinel-2 cloudless 2017 to 2025**: CC BY-NC-SA 4.0
  (non-commercial). The 2016 layer is CC BY 4.0, which is what we use.

Chosen: open national orthophotos where they exist, the Sentinel-2
cloudless 2016 mosaic (10 m, global) elsewhere, picked per tile:

| provider | area | detail | terms | max zoom served |
|---|---|---|---|---|
| IGN Géoplateforme BD ORTHO | France | 20 cm | Licence Ouverte | 19 |
| swisstopo SWISSIMAGE (wmts.geo.admin.ch) | Switzerland | 10 cm | OGD, free use, "© swisstopo"; fair use limits (FSDI terms) | 19 |
| IGN España PNOA-MA (ign.es WMTS) | Spain, Balearics, Canaries | 25 cm | CC BY 4.0, "PNOA cedido por © Instituto Geográfico Nacional" | 19 |
| PDOK luchtfoto Actueel_orthoHR | Netherlands | 8 cm | CC BY 4.0 (Beeldmateriaal Nederland) | 19 |
| USGS The National Map, USGSImageryOnly | USA (contiguous, Hawaii) | about 1 m | public domain | 16 |
| EOX s2cloudless_3857 (2016) | world | 10 m | CC BY 4.0 | 18 served, 15 used |

How (app, `Imagery.kt`, `TileLayer`): `TileSource.SATELLITE` lists the
providers, finest first. For a tile, the providers whose box contains the
tile's centre are tried in order. One is taken when it gives a picture.
Outside its country a service answers 404 (IGN), 400 (swisstopo, USGS
404) or a blank JPEG. PDOK gives one colour, PNOA almost: luminance spread
0 and 9 out of 255 on 64 samples, against 60 to 150 for photos. So boxes
can be rough: a 400/404 is kept as an empty file (not asked again), a
blank tile is skipped, and the next provider is used.

Beyond a provider's maximum zoom, its deepest tile is cropped and
enlarged on the phone. For Sentinel-2 this starts at zoom 15: its 10 m
pixels gain nothing from the server's upscaled 16 to 18. For USGS it
starts at 16. Each provider has its own cache folder. The attribution
under the map is the one of the tile under the Disco. "Download the map
around the last GPS position" works for it: each tile from its provider,
up to 2000.

Probed on 2026-11-20: zoom 15 to 19 tiles in Lyon, Madrid, Amsterdam,
Bern, Honolulu, and border answers in Bern, Geneva, Barcelona, Brussels,
Antwerp. swisstopo also serves pictures outside Switzerland (Lyon), but
its box keeps it to Switzerland, after IGN. basemap.at (Austria, CC BY
4.0) timed out from here: left out for now. Other open national
orthophotos could be added the same way (Belgium, German states, Austria,
Denmark with a token, Japan GSI).

Tests: JVM unit tests (provider order at Lyon, Bern, Madrid, Amsterdam,
Honolulu, Sydney; blank detection). `tests/scenarios/map-satellite.yaml`
(real services, not in the default set) shows Grenoble, Honolulu and
Sydney. Screenshot: `docs/screenshots/app-maps-offline-satellite.jpg`
(offline file and IGN near Grenoble, USGS in Honolulu, Sentinel-2 in
Sydney).

Sources: https://www.esri.com/content/dam/arcgisonline/docs/tou_summary.pdf ,
https://blog.gaiagps.com/esriupdate ,
https://tiles.maps.eox.at/wmts/1.0.0/WMTSCapabilities.xml ,
https://cloudless.eox.at/license-non-commercial ,
https://www.swisstopo.admin.ch/en/conditions-geodata ,
https://www.geo.admin.ch/en/general-terms-of-use-fsdi ,
https://www.ign.es/resources/licencia/Condiciones_licenciaUso_IGN.pdf ,
https://www.idee.es/csw-codsi-idee/srv/api/records/spaignwmts_pnoa-ma ,
https://data.overheid.nl/en/dataset/56588-luchtfoto-beeldmateriaal-2024-7-5cm-rgb-open-data ,
https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer

## 28. FreeFlight vs our app: latency, CPU, memory (2026-11-20)

Setup: the emulator in USB mode (`make emu-usb`, the fake SkyController 2
through aoa-host). FreeFlight Pro 5.2.7 and our usb build are installed
side by side. Each is opened in turn from Android's chooser on the same
fake Disco, hovering at 50 m. Note: FreeFlight runs through ARM
translation on the x86_64 emulator (its native code is ARM only), while
our app runs natively. That inflates FreeFlight's CPU and code memory
here, not on a real phone.

How (`tests/e2e/src/latency.ts`, `make latency`):
- The fake camera can draw the wall clock in each frame
  (`video-clock.py`, `CLOCK_CODE=1`). The code is 26 blocks: white and
  black references, then the milliseconds modulo 2^24 in 24 bits, stamped
  when the frame leaves the test source. `clockcode.ts` finds the row by
  its shape at any scale, orientation or crop and reads it back.
- Screenshots by the emulator's console (`adb emu screenrecord
  screenshot`), timed in its container on the host clock like the camera.
  Each takes 120 to 170 ms, the grab first, then PNG encoding. So the
  latency is close to the lower bound ("capture started N ms after the
  frame left the camera"). Android's own `screencap` takes 260 to 330 ms
  and runs on the device clock. That clock was 960 ms behind the host
  here (measured by pings over a persistent adb shell, within 8 ms).
- CPU from `top` over 10 s, memory from `dumpsys meminfo`, while
  streaming.

Video, glass to glass (camera source to screen, lower bound, median):

| view | our app | FreeFlight |
|---|---|---|
| flight view / piloting view | 125 to 126 ms (38 frames, 81 to 294) | 127 to 130 ms (60 frames, 73 to 239) |
| headset view / Cockpitglasses | about 105 ms (24 frames, small centred code: `CLOCK_BLOCK=12 CLOCK_Y=234`) | not readable: its horizon line crosses the code |

The same within noise. The video path sets it: x264 ultrafast, RTP, fake
relay, emulator network, emulated USB, MediaCodec on the emulator's
decoder, composition. Both apps use Parrot's pdraw with MediaCodec.

Telemetry (`tests/e2e/src/telemetry-latency.ts`): the fake's altitude is
changed at a known host time, then screenshots are taken back to back
until the displayed value changes (static test pattern, `SPEED=0`). Our
app: 208 to 770 ms (median between 381 and 589). FreeFlight: 209 to
834 ms (median between 615 and 788). 10 changes each. The fake puts the
frame on the TCP link within 3 to 8 ms (tcpdump in a throwaway
container), and aoa-host relays without buffering. So most of the half
second is on the phone side for both (the video crosses the same link in
about 125 ms). Not split further: it would need timestamps inside
GroundSdk. Our app is about 0.2 s faster.

Inputs: neither app relays the sticks. The SkyController 2 sends piloting
to the Disco itself, so stick to aircraft latency is the same with any
app or none. What the pilot sees of it is the video latency above.
FreeFlight's own commands (return home, settings) suffer its
acknowledgement lag (section 23). Our app sends only the camera
orientation (head tracking) and button grabs.

CPU and memory while streaming:

| | our app | FreeFlight |
|---|---|---|
| CPU, flight / piloting view | 53 % | 71 to 74 % |
| CPU, headset / Cockpitglasses | 75 % | 128 % |
| PSS | 71 to 82 MB | 168 to 180 MB (237 MB after a longer session) |
| RSS | 180 to 191 MB | 320 to 416 MB |
| native heap | 21 to 25 MB | 54 to 79 MB |
| Java heap | 12 to 14 MB | 14 to 23 MB |
| code | 7.5 MB | 36 to 50 MB |

Found on the way: **a camera stream restart freezes the video for good,
in both apps.** When the stream's timestamps go back (the camera
pipeline restarted), pdraw logs "timestamp rollback from X to Y,
incrementing" for every frame and nothing new is shown. It was still
frozen 30 s later in both. A new session (reconnect) recovers. If the
real Disco's encoder restarts in flight (resolution or mode change, a
video pipeline restart), the picture would freeze. A frozen-video
watchdog that restarts the stream is needed (T8.2).

Also: after `make sim`, `make sim-stop` now sends `sim internal` to the
fake so its own flight model runs again (the bridge had switched it off,
which broke `app-map`).

## 29. What could go wrong with the real Disco (risk review, 2026-11-20)

Facts first. The app sends no piloting, take-off, landing or return home
command. Its only commands are the camera orientation (head tracking) and
button grabs on the controller. The SkyController 2 flies the Disco
without a phone. The Disco's link loss return home depends on the
controller link, not the phone (Parrot's design, not yet checked by us).
So a dead app or phone should leave a blind pilot, not an uncontrolled
aircraft. Everything protocol related was verified only against our
fakes. They were built from firmware 1.7.1 (Disco), 1.0.9 (controller)
and FreeFlight.

Risks, most serious first (likelihood times impact):

1. **Video lost in the headset** (crash, freeze, decoder stall, cable,
   heat, a system dialog): a blind pilot. Evidence: the `app-unplug`
   flake (video not back after a replug, 2 in about 25 runs). A camera
   stream restart freezes the video for good (section 28). A frozen frame
   is not detected. Mitigation: the frozen video watchdog (T8.2), a
   procedure (loiter on the controller, headset off, line of sight), a
   spotter, Do Not Disturb or airplane mode (offline map), our app as the
   controller's default app.
2. **Crash on connection on Android 14 and later** (verified in the
   code): `ArsdkUsbMuxBackendController.requestRcPermission`
   (sdk/packages/groundsdk-android/sdkcore, around line 217) registers a
   receiver without an exported flag and makes a PendingIntent without a
   mutability flag. Our earlier SecurityException in USB mode was this.
   `check-usb` passed only because Android's accessory launch grants the
   permission first. Mitigation: T8.1.
3. **Real hardware differs from the fakes**: the stream through the
   controller, the AOA handshake with a real controller, unexpected values
   in the SDK's parsers (precedent: the AnafiMotors index crash, section
   22), GPU differences for the headset shader. Mitigation: the bench
   with logcat recorded, harden the motor version parsing, a crash
   handler that restarts the flight view.
4. **A button grab swallowing a flight action**: B, A and settings are
   grabbed assuming the default mapping. A pilot's remapping would be
   taken silently. The release of grabs when the app dies is unknown.
   Mitigation: T8.3, and the bench check.
5. **A misleading HUD**: tilt range and sign, alarm thresholds and
   settings ranges are assumed. The fighter horizon adds the tilt. Head
   tracking drifts (no compass in the game rotation vector), and the
   camera stays off centre when the headset view pauses. Mitigation:
   compare with the picture and with FreeFlight on the bench, recentre on
   pause, head tracking last.
6. **Phone heat and battery in a headset**: decoding, two eyes, sensors,
   map rendering, tiles on mobile data. Mitigation: a 30 minute soak,
   maps downloaded ahead or offline, airplane mode.
7. **Acknowledgement lag like FreeFlight's**: not seen with our app on the
   emulated link, and we send few acknowledged commands. Bench: watch for
   retries in logcat.
8. **Wrong build or Disco settings**: the debug build has the TCP bridge
   (install the usb build). The app sets none of the Disco's settings
   (geofence, return home altitude and delay): check them in FreeFlight
   once.

First real flight checklist:
1. T8.1 and T8.2 done; usb build installed; Disco settings checked in
   FreeFlight.
2. Bench outdoors with a GPS fix, propellers off, logcat recorded:
   connection, telemetry, video, firmware versions.
3. Unplug the phone and force stop the app: the sticks still move the
   surfaces.
4. With the app in front: take-off/land, return home, loiter and record
   buttons act on the Disco; map, HUD and recentre buttons work; kill the
   app: those buttons are back to normal.
5. Pull and replug the cable 5 times: the video comes back, the HUD
   flags the outage.
6. Tilt slider through its range: the horizon and CAM value match the
   picture; battery, GPS, alarms match FreeFlight.
7. 30 minutes in the headset view: temperature and battery logged.
8. Video latency on the real link (film the screen and the Disco, or the
   clock method with a screen showing a clock in front of the camera).
9. First flight in the flight view, line of sight, head tracking off,
   with a spotter; loiter and return home from the controller.
10. Then the headset, put on at altitude in loiter; rehearse a video loss;
    head tracking last.

## 30. Before the first flight: T8 work, and crashes in the simulator (2026-11-20)

### A file cleaner damaged the tree (2026-11-20, about 12:40)

Something outside this project's tools deleted files at 12:39 to 12:40.
It deleted files that had an identical copy elsewhere under the project
folder: the pattern of a duplicate file cleaner. Deleted:
- our app's layout XML files (copies in app/build);
- most PNG screenshots (copies in out/ run folders);
- sim/bridge/tsconfig.json;
- the `HEAD` file of all 37 SDK git projects and of the repo manifest;
- the SDK's `.MODULE_NAME*`/licence marker files, COPYING,
  `.clang-format`, Python `__init__.py`;
- three git blobs shared between SDK projects (the empty blob among
  them);
- the patched HMD shaders. They were restored at first to their
  unpatched versions, which made the headset view black again: GL error
  0x502 in glGetUniformLocation;
- out/sdk-aar;
- object files under sdk/out/olympe-linux (the fake no longer linked);
- files in node_modules.

Repaired:
- tracked files checked out again (main repository and every SDK
  project);
- each SDK `HEAD` rewritten from its reflog;
- the three blobs written back from copies in other projects
  (`git fsck` clean everywhere);
- the patch 0001 shaders re-applied (every patch checked with
  `git apply --check -R`);
- olympe-linux clobbered and rebuilt;
- SDK native libraries and AARs rebuilt;
- node_modules reinstalled.

Whatever ran should be told to leave this folder alone. Duplicates are
normal in source trees and build outputs.

### T8.1 USB permission crash (done)

Patch `0003-sdkcore-usb-permission-android-14` changes two things:
- the receiver is registered with RECEIVER_NOT_EXPORTED on API 33+;
- the PendingIntent is explicit (our package) and FLAG_MUTABLE on API
  31+ (UsbManager adds the result to it).

Reproduced and fixed on the emulator. Before: opened from the launcher
with the controller plugged in and no permission, the app crashed
(SecurityException). Now Android asks "Allow Disco FPV to access ...?"
and the app connects. Scenario `usb-permission.yaml` (USB mode, run by
`make check-usb`):
- reinstalls the app (a USB permission lasts until the app is removed;
  `make app-usb-install` leaves a copy on the device);
- replugs the controller;
- dismisses the "Open with" prompt;
- opens the app.

### T8.2 Frozen video watchdog (done; one case not recovered)

- GroundSdk's views keep their last frame when frames stop. pdraw's
  renderer signals "render ready" on its own timer (GLES2 renderer,
  GLES2_RENDERER_DEFAULT_DELAY_MS), even without a new frame: about 28 a
  second through a freeze. So frame-ready callbacks can't tell a freeze.
  Patch `0004-stream-frame-count`: the native renderer counts distinct
  frames rendered. A frame is new when the play timestamp changes, seen
  in the overlay callback, which runs on every render. The count is
  returned with the content zone (a fifth element, no new JNI call) and
  exposed as `getFrameCount()` on GsdkStreamView and GsdkHmdView.
- `VideoWatchdog` (app, unit-tested) is polled every 250 ms:
  - fewer than 3 frames in 1 s is a frozen or slow picture. Warnings:
    VIDEO FROZEN, VIDEO SLOW with some frames, NO VIDEO before the
    first;
  - no new frame at all for 3 s restarts the stream, at most every 4 s
    (VIDEO LOST, RESTARTING until frames flow);
  - a new stream gets 4 s for its first frames before NO VIDEO, and 10 s
    before a restart.

  Only total silence restarts. A restart blanks the picture, which is
  worse than slow. The emulator (a busy phone too) renders slowly at
  times. The first versions restarted on a low frame rate and blanked
  the headset view during the lens tests.
- Restart = release the stream and the view's sink, then open it again
  (as a new screen does). A stop and play of the same stream was not
  enough.
- Scenario `app-video-frozen.yaml`: the fake stops forwarding video
  (`fail video`) and the warning shows. With the video back, the warning
  goes and the picture moves.
- Not recovered: a camera stream restart (the timestamps go back,
  section 28). Each new pdraw session gets frames stamped 0 ("duplicate
  timestamp (0)") and stalls again within half a second. Only a new
  connection (app restarted) recovers, in our app and in FreeFlight. The
  warning shows, so the pilot knows the video is gone. To look at if a
  real Disco ever does it (an encoder restart): the state kept per
  connection below pdraw.

Found by the watchdog (T8.9): in the headset view, the decoder stalls
("no buffer available": the goldfish codec's 4 output buffers are all
held). New sessions don't recover while the headset view is up.
`app-lens.yaml` failed at its stereo check (it used to pass on the
frozen frame).

Cause: the headset view's GL thread blocked in eglSwapBuffers. Three
thread dumps seconds apart always showed it there, with the main thread
idle. So nothing renders and the renderer never gives frames back.

Trigger: UI dumps (uiautomator, the e2e runner's way to find buttons).
40 dumps in a row reproduce it; quick taps without dumps don't. The lens
scenario did about 100 (one per repeated tap). As far as seen, it is an
emulator (software GL) effect. A real phone only meets it with an
accessibility service walking the views: to check on the bench.

Done:
- the runner dumps once for repeated taps (`tapId(id, times)`), and
  `app-lens.yaml` passes again (twice in a row, a fresh emulator);
- in the app, after three stream restarts without a frame, the screen
  recreates itself (a new GL surface and thread), at most every 30 s.

Forcing window redraws did not unblock it. `app-unplug.yaml` still fails
about once in six (a nearly black picture after the replug), likely the
same stall.

### T8.3 Safe button grabs (done)

`ButtonSafety` (unit-tested): a button the controller's mapping uses for
a Disco action is never grabbed. A Disco action is any action but
APP_ACTION_*, alone or in a combination. The HUD says so ("B: RETURN
HOME, NOT TAKEN"). The mapping is read from
SkyController2Gamepad.getMapping(DISCO). Nothing is grabbed until it is
known, and it is checked again on every gamepad update. With the default
mapping the app takes SETTINGS, B (map) and A (recentre).
`app-hud-modes.yaml` now clears the settings first and expects 0x19. It
passed before only because an earlier scenario had left the recentre
button set to none.

### T8.4 Telemetry delay (improved)

- On the device clock, GroundSdk's callback comes 11 to 94 ms after the
  send (an altitude change sent from inside the emulator to the fake,
  `nc 10.0.2.2 4322`). The device clock is not usable against the host's
  over minutes: its offset moved from -960 to -553 ms and jumps by about
  half a second between samples.
- The rest was drawing. Every telemetry message re-rendered the whole
  HUD, and the emulator's UI frames are slow (median 26 ms, 90th
  percentile 117 ms, 99th 300 ms, software GL at 2400x1080). Renders are
  now coalesced to one per display frame (`Hud.submit`, Choreographer).
  Telemetry to screen went from a median between 381 and 589 ms to
  between 155 and 266 ms (`telemetry-latency.ts`, 10 changes). That is
  close to the video's 125 ms on the same rig.
- Found with the crash tests: the bridge sent `flying_state` every 100
  ms, and the fake resent the GPS fix with every position. Both are
  acknowledged commands, one in flight at a time per buffer. Over the
  emulated USB link they queued faster than they were acknowledged, and
  the app showed states seconds late (still FLYING long after landing).
  Now they are sent on change (and every 5 s), like the Disco. The same
  for satellites, battery and return home.

### T8.5 Headset (partly)

Head tracking stopping (headset view left or paused) now sends the
camera back to centre. The 30 minute soak and head tracking off for the
first flights are for the bench.

### Crashes in the simulator

The bridge watches for crashes once the plane has been above 10 m since
armed, outside a landing it commanded (`detectCrash`, unit-tested). Two
cases:
- an impact, near the ground (3 m): the speed falls by 6 m/s within
  0.6 s to a near stop (nose in), or the plane was sinking at 2.5 m/s or
  more and its descent stops at once;
- slid to a stop: below 1.5 m/s for 1.5 s on the ground, still flying.
  FBWB's full down stick only sinks about 1.2 m/s, so when flown gently
  into the ground, the plane slides on.

What a Disco does, as fake commands:
- its motor stops (`fail cut_out on`, the MOTOR CUT OUT alarm);
- SITL is disarmed (flying state LANDED);
- an impact at 12 m/s or more also throws the battery out
  (`drone_link lost`): LINK LOST, video cleared.

This is cleared when SITL is armed again after the disarm.
`make sim-stop` resets the fake. Options `--crash-drop`,
`--crash-link-lost`, `--no-crash`.

`make sim-crash` (test tool, `src/crash.ts`) uses SITL's second MAVLink
port (5762). It sets ArduPlane's MANUAL mode with full down elevator and
full throttle: a nose-in crash.

Checked in Gazebo with the app (USB mode):
- full down stick from circling (FBWB): slid to a stop at 1.8 m/s.
  Within 2 s the app shows LANDED and MOTOR CUT OUT;
- `make sim-crash`: impact at 14.5 m/s. LINK LOST, no stale values, the
  video cleared, and now the last GPS position with its age. Before, the
  HUD only showed it with the link up: hidden exactly when it matters,
  after a crash. Its age now counts on with no telemetry.

## 31. A traditional RC transmitter on the Disco (research, 2026-11-20)

What the Disco supports (firmware 1.7.1, static analysis, the PLF
downloaded again: SHA-256 starting f52f226d04c986b6):
- Radio drivers `usr/lib/radio-drivers/libradio-sbus.so` (Futaba S.BUS,
  on `/dev/uart-sbus`) and `libradio-sumd.so` (Graupner HoTT SUMD, on
  `/dev/uart-sumd`, with a failsafe mode), loaded by `libradio.so`. The
  board init (`etc/boxinit.standalone.chuck.rc` and `.evinrudeboard.rc`)
  links `/dev/ttyPA2` to uart-sbus and `/dev/ttyPA3` to uart-sumd. The
  firmware's manifest lists Parrot's `libradio-sbus` and `libradio-sumd`
  projects. ArduPilot's C.H.U.C.K. page documents a 3-pin R/C input on
  the C.H.U.C.K.'s left side. It takes S.BUS, DSM, SUMD and ST24 under
  ArduPilot; the Parrot firmware takes S.BUS and SUMD.
- `dragon-prog` handles the ARSDK `Rc` feature (`rc.xml`):
  - receiver state (connected, protocol, enabled);
  - `enable_receiver`, refused unless landed ("Could not set RC receiver
    state: drone is not landed");
  - channel monitoring (`monitor_channels`, `channel_value` per channel:
    action and value);
  - calibration (`start_calibration` neutral or min/max per action and
    channel type, `abort`, `reset`, `calibration_state` with required
    and calibrated actions);
  - `invert_channel`;
  - the supported actions (`channel_action_item`): roll, pitch, yaw,
    gaz, take-off/land, emergency, return home, piloting mode, take
    control. Channel types: signed or unsigned axis, monostable,
    bistable, tristate or rotary button.
- GroundSdk: no peripheral uses it, but the generated `ArsdkFeatureRc`
  exists in sdkcore. FreeFlight 5.2.7 sends `Rc.*` (its RC receiver
  screens).

Practical points (to check on the bench):
- Receivers with S.BUS output exist for most systems (FrSky, Futaba,
  RadioMaster/ELRS, TBS Crossfire). A 2.4 GHz radio next to the Disco's
  2.4 GHz Wi-Fi to the SkyController can hurt both. ArduPilot's Disco
  page warns about receiver telemetry interfering with the Wi-Fi.
  Options: an 868/915 MHz link (ELRS 900, Crossfire), or the Disco's
  Wi-Fi on 5 GHz.
- The video and telemetry still need the SkyController 2 (long range
  Wi-Fi) or the phone's own Wi-Fi to the Disco (short range). The app
  stays the screen.
- Failsafe: the receiver should send no pulses on signal loss (not hold
  or preset values), so the Disco sees the radio lost.
- The "take control" action suggests a switch that gives the RC priority
  over the SkyController. Who wins with both, and what the
  SkyController's sticks do then, is for the bench.

Plan: T8.8.

### Built (2026-11-20)

- **Fake** (`fake-sc2/src/rc.c`): the Disco's receiver as the flight
  program would present it. It is built from rc.xml and dragon-prog's
  strings, to check against a real Disco. It has:
  - receiver state and protocol;
  - channel values while monitored;
  - neutral calibration (1 s), then min/max per action. The channel must
    move fully: a centred axis both ways, a throttle across its travel,
    a switch by 60 %;
  - inversion;
  - supported actions per channel type;
  - required actions roll, pitch, gaz, take control (an assumption);
  - enabling refused in flight or before calibration.

  Control socket: `rc connect sbus|sumd`, `rc disconnect`, `rc reset`,
  `rc ch <n> <value>`, `rc sticks ...`. `disco` reports
  `rc=...,piloting=0|1`. When enabled with its take-control switch on,
  the radio's sticks fly the fake's own flight model instead of the
  controller's. Protocol test `tests/fake/disco-rc.probe`.
- Channel values are acknowledged events (rc.xml sets no buffer). The
  first version sent all 16 five times a second. It queued
  acknowledgements faster than the emulated USB link returned them, and
  the app saw the radio still on after turning it off. Now the fake
  sends the whole list when monitoring starts and every 5 s, and each
  channel as it moves. The real Disco's rate is unknown: watch for it on
  the bench.
- **SDK** patch `0005-rc-receiver-peripheral`: `RcReceiver` (GroundSdk
  peripheral), its core and the Disco's controller (`DiscoRcReceiver`).
  The controller is registered in BebopFamilyDroneController and
  published for the Disco only. Channels are updated in place: the same
  values again change nothing, so the screen stays idle.
  `scripts/sdk-sync.sh` now also removes the files patches create before
  applying them again.
- **App**: main screen > RC transmitter (`RcActivity`, logic in
  `RcSetup`, unit-tested). It shows:
  - the receiver's state;
  - the calibration steps in order: neutral with the throttle down;
    roll, pitch, throttle as an unsigned axis (a plane radio's throttle
    rests at one end), the take-control switch; then return home and
    take-off/land, optional;
  - the channels as bars;
  - inversion of each calibrated action;
  - the radio on or off (on only once calibrated, the Disco refusing it
    in flight).

  Scenario `tests/scenarios/app-rc.yaml`: the whole setup, then the
  radio flying the fake only with its take-control switch on.
- HUD: RADIO ON while the radio is enabled. Its take-control switch
  decides who flies. The switch's position isn't known without channel
  monitoring, which stays on the setup screen. RADIO LOST shows first of
  all when its receiver is gone (the Disco's own failsafe then applies).
- Still to do: the bench (wiring, failsafe, frequencies, range, which of
  the radio and the SkyController wins), and a comparison with
  FreeFlight's RC screens.

Sources: https://ardupilot.org/plane/docs/airframe-disco.html ,
https://ardupilot.org/copter/docs/common-CHUCK-overview.html ,
https://www.modelaviation.com/comment/88127 ,
https://firmware.parrot.com/Drones/090e/1.7.1/ALL/disco_update.plf

## 32. Release, and the app on a physical phone (2026-11-20)

- Release signing (T7.3): `make release-key` creates, once, a PKCS12 key
  (RSA 4096, alias discofpv, 10000 days) and its properties. They go in
  `~/.config/disco-fpv-release` (mode 700/600, outside the repository).
  Back it up: every update must be signed with it. `make release` builds
  `out/disco-fpv-<version>.apk` (release build type: no debug bridge,
  HTTPS only) with `-PreleaseSigning`, and checks it with apksigner (v2
  scheme). Parrot's EULA 2.1 and 2.2 allow distributing the app for use
  with Parrot drones, with the Parrot notice (section 16).
- Checked on the emulator in USB mode: the release APK connects and
  shows live video and the HUD in the flight and headset views. It
  passes `app-rc.yaml` and `app-video-frozen.yaml`. The other scenarios
  start with `run-as`, which a release build refuses.
- A physical phone by USB: `aoa-host` now also builds for the PC
  (`make aoa-host-linux`, static). `--phone <vid:pid>` names the phone
  (no other USB device is touched). The handshake puts it in accessory
  mode and it re-enumerates by itself. The accessory is relayed to
  fake-sc2. A phone already in accessory mode is reused. Not tried with
  a real phone.
- A physical phone over Wi-Fi: the debug bridge's address and port are
  now build parameters (`make app DEBUG_BRIDGE=<PC address>`, resValue
  in the debug build type). The default is the emulator's 10.0.2.2.
  fake-sc2's mux listens on all interfaces (port 4321) and carries the
  video.
- `docs/QUICKSTART.md`: the parts and the recipes.

## 33. Logo and app design (2026-11-20)

- Logo: the Disco's flying wing seen from behind, over an orange HUD
  horizon, on a night sky gradient, with a cyan dot for the camera. The
  master is `docs/logo/icon.svg` (108 units, the adaptive icon's grid:
  the wing stays inside the 66 unit safe zone). The app has it as an
  adaptive icon (vector background, foreground, monochrome layer for
  themed icons) plus PNGs for older launchers.
- Palette from the icon (`res/values/colors.xml`): sky #1B4566 to
  #081723, accent orange #FF8C1A for actions and section headings, cyan
  #36D1FF for values. Status dots: green (connected), amber
  (connecting), grey (none).
- `AppTheme` (`themes.xml`) is used for the main, settings and RC
  screens. The flight and headset views keep their full-screen themes.
  Styles: Title, Subtitle, Section, Card, Button.Primary (the flight
  view), Button.Secondary (outlined), SettingRow, SettingNote.
  RcActivity builds its views in code with the same styles (the 4
  argument View constructors).
- The main screen: a header with the icon, the controller and the Disco
  in cards with a status dot, a hint line for what to do next, and the
  flight view as the main action. Settings are grouped under Controller
  buttons, Headset, Map, Last position. Every text the scenarios look
  for is unchanged. The settings screen is now longer than a phone
  screen. So the e2e runner's `tap_text` scrolls down to find a row
  (only after 3 s, once the screen has settled), and `app-map.yaml`
  looks for the last fix with `scroll`.

## 34. The map screen: background, preview, download around a point (2026-11-20)

- The map settings were the most complex part of the settings screen
  (background, custom URL, offline file, downloads). They now have
  their own screen, `MapActivity`, opened from the "Map: <background>"
  row of the settings. The controller's map buttons stay in the
  settings.
- Background: chosen from a list (no more cycling through all of them).
  Only the row it needs is shown (custom URL or offline file), and it is
  asked for straight away when empty. A note says what each source is
  and whether its terms allow downloading ahead (OpenStreetMap does
  not).
- Preview (`MapPreviewView`): the chosen background's tiles through the
  same `TileLayer` as the moving map (memory, disk cache, network or the
  offline file). It is north up, dragged with a finger, with zoom
  buttons (3 to the source's maximum, 14 by default). Tiles are drawn at
  density/2 so they stay readable. It shows the 1.5 km download circle,
  its centre, the attribution and the zoom level. Centre and zoom are
  kept (`map_screen` preferences).
- The preview's centre, from three places:
  - the Disco's last GPS position (the default once there is one);
  - this phone's position, at the field before the Disco is on. The
    location permission is asked only then (`ACCESS_FINE_LOCATION`;
    coarse is also accepted, since 1.5 km covers its error). A fix under
    2 min old is reused, else one is asked from GPS (or network), 30 s
    at most;
  - coordinates typed or pasted (`Coordinates.kt`, unit tested).
    Accepted: decimal with a dot or a decimal comma, hemisphere letters
    before or after, degrees minutes seconds or decimal minutes, `geo:`
    URIs, Google Maps (`@lat,lon`, `?q=`) and OpenStreetMap
    (`mlat/mlon`, `#map=z/lat/lon`) links. A typo keeps the dialog
    open. The last coordinates are offered again.
  - or dragged anywhere.
- "Download this area": the tiles of the circle, zoom 12 to the
  source's maximum, at most 2000. Only for sources whose terms allow it
  (section 26). The status line names the point. One download at a
  time.
- Tests: `app-map-tiles.yaml` goes through the screen (background list,
  custom URL, preview with the test tile server, the three centres, two
  downloads). The phone's GPS is a test provider: `appops set
  com.android.shell android:mock_location allow`, then `cmd location
  providers add-test-provider gps` and `set-test-provider-location gps
  --location lat,lon`. `map-satellite.yaml` screenshots the preview of
  real satellite photos (Sydney, Sentinel-2). The e2e runner's
  `tap_text` scrolls down, then from the top, to find a row off screen.
  `input text` right after a dialog opens can swap letters ("htpt"), so
  the scenarios wait 1.5 s first.
- Rig lesson: an emulator left in USB mode (`check-usb`) keeps its
  aoa-host relay connected to the fake. A debug build then connects a
  second time through the bridge, and the two fight (disconnected every
  second, LINK LOST in the HUD). `scripts/emu-start.sh` now labels the
  container with its mode and restarts one left in the other mode.
- Flakes seen in the full runs for 0.1.1, all passing when rerun:
  - `app-head-tracking` once (pan -10);
  - `app-lens` once (no headset video);
  - in one bridge run, every scenario from `app-lens` on. The host's
    swap was full (8 GB) and a scanner was on a core. The emulator
    stalls, the fake reports "mux Too many ping failures" and the app
    reconnects in a loop.

  A full run wants a few GB of free memory on the PC.
- `check-usb` on 0.1.1 (swap still full): 13 of 15 passed.
  `app-hud-modes` and `app-lens` failed on headset video contrast and
  passed when rerun. The run before it stopped in `emu-usb-setup.sh`:
  `adb root` just after a reboot was dropped ("unable to connect for
  root: closed"). The script now retries it and checks it is root.

## 35. "This phone" needed a second tap; stopping a download; memory of the test rig (2026-11-21)

Reported on a real phone: the first tap on "This phone" asked for the
location permission, then the preview stayed where it was. A second tap
centred it. Cause: once granted, the app asked the GPS alone for a fix
(`getCurrentLocation`). After a cold start, indoors, that takes longer
than its 30 s. The "no position" line it then wrote sat under the
download button, off screen. By the second tap the system had a recent
network position, so the "last known" shortcut worked.

Fix (`MapActivity.locatePhone`): every enabled source is asked at once
(fused on Android 12+, network, GPS). The first answer wins and the
others are cancelled. If none answers in 30 s, the app says so. "Looking
for this phone's position…" and the failures now show in the caption
right under the preview. Scenario `app-map-phone` covers the first time:
the permission dialog, a GPS test provider that never answers, and a
network one that answers 1.5 s after the request. It failed on 0.1.1
and passes with the fix.

Stopping a download: while one runs, "Download this area" becomes "Stop
the download". `TileLayer.prefetch` returns a `Prefetch` handle. Its
`cancel()` ends the loop after the tile being fetched. The tiles already
saved stay, and the line under the button says how many ("Download
stopped: 329 of 2000 tiles kept around ..."). Leaving the screen or
changing the background also stops it. Before, the download thread went
on after the screen was closed. A finished one now ends with ": done".
The test tile server takes `/delay/<ms>` (a slow network), so
`app-map-tiles` has the time to tap Stop half way. At full speed the
2000 local tiles were done before the tap.

Rig memory: with everything stopped, the PC still had 17.7 GB used and
the 8 GB swap full. The emulator alone takes 5.4 GB (3 GB guest plus
swiftshader). The fake and the camera are tens of MB. The swap was not
programs: `/tmp` is a RAM tmpfs and held 9.7 GB of Claude Code scratch
files (decompiled APKs, firmware, other projects' leftovers). Removing
them brought the swap down to 0.76 GB. Temporary files now go to
`/var/tmp` (disk).

## 36. Split the repo in two (app / test rig)? (2026-11-21)

Question: one repo for the Android app, another for the fake Disco, fake
SkyController 2, emulator, simulator and their tests?

The two halves, by tracked lines:
- app: 6.7k;
- rig: about 37k (sim 26k, fake-sc2 6k, aoa-host 0.5k, docker images,
  tests/fake, tests/sim);
- e2e runner and scenarios: 3.7k;
- shared: Makefile, scripts, sdk.lock.xml and patches/ (the pinned
  GroundSdk fork, 1.1 GB synced).

What ties them:
- One SDK pin for both. The app builds on the fork's AARs
  (groundsdk-android patches 0001-0005), the fake on the same fork's
  arsdk-ng (patch 0001). The protocol the app speaks and the one the
  fake answers come from the same pinned arsdk-xml. Two repos would need
  the pin kept identical by hand, or the rig publishing SDK artifacts
  for the app.
- The e2e suite is the join: 15 app-* scenarios drive the app on the
  emulator against the fake (debug bridge or the emulated USB
  accessory). aoa-host, the emulator image and the tile server only
  exist for that.
- History: of the 27 commits touching either half, 11 touched both
  (alerts, camera tilt, map tiles, piloting, USB path). A feature is
  usually app plus fake plus scenario. After a split, that becomes two
  coordinated changes.

What a split would bring: a rig reusable on its own (FreeFlight, AR.Pro
or other ARSDK apps against a fake Disco and SITL), a smaller app repo
for pilots, and separate release cadences. None is needed today: one
maintainer, 24 MB of history, and the app's releases already go out as
tagged APKs.

Decision: not now. Instead, make the boundary visible inside the repo:
rig sources under one directory, its own README and Makefile include,
and the app's README for pilots only. Split later if the rig gets users
of its own. `git filter-repo --path` then extracts it with its history,
and the app consumes it as versioned Docker images in CI.

## 37. The test rig moved under rig/ (2026-11-21)

Following section 36, the rig's parts now live in one directory. The
sections above keep the paths of their time. Old to new:

| Before | Now |
|---|---|
| `fake-sc2/`, `aoa-host/`, `sim/` | `rig/fake-sc2/`, `rig/aoa-host/`, `rig/sim/` |
| `docker/{emulator,video-src,sitl,flightgear,gazebo,cesium}` | `rig/docker/...` (`docker/` keeps sdk-build and app-build) |
| `scripts/{emu-start,emu-usb-setup,fake-test,freeflight-setup,sim-frame}.sh` | `rig/scripts/...` (`scripts/` keeps sdk-sync, apk-check, release-key, gradle/) |
| `tests/fake/`, `tests/sim/` | `rig/tests/fake/`, `rig/tests/sim/` (`tests/` keeps e2e/ and scenarios/: the app against the rig) |
| `app/fakedisco` (a module of the app's Gradle build) | `rig/fakedisco`, a Gradle project of its own |
| rig targets in `Makefile` | `rig/rig.mk`, included by `Makefile`; `make help` lists both |

`rig/README.md` describes the rig. The top README is for pilots first
(installing, features), then the repository's layout.

After the move, Alchemy's dependency files still named
`/work/fake-sc2/src/...` ("No rule to make target"). The fake's build
folders (`sdk/out/olympe-linux/build/{fake-sc2,disco-probe}`,
`sdk/out/groundsdk-android/x86_64/build/fake-sc2`) had to be deleted
once. The Gazebo image rebuilt (comments changed in files it copies).

## 38. Security audit of the whole repository (2026-11-21)

Three read-only reviews: the app; the rig's C code; build, Docker,
scripts and TypeScript. The main claims were checked against the code.
Nothing high. No secrets in the tree or the history. The release build
has no debug bridge. Cleartext is refused (HTTPS only) and backups are
off. Only the launcher and the SDK's USB accessory activity are
exported. Tile cache paths are integers under the app's private files.
Preferences are private. Location is never logged.

The app (what pilots run):
- Medium: GroundSdk's Wi-Fi backend is on (SDK default
  `gsdk_wifi_enabled` true, not overridden in `groundsdk_config.xml`).
  Auto-connection is on with every model supported. So before the
  SkyController is plugged in, the app connects to any ARSDK drone
  announced on the phone's Wi-Fi (a hotspot, a rogue access point). It
  shows its video and telemetry and feeds its data to the SDK's native
  parsers. Once the controller is on USB, drones not behind it are
  dropped. Fix: Wi-Fi off, supported devices limited to the Disco and
  the SkyController 2 (the app only uses USB).
- Low: a hostile or broken tile server can crash the app in flight, the
  moving map included. There is no size cap on downloads (`TileLayer`
  readBytes) and no size check on decoding. `createBitmap` assumes
  256 px tiles. Imagery's `getPixel(... + 1)` fails on tiny images.
  OutOfMemoryError and IllegalArgumentException escape
  `catch (Exception)` on pool threads, which kills the process. The
  sticks still fly the Disco. Fix: cap the body, check bounds before
  decoding, catch Throwable in the workers.
- Low: a custom tile URL's key shows in logcat and on the map screen.
- Info: tile requests tell the tile servers where the pilot is (as any
  online map). The User-Agent carries no device id.

The rig's C code: no memory-safety bug reachable from the network.
- Medium: the fake's mux port 4321 listens on all interfaces
  (`fake_sc2.c` INADDR_ANY), and a new connection replaces the session.
  Anyone on the LAN can take over or keep breaking a test session. They
  also reach Parrot's mux/ARSDK parsers in a container that mounts the
  repository read-write. Only the Wi-Fi debug bridge needs the LAN. Fix:
  127.0.0.1 by default, an option for the Wi-Fi case.
- Low: `aoa-host-linux` is run with sudo (QUICKSTART) where a udev rule
  would do. It accepts any device in accessory mode, not only `--phone`.
  It has a 1 to 2 byte read past its descriptor buffer (`i + 2 <= n`
  then `buf[i + 3]`).

Build and tooling:
- Medium (not tested live): FlightGear's property server (`--telnet`,
  5401) and SITL's MAVLink TCP ports run with host networking. They are
  likely on all interfaces while `make sim` runs. FlightGear's can run
  Nasal.
- Low:
  - the e2e tile server listens on 0.0.0.0 (127.0.0.1 is enough);
  - `release-key.sh` puts the keystore password on keytool's command
    line (visible in `ps` while it runs);
  - the `repo` launcher, Gradle, Android command line tools, VirtualGL
    and textures are downloaded without a checksum;
  - base images are pinned by tag, not digest;
  - passwordless sudo in the SDK build image;
  - the sim bridge uses `npm install`, not `npm ci`.

Fixes (same day):
- Wi-Fi drones (`ConnectionGuard`): flying on the Disco's own Wi-Fi had
  to stay easy (short range, or with an RC transmitter), so Wi-Fi stays
  on. GroundSdk's auto-connection now runs only while a SkyController is
  visible (`gsdk_auto_connection_at_startup` false, started and stopped
  by the guard). Without one, a Disco on the phone's Wi-Fi is offered on
  the main screen ("Connect to DISCO-xxxxxx"). One tap connects it and
  keeps its uid (`trusted_drones` preferences). From then on it connects
  by itself, also when back in range. Any other drone seen on Wi-Fi is
  listed, never connected (disconnected if it was). Settings > Wi-Fi
  forgets them. `gsdk_supported_devices`: DISCO, SKY_CONTROLLER_2,
  SKY_CONTROLLER_2P. Scenario `wifi-disco` (`make wifi-disco`: the fake
  Disco inside the emulator on its Wi-Fi, announced over mDNS, as for
  FreeFlight; then `E2E_CTRL_PORT=4422`).
- Tiles: at most 2 MB read (`readAtMost`; `readNBytes` is Android 13+).
  Dimensions are read before decoding (64 to 1024 px square, scaled to
  256). Every worker is wrapped in `catch (Throwable)`. The test tile
  server's `/mode/huge` (8192 x 8192, decodes to 256 MB) and
  `/mode/junk` are used in `app-map-tiles`: 33 tiles refused in the log,
  and the app stays up.
- A custom URL's query values are shown and logged as `…`
  (`TileMath.redact`, unit test). The edit dialog keeps the full URL.
- fake-sc2: `--mux-bind`, default 127.0.0.1 (the emulator reaches it at
  10.0.2.2, its view of the host's loopback). The Wi-Fi recipe in
  QUICKSTART passes `FAKE_ARGS="--mux-bind 0.0.0.0"`. The test tile
  server is on 127.0.0.1 too.
- Simulator: measured with `ss` while `make sim` ran. These were on
  0.0.0.0: FlightGear's property server (TCP 5401), SITL's MAVLink (TCP
  5760, 5762, 5763) and simulated RC input (UDP 5501), Gazebo's camera
  input (UDP 5600). FlightGear ignores the host in `--props=socket,...`.
  SITL has no option (its code binds INADDR_ANY). So
  `rig/docker/loopback-bind` is an LD_PRELOAD `bind()` wrapper in the
  three images. It turns 0.0.0.0 and :: into loopback, except the ports
  in `LOOPBACK_BIND_KEEP` (Gazebo's multicast discovery 10317, 10318).
  Left: ephemeral ports opened without a bind (SITL's JSON link to
  Gazebo), which an attacker would have to guess. Both engines fly
  (`sim-flight`).
- Not done: aoa-host's sudo and device matching, the 1 to 2 byte read
  in its descriptor parsing, keytool's password on the command line,
  checksums and digests for downloads and base images, sudo in the SDK
  image.

## 39. The disco-rc probe flake (2026-11-21)

`make check` failed once on `disco-rc` ("no 'Calibration_state |
Calibration_type=NONE' within 5000 ms", the pitch calibration), then
passed alone. It was a race in the script, not the fake. The probe sends
`Rc.Start_calibration MIN_MAX PITCH` over the ARSDK link, then moves the
radio's channel through the control socket right away. The control
socket is a direct, synchronous path. The command goes through mux,
ARSDK framing and the fake's event loop. Under load the moves arrive
first, while the fake is not calibrating yet (`calibration_watch` only
runs during a min/max calibration). The travel is never seen and the
calibration never ends. The roll step already waited for "calibration
started"; pitch, gaz and take-control did not. They now wait for
`Calibration_state | Calibration_type=MIN_MAX | Channel_action=<action>`
before moving. No other probe sends a command and then drives the
control socket without waiting for its answer.

Measured with every core busy (one shell loop per core): the old script
failed 1 of 20 runs (at the gaz step, the same race). The fixed one
passed 70 of 70.

## 40. What pilots say FreeFlight lacks, and the next tasks (2026-11-21)

Web search (reviews, parrotpilots, ArduPilot forum). Little is written
about the Disco's app itself. Most posts are from 2016 to 2019, plus a
2023 to 2024 parrotpilots thread. What comes up:

- Availability: the Play Store calls FreeFlight Pro "not compatible" on
  recent phones (sideload 5.2.7 or copy it from an old phone). A
  pre-owned Disco "won't set up". Parrot stopped the account servers, so
  flight history and flight counts are gone (workarounds: email the
  flight JSON, ask parrot.com for the data, Airdata).
- Paid features: Flight Plan was a 20 dollar purchase tied to the Parrot
  account; vouchers from the Adventure pack could not be redeemed.
- Logs: pilots want the log files (telemetry overlays on videos). The
  app display and the log disagreed on altitude (150 m shown, 160 m
  logged).
- Limits: the 150 m altitude cap is in the firmware, not the app, so it
  cannot be lifted from an app. Pilots wish for a user set return-home
  altitude.
- Controller: the SkyController sometimes needs an app restart to
  connect (Digital Trends).
- Media: file transfer to the phone refused for "not enough storage"
  despite free space.
- Range and link: short range is the main complaint of those who moved
  to ArduPilot. One wants more radio power (set by the country, which we
  will not override).
- Modes: no autonomous camera modes; with a third party RC, no loiter.
- Reviews: landing needs a big area. The reviewer lost sight at 450 m
  and used Return Home.

What the SDK offers the Disco (BebopFamilyDroneController): Geofence,
ReturnHome, BebopFlightPlanPilotingItf, BebopMediaStore,
RemovableUserStorage, FlightMeter, WifiAccessPoint, DiscoFlightTuning
(circling direction and altitude), Beeper. Correction (same day): the
Bebop family controller also has BebopFlightDataDownloader (PUD files
from `/internal_000/Disco/academy/`), FtpFlightLogDownloader and the FTP
firmware updater. All go through FTP, which the fake lacks (T9.5).

Plan proposed to the user (see the reply of 2026-11-21):
- settings for the Disco (geofence, return home, circling);
- a flight log recorded on the phone, with GPX/KML/CSV export;
- recording and the media in the Disco's internal storage;
- link quality and wind estimate on the HUD;
- a free flight plan editor;
- then firmware updates from a local file, and F-Droid.

## 41. Disco settings, Wi-Fi power, flight log (2026-11-21)

### Wi-Fi transmit power (firmware 1.7.1, static analysis)

The Disco has no transmit power command. Its Broadcom radio (bcm43526,
`wl.ko`) takes its power limits from the regulatory domain of its country
code, plus indoor/outdoor rules:

- `usr/share/netmon/country_regul.yaml`: per country group, the allowed
  channels and environments. All allow 2.4 GHz channels 1 to 11. On
  5 GHz:
  - Europe and Japan allow 36-48, indoor only.
  - The US, Brazil and Mexico allow all of 36-48 and 149-161 outdoor.
  - Australia and others allow 149-161.

  The app's `WifiCountries` holds the table. `autolock` is set for CA,
  IL, US: those factory countries (`/factory/country_setting.txt`)
  refuse a manual country.
- `usr/bin/bcm_sel_country`, `bcm_wifid`: "set country", "autocountry
  detection failed => default US", "We have to put broadcom down and
  change band before setting country". So a change restarts the radio.
- `usr/share/netmon/device_perf.yaml`: per board, a per-channel tx_power
  table. The Bebop boards have 20 dBm on 2.4 GHz and 16 dBm on 5 GHz.
  The SkyController goes up to 28 dBm on 2.4 GHz. Used by netmon, not a
  setting.
- `dragon-prog` decodes `Common.Settings.Country`, `AutoCountry` and
  `Common.WifiSettings.OutdoorSetting`, not the `wifi` feature GroundSdk's
  WifiAccessPoint uses (Anafi). SDK patch 0006 adds a WifiRegulation
  peripheral for them.

So "more power" means a country whose rules allow more, and the outdoor
rules. FCC countries allow the most on 2.4 GHz. The user asked for the
setting and takes responsibility for matching their regulation. The app
says so next to it, and only allows it on the ground. Not known: whether
the SkyController 2 follows the Disco's country. It has its own
`bcm_autocountry` and a `SkyController.WifiState.WifiCountryChanged`
event. Bench check: RSSI at a fixed distance before and after.

### GroundSdk offline settings turned off

GroundSdk stored the settings per drone model and sent them back at each
connection (`gsdk_offline_settings_mode` MODEL). So the app undid a reset
done elsewhere. Now OFF: the Disco is the reference.

### Flight log

`FlightRecorder` has its own GroundSdk session and a HudBinder, and the
main screen owns it. It writes a CSV per flight in the app's files:

- from the first flying state that is not LANDED until 3 s landed,
- 2 samples a second,
- flushed each line.

A link loss keeps the flight open. The Flights screen exports through the
system file picker (no FileProvider): GPX (height above take-off as
elevation), KML (relative to the ground) or CSV.

### FTP through the controller, media (T9.5, T9.6)

- GroundSdk's FTP is a Java commons-net fork. It asks the controller's
  mux for a TCP proxy to host "drone" on 21 (media), 61 (flight plan),
  51 (update) and on each PASV data port.
- fake-sc2 now registers "drone" with `mux_add_host` at 127.0.0.2 (host
  byte order: libmux converts). `rig/disco-ftp` listens there. It is
  TypeScript and runs as root in its container to bind 21. Files are
  given back to the rig user.
- Its PASV replies give 192.168.42.1, like a Disco. commons-net's NAT
  workaround then uses the control connection's peer, which is the
  phone's local proxy. With 127.0.0.2 the phone connected to itself and
  hung.
- Trees: `out/disco-fs/data` (the Disco's /data/ftp: internal_000/Disco/
  media, thumb, academy, internal_000/gps_data where GroundSdk uploads GPS
  ephemeris), `update`, `flightplan`.
- SDK patch 0007: the Bebop media store served its connection-time
  listing forever and never told the watched lists about changes; it now
  drops the cache and notifies when the Disco's media counts change and
  after a deletion.
- Media names: `Disco_<date>T<time>+0000_<run id>.<ext>`; FTP listings
  date to the minute, so the app sorts by date then name.
- Downloads: GroundSdk's "platform media store" writes into DCIM
  directly, and scoped storage refuses that. On Android 10+ the app
  downloads into its own folder and copies each file into MediaStore
  (DCIM/Disco FPV). A download in progress cannot be cut mid-file,
  because the Bebop backend has no cancel. Stop ends it after the
  current file.
- The Bebop flight data downloader (PUD) uses HTTP, and the Disco does
  not serve it. Our phone-side flight log stays the record.

### Wind and the way home (T9.7)

`FlightEstimator` is pure and unit-tested.

- Wind = GPS ground velocity minus the airspeed along the heading,
  smoothed over about 20 s. Only in flight, with a pitot airspeed over
  3 m/s.
- Time home = distance / (cruise airspeed + the wind along the way
  home), at least 3 m/s. The cruise airspeed is smoothed from the
  measured one, 12 m/s at first.
- Battery drain = percent lost per second over the last 3 minutes of
  this flight. It needs a minute and a 1 % drop.
- Battery for home = drain x (time home + 60 s to circle down and land).
  The HUD warns "BATTERY: GO HOME" within 10 % of it.

Classic HUD: WIND and HOME lines. The headset keeps only HOME (and
LINK), to stay readable. Bench and flight to check: the drain at cruise
versus climbing, and the pitot's airspeed against the GPS on a calm day.

### Not losing the Disco: wind and battery warnings (2026-12-13)

The 2000 m distance limit is Parrot's default (`default-dragon.conf`), not
set by the app. In calm air 2 km home takes about 3 minutes at 12 m/s.
A headwind changes that: 6 m/s doubles it, 9 m/s makes it about 11
minutes, 12 m/s or more and the Disco cannot get back. The Disco's own
return at 10 % battery does not look at the wind or the distance.

Added to the estimate:
- spare battery = battery left minus what home needs, on the HOME line:
  "HOME 3 min, needs 14 %, spare 18 %";
- BATTERY: GO HOME within 10 % of what home needs, BATTERY: TOO LOW TO GET
  HOME under it;
- STRONG WIND when the wind reaches half the cruise airspeed (not repeated
  when the Disco sends its own STRONG_WIND alarm);
- WIND: CANNOT GET HOME when the headwind leaves less than 3 m/s over the
  ground on the way home, beyond 150 m from home.

These warnings come right after RETURN HOME in the list. The phone
vibrates and beeps (alarm volume) when one appears, then every 20 s while
one stays (`WarningAlarm`). Settings, Way home: the warnings and the
vibration and beep can each be turned off. The Wefly Finder 2 tracker
needs nothing from the app.

### The map, a square over any HUD mode

The map is no longer a HUD mode: the modes are classic, minimal and
fighter. The map button shows the moving map in a small square at the
bottom right (42 % of the HUD area's height), over the current mode, in
the flight view and in the headset. The ring's size is in its top left
corner, the heading in its top right, the distance home in its bottom
left. With the GPS lost it shows a cross on the last fix, and the HUD's
LAST FIX line gives the coordinates. A saved MAP mode reads as classic.

### Two Discos with one name on the main screen

The phone keeps every Disco it has seen (GroundSdk's device store). On
the real phone the main screen showed DISCO-007377 twice, so GroundSdk
holds two entries with that name and different uids. Why is not known
yet: the main screen logs each Disco's uid (`Main` tag, "drones: ..."),
so an exported diagnosis log will tell. When two known Discos share a
name, each line now ends with the end of its serial
(`DISCO-007377 (serial ...A8569F)`), and a long press on the drone card
lists the Discos that are not connected: a tap forgets one
(`GroundSdk.forgetDrone`). `DeviceLabels` is unit-tested.

### The simulator flies over a real place: Maisonnay (2026-12-13)

The Gazebo world is now the plain around the TDF radio mast of Maisonnay
(Deux-Sevres, France): flat open fields, villages, woods and a 330 m
guyed mast, close to the "countryside town with an antenna" scene.

- Data: an OpenStreetMap extract of a 7 km square, from the Overpass API
  (`rig/sim/bridge/src/osm-fetch.ts`, committed as
  `rig/sim/gazebo/osm/maisonnay.json`, 780 kB, ODbL with attribution in
  `NOTICE` and the folder's README). Buildings under 40 m² are left out
  of the file. The public Overpass servers are often busy: the script
  tries three and waits between rounds.
- Origin: an open field 800 m north-west of the mast (46.19976,
  -0.05614), ground at 161 m (IGN RGE ALTI). `SIM_HOME` follows the
  engine: Gazebo starts there, FlightGear stays at Honolulu (its bundled
  scenery). A farm track crosses 97 m south of the origin, so the mown
  strip runs from 60 m south to 320 m north.
- Ground: OSM woods, meadows, villages and ponds as textured layers,
  roads and tracks as quads along their lines, crop fields in a turned
  grid on the open farmland (OSM has the roads, not the field edges).
  OSM polygons can be concave, so layers are cut by ear clipping.
- Buildings: the area has 2023. Only the main ones are kept: 41 within
  1 km of the field and of 100 m² or more get the old Fuel houses, the
  model and size (100 to 200 %) closest to the real footprint, turned
  along its longest wall. The houses' real sizes at scale 1, from their
  node transforms: House 1 11.0 by 8.6 m, House 2 8.5 by 6.5 m, House 3
  8.8 by 5.8 m. Long or big buildings near the field and those of
  300 m² or more up to 3.5 km become 230 plain blocks in one walls mesh
  and one roofs mesh.
- The mast: 330 m, eleven red and white sections, three levels of guy
  wires (visuals only).
- Trees: along wood edges and OSM hedges within 1.5 km: 204.

Cost: the blocks first had collision, as one mesh over the whole area
and then as one box each in the ground's link. Both halved the
real-time factor: Gazebo tests them at every 1 ms step. They have no
collision now. With 439 trees the world cost 3.44 CPU seconds per
simulated second against 3.04 for the old world, measured back to back
with the emulator using 6.5 cores. With 204 trees it costs 2.75. Under
that load neither world kept up (real-time factor 0.2 to 0.5) and the
hand launch failed in both: the Disco slid along the strip. The
`app-camera-tilt` scenario leaves the fake's camera at 80 degrees up,
and the bridge keeps sending it: the Gazebo camera then sees only sky.

### The emulator slowed the simulator: Android now draws on the GPU (2026-12-14)

Gazebo runs ArduPilot in lock step: each 1 ms physics step waits for
ArduPilot's answer, so any lack of CPU shows as a real-time factor
below 1. Tests over 100 s of the auto take-off, real-time factor:

- Maisonnay world, emulator showing the sim video with SwiftShader: 0.56.
- Same, Gazebo camera at 1 frame per second: 0.34. The camera is not the cause.
- Old world (last commit), same load: 0.34. The world is not the cause.
- Maisonnay world, emulator paused: 0.94 (0.9 to 1.05). The take-off
  worked: climb to 50 m, then circling.

The emulator took 6 cores as soon as the app showed the video: its
SwiftShader GPU draws the 2400x1080 screen on the CPU, 30 times a second.
The fix is the host GPU. `-gpu host` alone wants an X display with
OpenGL ("Failed to open display"). VirtualGL over Xvfb got further but
the emulator found no GLES 2 config. What works: `-gpu host -feature
GuestAngle,VulkanNativeSwapchain`, where Android's OpenGL ES runs on
ANGLE over the host's Vulkan, with no X display. The image needed
Ubuntu 24.04: its Mesa 23.2 on 22.04 predates Lunar Lake, and Vulkan
found no driver. With `mesa-vulkan-drivers` and `/dev/dri` passed in,
SurfaceFlinger reports "ANGLE (Intel, Vulkan 1.3.0 (Intel(R) Graphics
(LNL)))". The emulator then uses 1.2 cores with the video on screen and
the simulator runs at a real-time factor of about 1.0 (0.63 to 1.73,
mean 0.93 with the first sample taken before the start). Boot: 38 s.
`rig/scripts/emu-start.sh` picks the GPU when `/dev/dri/renderD128`
exists; `EMU_GPU=swiftshader_indirect` forces software rendering.

### Flight plans (T9.8)

- The app writes the plan with GroundSdk's MavlinkFiles ("QGC WPL 120").
  The plan is: take-off, then NAV_WAYPOINT items with the height above
  take-off and a 30 m acceptance radius, then RTL or LAND, or nothing to
  circle at the last point. BebopFlightPlanPilotingItf uploads it as
  `flightPlan.mavlink` on FTP port 61 and sends
  `Mavlink.Start("flightPlan.mavlink")`. Pause is `Mavlink.Pause`: the
  Disco circles. GroundSdk has no stop for this drone, so a new start
  plays the plan from the beginning.
- The fake reads the file from `out/disco-fs/flightplan` and takes off
  if landed. It flies each waypoint: it banks towards it and climbs or
  descends to its height. It sends `MissionItemExecuted` for each item,
  then returns home, lands, or circles. Landing (ctrl `flying_state
  landed`) ends a plan.
- Checks in the app before the start: the Disco's maximum altitude and
  distance (when the distance limit is on), waypoints below 30 m. The
  real Disco may also refuse with WAYPOINT_BEYOND_GEOFENCE.
- Test gotcha: the e2e runner's scrolling searches swipe over the screen
  and drag the map; the scenario taps the map before any scrolling step.
- Planning without a Disco: the plan screen and the Map screen share one
  centre (`MapCentre`, kept in the `map_screen` preferences). They have
  the same ways to set it: the Disco's last position, this phone
  (location permission), typed or pasted coordinates. A plan opens on,
  in this order:
  1. its first waypoint;
  2. a connected Disco's live fix, until the pilot places the map. A
     live fix isn't saved, so typed coordinates for another field
     survive;
  3. the shared centre;
  4. the last fix.

  The coordinates dialog selects the last coordinates it offers, so
  typing replaces them. Scenario: `app-plan-no-disco`.
- Not done: the SITL path, where the bridge would turn the plan into an
  ArduPilot mission. To check on the bench: that the Disco accepts the
  take-off item. FreeFlight's plans start with one.

### Firmware updates (T9.9)

- Parrot's server still serves three Disco files (2026-11-21):
  `firmware.parrot.com/Drones/090e/<v>/ALL/disco_update.plf`, 1.7.1
  (SHA-256 f52f226d04c986b69e4962247d09b95ac634116a5eae7d183523ce9e7f70a056),
  1.7.0 (1c06c211db7b3bd3b5a77cf6884cceb786f61a101351524010a479a850912e59),
  1.4.1 (adf14b7085e3f208443e87f3d4dcd6bf31b126220e92f0cbf3dded6fcf5ff0bf);
  1.4.0 to 1.6.3 answer 403. PLF header: "PLF!", then the version as
  three little-endian ints at 0x24, 0x28, 0x2c.
- The app accepts only those three files (`FirmwareFiles`: SHA-256 and
  the header must agree). It registers the file with GroundSdk's
  firmware store (SDK patch 0008, `FirmwareManager.importLocalFirmware`).
  The Updater then uploads it with arsdk-ng's C FTP client to port 51
  (`disco_update.plf.tmp`, renamed `disco_update.plf`). The Disco
  installs it and restarts. The updater refuses unless landed with 40 %
  battery. The app can also ask Parrot's server: it lists versions and
  needs no personal data.
- Fake: `firmware <v>` sets the version. A `disco_update.plf` in
  `out/disco-fs/update` is read (PLF header) and consumed, and the Disco
  restarts with that version. The FTP server answers USER with 230, as
  busybox ftpd does: arsdk-ng's C client fails on 331.
- `make firmware-sample` fetches 1.7.1 into out/firmware (checked) for
  app-firmware.yaml; the e2e runner has a `push` step.
- GroundSdk collectors for Parrot's cloud (crash reports, black box,
  flight data, flight logs, GUTMA) are off. Nothing is uploaded without a
  Parrot account, but they downloaded from the Disco and filled the
  phone.

### Publishing beyond GitHub (T9.10)

- F-Droid's main repository: not possible as is. It builds from source
  and rejects non-free dependencies and usage restrictions:
  - Parrot's Ground SDK EULA limits use to Parrot drones (2.1).
  - GroundSdk uses Google Play Services location (SystemLocationCore).
    It falls back to Android's LocationManager when Play Services is
    missing, but the classes must be there.
- IzzyOnDroid is the realistic target. It is a third-party F-Droid
  repository built from the GitHub release APKs, and it flags non-free
  dependencies. The repository now has `fastlane/metadata/android/en-US`,
  which IzzyOnDroid and F-Droid both read: title, short and full
  description, changelog 4, icon.
  Screenshots are still to add. Submitting is an external request: left
  to the user.
- Firebase Crashlytics was an arsdkengine dependency that nothing calls.
  It is removed from the app, since store scanners count it as a
  tracker.
- To go further: an SDK patch replacing Play Services location with
  LocationManager would remove the last Google dependency.

### Regression run findings (2026-11-21)

- A HUD line that changes faster than about twice a second keeps the
  screen from ever being idle. Examples: the wind direction of a
  near-zero vector, a seconds counter next to LAST FIX's. UIAutomator
  dumps then time out, and accessibility services would be flooded. Now
  the wind below 1 m/s reads "calm", and the recording time shows whole
  minutes.
- The emulator itself stalled once under load (system_server watchdog).
  The scenarios that failed then passed alone.
- The fake's `flying_state` control now goes through the Disco's landing
  logic (auto-record stops on landing), so a scenario no longer inherits a
  recording from the previous one.
- The flight recorder sampled on telemetry updates (at most every
  500 ms). When two updates arrived together, the second was lost: an
  80 m altitude was never recorded. It now samples the latest state on a
  500 ms timer.
- Test harness:
  - A failed step left the system file picker over all later scenarios.
    The runner now closes it on restart, and the firmware picker opens
    in Downloads.
  - Android 15 keeps a landscape lock after the landscape-only flight
    screens. The runner restores the scenario's rotation on restart and
    after `back`, with `cmd window user-rotation`.
  - `wm size` gives the portrait size in landscape, so scroll swipes
    were off screen. The runner reads the current size.
- Final full run: unit tests, FTP tests and the 6 protocol probes pass.
  20 of 21 app scenarios pass. app-lens failed once at a lens panel
  reading and passed twice alone (a known load flake, TASKS.md T8).

### Release 0.2.0 (2026-11-21)

Built with `make release` (same signing certificate as 0.1.x, SHA-256
1ef591703516315a4083909cae2328cfe1b3ab0140dfd2f29700658bf28c7d0c).
Checked on the emulator through the emulated USB accessory, since the
release has no debug bridge. Connect, Disco settings, flight HUD, flight
plan, flights, media and wind pass, with no crash. The scenarios'
`run-as` cleanups need a debuggable build, so the release was checked
from fresh installs instead.

The firmware upload did not finish there. The emulated USB link moves
about 60 KB/s. The fake controller's ARSDK keep-alive (1 s pings, 3
misses) dropped the link after 1 MiB of the 41 MB file. Over the TCP
debug link the same scenario passes. To check on the bench: a firmware
update through the real SkyController 2 (USB 2.0).

## 42. Several flight plans, and QGroundControl as the planner? (2026-11-21)

Question: let pilots keep several plans, warn or refuse when a plan
starts far from the Disco, and maybe use QGroundControl (QGC) as the
planning app instead of our editor.

### What the Disco firmware accepts (1.7.1, static analysis)

- `dragon-prog` reads `flightplans/flightPlan.mavlink` ("QGC WPL 120",
  tab-separated) with libARMavlink. Commands named in it:
  NAV_WAYPOINT, NAV_TAKEOFF, NAV_LAND, NAV_RETURN_TO_LAUNCH, NAV_DELAY,
  DO_CHANGE_SPEED, DO_SET_ROI, IMAGE_START/STOP_CAPTURE,
  VIDEO_START_CAPTURE (and stop), PANORAMA_CREATE, and Parrot's
  SET_VIEW_MODE (50000), SET_STILL_CAPTURE_MODE (50001),
  SET_PHOTO_SENSORS (50002, `usr/share/mavlink/parrot.xml`). No loiter,
  no DO_JUMP in a file.
- Limits: "waypoints count (%d) reaching limit (%d)". The value isn't a
  string: to find on the bench or in the code. Also "FLIGHTPLAN OUT OF
  WA" and "Check whether waypoints are in working area": the Disco
  refuses waypoints outside its flying zone (geofence).
- It also has a MAVLink ground station link of its own: mission upload
  MISSION_COUNT/ITEM/ACK, COMMAND_LONG for RTL, land, take-off,
  MISSION_START, params, broadcast on 192.168.42.255. This works over
  Wi-Fi only. The SkyController 2's USB link carries ARSDK and no IP
  proxy (section on the controller's mux). So QGC can't reach it through
  the controller, and a phone on the Disco's Wi-Fi has no controller
  range.

### QGroundControl as the planner

- Plans offline (choose firmware and vehicle type first), fixed wing:
  take-off, waypoints, land, survey, corridor scan; offline tile sets.
  Android: APK from qgroundcontrol.com (Android 9+), not on Google Play
  for current versions; dual Apache 2.0 / GPLv3.
- Its file is `.plan` JSON: `mission.items` of SimpleItem (command,
  frame, params[7] = param1..4, lat, lon, alt, autoContinue) and
  ComplexItem. A survey or corridor scan saves its generated items in
  `TransectStyleComplexItem.Items` (QGC's `_save`), and its loader
  requires them. So an importer needs no survey code.
  `plannedHomePosition` gives where it was planned. QGC also loads "QGC
  WPL 110/120" text but only saves `.plan` (and KML).
- On Android QGC keeps plans in its own storage. Other apps can't read
  them on Android 11+, and QGC has no share action. The working path:
  1. QGC on a computer, or a QGC that saves where the user can reach;
  2. the `.plan` file copied to the phone (Downloads, cloud, mail);
  3. the file opened in our app through Android's file picker.
- Upload stays ours in every case: only our app talks to the Disco
  through the controller (FTP port 61, `Mavlink.Start`).

### Verdict

QGC can't replace our flight plan screen, because it can't upload
through the SkyController 2. But it is a good editor for complex plans:
surveys, many waypoints, terrain. Recommended:
1. A plan library in the app: named plans, save, save as, open, rename,
   duplicate, delete; each with its planned start area.
2. Import `.plan` (QGC, surveys included) and `.waypoints` / QGC WPL;
   export `.plan` so a plan drawn on the phone can be refined in QGC.
   Import keeps the commands the Disco knows, refuses AMSL or terrain
   altitudes it can't convert safely, and lists what it dropped.
3. Distance check before the upload, from the Disco's position (or
   home) to the first waypoint and to the farthest one. A warning past
   a few hundred metres. A refusal past the flying zone's maximum
   distance or beyond the Disco's range (about 2 km): the Disco would
   refuse anyway (out of its working area).

### Done (2026-11-21)

- Plan library (`PlanLibrary`): one QGC `.plan` file per plan in
  `files/plans`. The open one is kept in the `flight_plans` preferences.
  Actions: Open, New, and from the plan's name Rename, Duplicate,
  Export, Delete. The plan from the old `flight_plan` preferences
  becomes "Plan 1".
- `PlanFiles` writes `.plan` (fixed wing, ArduPilot firmware type,
  relative heights), so an exported plan opens in QGC. It reads back
  what it wrote. QGC import was built (surveys through their saved
  `Items`, loiters, camera triggers, sea-level heights), then removed at
  the user's request: QGC plans are too different from what the Disco
  plays to be worth converting.
- Waypoint actions (the Disco firmware's steps):
  - ground speed from here (DO_CHANGE_SPEED, type 1 as Parrot
    documents);
  - circling n seconds (NAV_DELAY);
  - video start/stop;
  - photos every n seconds (IMAGE_START_CAPTURE in Parrot's layout: P1
    interval, P2 count 0, P3 format 12);
  - photos stop.

  The app writes the Disco's file itself, in the same format as
  GroundSdk's MavlinkFiles, unit-tested. "If the link is lost: return
  home / go on with the plan" (FlightPlanSettings ReturnHomeOnDisconnect
  through GroundSdk).
- Start check: refused without a Disco position. Refused when a
  waypoint is more than 2 km from the Disco (a plan for another field)
  or beyond the flying zone's distance. Asks first when the first
  waypoint is over 500 m away.
- Not offered:
  - panoramas (hovering);
  - regions of interest and view modes (the Disco's camera looks ahead);
  - Sequoia photo sensors;
  - distance-based photos. The firmware's parrot.xml says
    SET_STILL_CAPTURE_MODE takes centimetres, while Parrot's docs and
    GroundSdk say metres: unsafe until checked.
- Fake: plays speed (airspeed in `state`), circling for NAV_DELAY, photos
  every n s, video start/stop; `DISCO_MISSION_MAX` 200.
- Bench checks: the Disco's own waypoint limit, that DO_CHANGE_SPEED type
  1 is taken (and its range), NAV_DELAY circling on the Disco, photos
  during a plan, link-loss setting.
- App fix found by the test: before the pilot placed the map, it
  followed the flying Disco and rewrote the caption on every GPS update.
  Now it centres on the Disco once.

### Release 0.3.0 (2026-11-22), and the bench list

Built with `make release` (same signing certificate, SHA-256
1ef591703516315a4083909cae2328cfe1b3ab0140dfd2f29700658bf28c7d0c),
versionCode 5. Smoke test of the release on the emulator (no debug
bridge, so no Disco): `app-plan-no-disco` without its `run-as` cleanups,
then the plan menu (Rename, Duplicate, Export). It passes.

`docs/BENCH.md` gathers what only the real hardware can tell:

- section 29's checklist;
- the open bench points of T8.3, T8.5, T8.8, T9.1, T9.2, T9.6;
- the flight plan steps: whether the Disco takes the file with speed,
  circling and photos, its waypoint limit, the link-loss setting.


Since section 29 the app does send flight commands: a plan start takes
off, and the Disco settings, Wi-Fi and RC screens write to the Disco.

Sources: QGC plan file format
(https://docs.qgroundcontrol.com/master/en/qgc-dev-guide/file_formats/plan.html),
QGC Plan view
(https://docs.qgroundcontrol.com/master/en/qgc-user-guide/plan_view/plan_view.html),
QGC download page
(https://docs.qgroundcontrol.com/master/en/qgc-user-guide/getting_started/download_and_install.html),
QGC source `TransectStyleComplexItem.cc` and `MissionController.cc`
(https://github.com/mavlink/qgroundcontrol), Parrot MAVLink flight plan
format (https://developer.parrot.com/docs/mavlink-flightplan/overview.html),
qgc-mavlink-converter (https://github.com/mgr098/qgc-mavlink-converter,
MIT, ANAFI oriented), PX4 forum on QGC Android files
(https://discuss.px4.io/t/qgroundcontrol-android-file-sharing/9741).

## 43. A real SkyController 2 flying the simulator (2026-12-12)

Question (user): plug the real controller into the phone and fly the
simulator running on the PC. Not possible before: the controller only
talks to a Disco over Wi-Fi, and the fake played controller and Disco
together, behind the PC. The plan of section 14 ("with the real
SkyController 2") is now built.

### How the controller finds its Disco (firmware 1.0.9 and 1.7.1)

- Controller: `wifid --mode STA --ip 192.168.42.3` (`etc/boxinit.d/
  50-wifi.rc`), so it sets its own address. `mppd`'s drone manager keeps
  `known_drones` (serial, SSID, security, key). It picks a known drone by
  its serial in the Wi-Fi scan results ("no known drone found in scan
  results", "drone selected: serial=..., ssid=..."). It connects to its
  SSID, then to `192.168.42.1:44444` (the ARSDK handshake, section 8). A
  new drone is joined only on the app's `DroneManager.Connect`. Our app
  doesn't send it; FreeFlight's drone list does.
- The serial comes from the beacon. The Disco's `sbin/broadcom_setup.sh`
  adds a Parrot element, `bcmwl add_ie 3 <len> 90:03:B7 <data>`. The data
  is the model id `090e`, the serial number in ASCII
  (`/factory/serial.txt`), then a 0 byte.
- The SSID is the product name: by default `DISCO-` and the serial's
  last 6 characters (`etc/init.d/rcS_product_name`).
- The Disco's access point is open by default (`netmon_config.yaml`:
  security NONE), 20 MHz, 802.11ac off. Its MAC address is `A0:14:3D`
  and 3 bytes from the serial, unless the factory set one.
- The controller's `wifid` reads that element from scan results
  (`netmon_scan_get_oui_data`, `bcm_scan: OUI ...`).

### Built

- `rig/docker/wifi-ap` (hostapd, dnsmasq, iw):
  - `scan` lists the Parrot devices in range from that element. It
    prints the first Disco's SSID, serial, BSSID and security.
  - `ap` runs the Disco's access point with them: SSID, BSSID, the same
    element (`vendor_elements=dd..9003b7090e
    <serial>00`), 192.168.42.1, DHCP from .10. The controller doesn't
    use DHCP, but it does no harm.
- `rig/scripts/real-sc2-wifi.sh`, `make disco-scan`, `make real-sc2`,
  `make real-sc2-stop` (also in `make stop`).
- fake-sc2 options:
  - `--name`;
  - `--serial`, reported as ProductSerialHigh (the first 6 characters)
    and Low;
  - `--video-bind`: the camera input on 127.0.0.1 here, instead of all
    addresses in `--disco` mode.
- In `make real-sc2` fake-sc2 runs `--disco --publisher-net`, in case
  the controller also looks for the drone by net discovery. disco-ftp
  runs on 192.168.42.1, because the controller proxies the app's FTP to
  the drone.

### The PC's Wi-Fi card (Intel, iwlwifi)

- It can run an access point next to its own connection
  (`#{ managed } <= 2, #{ AP } <= 1, #channels <= 1`). So the PC stays
  online, but the access point is on the connection's channel only.
- The 5 GHz channels are "No IR" for an access point under its
  self-managed regulatory domain (country 00): hostapd refused channel
  36. So for the session, a 5 GHz connection is moved to the same
  network's 2.4 GHz access point. The band is set to bg and put back by
  `make real-sc2-stop`. The saved band is kept across a second start.
  Here: channel 10.
- NetworkManager hands a new interface to wpa_supplicant at once, and
  hostapd then fails ("Could not configure driver mode"). So the
  interface is added first (`wifi-ap iface`) and set unmanaged, then
  hostapd starts.

### Checked (2026-12-12, without the controller)

- The scan parser and the element agree (a sample scan with a known
  serial; `dd189003b7090e` and the serial for an 18 character serial).
- `make real-sc2` with a test identity (DISCO-FAKE01):
  - the PC moved to 2.4 GHz (channel 10);
  - the access point came up (`AP-ENABLED`, 192.168.42.1);
  - the PC stayed online;
  - Parrot's example controller (`arsdk-ng-controller --discovery-net
    192.168.42.1`) found the fake Disco by name and serial, connected
    and got its states;
  - `make real-sc2-stop` removed the interface and put the PC back on
    5 GHz.
- The card does not see its own beacon, so the element was checked in
  hostapd's configuration only.
- `fake-test`: 6 of 6 probes pass after the serial change.

### Unknown until tried with the controller

- Whether `mppd` accepts it: which states it waits for
  (`SDK_DEVICE_ALL_STATES_RECEIVED`), whether it checks the BSSID, the
  channel or anything not in the beacon element.
- The video: `mppd` asks for it (`MediaStreaming.VideoEnable`) and the fake
  sends RTP to the controller's 55004.
- Whether the controller's sticks fly SITL as the fake's `sticks` command
  does (both end as PCMD in the fake).

## 44. Pairing the controller from the app (2026-12-12)

The user asked whether `make disco-scan` is needed: could the PC play a
Disco of its own, and the controller find it by itself?

### What the controller does by itself

- `mppd` (SkyController 2, 1.0.9) keeps a list of known Discos. On its
  own it joins only a known serial seen in a beacon. Its log strings show
  the rule ("no known drone found in scan results"). Nothing in the
  firmware joins an unknown Disco on its own.
- A new Disco is joined on the app's `DroneManager.Connect(serial, key)`.
  FreeFlight sends it from its drone list. The list comes from
  `DroneManager.DiscoverDrones`, answered with `Drone_list_item`s:
  serial, model, name, connection order, active, visible, security,
  saved key, RSSI. The joined Disco becomes known.
- GroundSdk already wraps this as the `DroneFinder` peripheral of the
  remote control (`SkyControllerDroneFinder`). `refresh()` sends
  `DiscoverDrones`, and `connect(drone[, password])` sends `Connect`. A
  SkyController 2 reports the joined Disco with both
  `Skyctrl.DeviceState.ConnexionChanged` and
  `Drone_manager.Connection_state` (both in `mppd`'s strings).

### What was built

- App: Settings, SkyController 2, "Discos the controller sees"
  (`ControllerDronesActivity`, `ControllerDrones`). It lists the Discos
  in range: the connected one first, then the known ones, then by
  signal. A tap asks to confirm, since the controller leaves its Disco.
  For a secured new Disco it asks for the password instead. Then it
  connects. Useful in the field too: a new or replaced Disco without
  FreeFlight.
- `make real-sc2` (default `DISCO=fake`) generates a Disco of its own
  once, into `out/fake-disco.env`: `DISCO-xxxxxx`, serial
  `PI040409FAKExxxxxx` (18 characters, as a Disco's), address
  `a0:14:3d:xx:xx:xx`. It is kept, so the controller knows it the next
  time. `DISCO=real` keeps the scanned identity (section 43).
- fake-sc2 (mux mode) answers the drone manager:
  - `DiscoverDrones` lists the fake Disco and the Discos added by
    `ctrl drone_add <serial> <name> [wpa2]`.
  - `Connect` to one of them drops the link. After 2 s the fake Disco
    comes back under that name and serial: it "becomes" that Disco.
  - A secured Disco not known yet, without a key, gets
    `Authentication_failed`. A serial not in range gets
    `Connection_refused`.
  - The fake reports the link with `Skyctrl.DeviceState.ConnexionChanged`
    only, as before. GroundSdk's drone uid is then `SC:<name>:<model>`.

### Checked

- `rig/tests/fake/sc2-drone-manager.probe`: the list, the refusals, the
  switch and the new identity in the Disco's settings.
- `ControllerDronesTest` (order, labels, password).
- `tests/scenarios/app-controller-drones.yaml` on the emulator, 27
  steps pass:
  - the list, connected first, the secured one asking for its password;
  - a connection to DISCO-123456, after which the main screen shows it
    connected;
  - back to DISCO-FAKE01.
- No regression: `fake-test` 7 of 7, and `app-connect`, `app-link-loss`,
  `app-rc`, `app-disco-settings` pass.

### Unknown until tried with the controller

- Whether the real controller lists the PC's Disco. It should: the
  beacon element is a Disco's.
- Whether, with your Disco and the PC's both in range, it stays on the
  one picked last. Its connection order says so, not verified.

## 45. Capturing every command of the real controller (2026-12-12)

The user wanted a complete view of the commands, both what the real
SkyController 2 sends to a Disco and what the app exchanges with it.

### On the PC, with `make real-sc2`

- The fake Disco logs each command it receives. The sticks' command
  (`Ardrone3.Piloting.PCMD`, 25 per second) was left out before. It now
  shows when its flag, roll, pitch, yaw or gaz changes. Its timestamp
  changes every time, so it is not compared.
- A capture container (`wifi-ap capture`, tcpdump) records the Disco
  Wi-Fi into `out/real-sc2-<time>.pcap`. Packets are cut at 256 bytes:
  whole ARSDK commands, only the headers of the video. It shows the
  traffic outside the command protocol too: discovery, FTP, RTCP, DHCP.
- `make real-sc2-stop` saves the fake's `unhandled` list into
  `out/real-sc2-unhandled.txt`, before the fake stops. `make stop` now
  stops the PC's Disco Wi-Fi before the fake, for that.

### In the app

- GroundSdk has a command logger (`arsdkcore_command.c`): every command
  sent (`>>`) and received (`<<`), formatted, at the debug level of the
  native log tag `arsdkcore_command`. It is off in every build:
  `ArsdkEngine` sets `LOG_LEVEL_NONE` when it starts.
- The tag's level comes from the environment variable
  `ULOG_LEVEL_arsdkcore_command`, read at the tag's first line. The app
  sets it to `D` at start (`CommandLog.prepare`). The Java `ULogTag` can't
  change another cookie's level.
- Settings, Diagnosis, Log every command: `ArsdkCore.setCommandLogLevel`
  to `LOG_LEVEL_ALL`, and a `logcat` process of the app writes its own
  lines (info, and the tag at debug) to `files/command-log.txt`. The file
  rotates at 4 MB, 4 old files kept. "Save the log to a file" writes them
  all, oldest first, through the system file picker.
- Checked on the emulator (`app-command-log.yaml`): after a restart with
  the setting on, the file has `<< Common.SettingsState.ProductNameChanged`
  and `>> Common.Common.AllStates`.

Released as 0.4.0, with the pairing screen of section 44.

## 46. The real controller does not join the PC's Disco (2026-12-12)

First try of `make real-sc2` with the real SkyController 2 and app 0.4.0.

### What works

- The controller lists the PC's Disco (DISCO-56E093, serial
  PI040409FAKE56E093, "new", -60 dBm). So it reads the beacon element.
- The app's `Drone_manager.Connect` is accepted. The controller answers
  `Connection_state` CONNECTING, and lists the Disco as Active and
  Visible.
- The controller's address is `a0:14:3d:c6:a7:15`. It sends a probe
  request for `DISCO-56E093` by name on channel 10 every 1.5 seconds,
  plus a full scan about every 20 seconds. The PC answers each probe,
  and the controller acknowledges each answer.
- An Android phone joins the open DISCO-56E093 from its Wi-Fi settings:
  open auth, association, then a DHCP lease (192.168.42.44). So our
  access point accepts a normal station, and the cause is on the
  controller's side.

### What fails

- The controller never sends an authentication frame. It stays in
  CONNECTING (seen for more than 10 minutes).
- Its driver plugin (`bcmdriver.so`, bcm43602) gives no reason in the
  strings: `bcm_network: set network`, `SCAN_COMPLETE`, `SET_SSID`.

### Tried, no change

Each for about 2 minutes with the controller on and paired:

| Country element | 802.11n and WMM | Beacon interval | Probe responses |
|---|---|---|---|
| US | on | 100 ms | on |
| FR | on | 100 ms | on |
| none | on | 100 ms | on |
| none | off | 100 ms | on |
| none | on | 40 ms | on |
| none | on | 20 ms | off (beacons only) |

Also `AP_RATES=ofdm` (6 to 54 Mbps, 6 Mbps basic, no 802.11b rates):
about 5 minutes of probes, no auth.

`wifi-ap.sh` takes these from the Disco env file: `DISCO_COUNTRY`
(unset: no country element, as before), `AP_HT`, `AP_BEACON_INT`,
`AP_PROBE_RESP` and `AP_RATES`.

Also tried: the access point on an address derived from the PC card's
own (`be:f1:05:95:db:f2`), in case the card dropped frames sent to
another address. No change.

### How it was seen

- hostapd runs with `-d`: every frame received is in `out/wifi-ap.log`.
- A monitor interface next to the access point (`iw phy phy0 interface
  add ... type monitor`) captures the controller's frames. Monitor
  interfaces don't count in the card's interface limits.
- Each join attempt is one directed probe, then nothing until the next
  attempt 1.5 seconds later.

### The controller's join path (firmware, static analysis)

The controller's Wi-Fi chip is a Broadcom bcm43526 on USB, driven by
`wl.ko` on the controller (`boxinit.d/50-wifi.rc`). It runs one
`wifid --mode STA`, with no access point of its own.

Each attempt, in order:

1. mppd matches the drone by serial in a fresh scan result. It copies
   the SSID, BSSID, channel and security (0 for open) into the connect
   request, with flags 3.
2. wifid passes it on. bcmdriver takes the radio down, aborts any scan,
   sets client mode (WLC_SET_AP 0, WLC_SET_INFRA 1) and open security
   (auth 0, wpa_auth 1, wsec 0), brings the radio up, sends the `join`
   iovar and starts a 10 second timer.
3. libnetmon's join parameters: our BSSID, one chanspec (channel 10,
   20 MHz, 0x100a), an active scan of 10 probes in 200 ms.
4. wl.ko sends a probe every 20 ms (200 / 10). It keeps an answer only
   if the SSID matches and the frame's BSSID equals the target
   (`memcmp` at 0x30ea8). On the first match it stops the scan
   (0x312d4).
5. `wlc_join_attempt` (0x6f3f4) filters the kept network: chanspec,
   own address, privacy bit, MAC filter, security, 802.11h, rates, BSS
   membership. A drop raises a PRUNE event (23) and the join ends with
   SET_SSID status 1 (ConfigMismatch).
6. Otherwise `wlc_join_bss_prep` and `wlc_join_BSS` send the
   authentication frame (`wlc_sendauth`, 0x3a65c): open, from the
   controller's address, at 1 Mbps, retried about 7 times. No ACK
   gives AUTH status 5, no answer gives status 2 after 310 ms.
7. On failure mppd retries after 1 second. After 10 failures it runs a
   full scan. WIFI_CONNECTING has no timeout of its own.

What our captures prove:

- One directed probe per attempt, then nothing for 1.5 seconds. A scan
  that didn't match would send up to 10 probes, 20 ms apart. So the
  chip found our network with the right SSID and BSSID.
- No authentication frame reached our card, from any address. If one
  were sent, we would see several retries. So the chip drops our
  network in step 5, before step 6.

Each check in step 5, against our probe response:

- chanspec valid and in the join list: pass (channel 10 is allowed in
  the default country XV);
- BSSID not the controller's own, not broadcast: pass;
- privacy bit clear with wsec 0: pass (capability 0x0401);
- no MAC filter, security filter skipped (wsec 0): pass;
- 802.11h, radar, quiet channel: only checked with 802.11h on, which it
  isn't;
- the channel restriction (prune 5): only for ad hoc networks;
- rates: the basic rates aren't checked for an access point, and
  common rates remain: pass;
- BSS membership (0x6f864): the controller's required value
  (`wlc+1464`) is never written, so it stays 0. Ours is 0: pass. It
  does not require 802.11n.

Elements this 2013 driver doesn't read in the join path: supported
operating classes (0x3b), extended capabilities (0x7f).

So every check that can be read in the code passes. The one that drops
us depends on state set at run time. Its reason goes only to the
controller's log: `bcm_network: SET_SSID 0 1` and, at debug level,
`bcm_evt: 23 status S reason R`, where R names the check.

The full model, with addresses, is in `/var/tmp/sc2elf/LOGIC.md`
(outside the repo).

### Reading the controller's log

The reject reason is only in the controller's ulog. What its firmware
(update PLF) offers to read it, without installing anything:

- `usr/bin/adbd` is there, built for USB functionfs
  (`/dev/usb-ffs/adb`) or a TCP port (`service.adb.tcp.port`). Nothing in
  the update starts it, and `ro.debuggable` gates the debug console. The
  only USB gadget module is `g_aea`, an Apple accessory serial link. So a
  PC on the USB port most likely sees no adb. The base rc files
  (`boxinit.dragonbase.rc`) are not in the update, so this is not certain.
  Corrected in section 49: the update does set `ro.debuggable=1` and
  `service.adb.tcp.port=9050`.
- `ulogcatd` keeps a persistent log in `/update/log` (2 x 16 MB). It is
  not under the FTP root.
- `macgyverd` writes crash and "generic" reports to
  `/var/lib/ftp/internal_000/Debug/crash_reports`, each with
  `ulogcat.txt.gz` and `klog.txt.gz`. busybox `ftpd` serves that folder,
  and GroundSdk's `FtpReportDownloader` fetches it from the controller.
  Our app sets `gsdk_crash_report_enabled` to false. A report only
  appears after a crash, a kernel oops or a Wi-Fi watchdog
  (`broadcom-report`), not after a rejected join.

### Next

- Record a real Disco's beacon and probe response on its channel and
  compare them byte by byte with ours. The real Disco probably runs the
  same `netmon_bcm_restart`, which sets 6 Mbps as its only basic rate
  plus MCS 0 to 7. `AP_RATES=ofdm` comes close to that and did not help.

## 47. A faster headset view (2026-12-13)

On the real Disco, the flight view was fine but the headset view showed
delays of several seconds and freezes. The emulator did not show it at
first: its headset view measured about 105 ms glass to glass (section 28).

### What the headset view did

- GroundSdk's `GsdkHmdView` drew in `RENDERMODE_CONTINUOUSLY`: every
  refresh of the display, 60 to 120 times a second on a phone, it drew the
  video, the HUD, the lens projection and both eyes again, for a 30 fps
  video.
- The HUD (the overlay) was drawn in software (`Surface.lockCanvas`) on
  the main thread at each change. The flight view draws its HUD on the GPU.
- In the emulator, with the fake flying (`gps`, `flying_state
  usertakeoff`, `throw` on the control socket), the HUD redraws 10 times
  a second at 8 to 9 ms each.
- Once, just after an emulator boot, the decoder looped: "no buffer
  available", decoder recreated, timestamps back to 0, frozen picture,
  watchdog restarts. That was the emulator's software decoder warming up.
  It did not come back after an app restart.

### Changes

- `0009-hmd-faster-headset-view.patch` (GroundSdk):
  - Draw on demand: on a new stream frame, a new HUD picture or a setting
    change. A frame-ready hook on the render sink asks for the draw
    straight from the stream thread, without the hop through the main
    thread.
  - The HUD overlay uses `lockHardwareCanvas`: 3.5 ms a draw instead of
    8.5 ms in the emulator.
  - The GL thread runs at `THREAD_PRIORITY_AUDIO` (or urgent display).
  - `setVideoZoom`: a video zoom inside the lenses.
  - `getRenderStats`: GL frames and time, HUD draws and time.
- `libvideo-decode/0001-mediacodec-low-latency.patch`: MediaCodec gets
  `low-latency`, `vendor.qti-ext-dec-low-latency.enable`,
  `vendor.qti-ext-dec-picture-order.enable`, `priority` 0 and the real
  video size (it was 640x480). The decoder thread waits 1 ms instead of
  5 ms. Without these keys a Qualcomm decoder may hold frames back.
- `libvideo-streaming/0001-receiver-short-jitter-buffer.patch`: the RTP
  jitter buffer holds packets after a gap 5 ms instead of 30 ms.
- The app: the headset view asks for the display's fastest refresh rate,
  logs a line every 5 s (`fpv: video N fps, gl N fps (ms), hud N draws/s
  (ms)`, in the saved log), and the lens panel has a zoom (70 to 150 %).

In the emulator after the changes: about 26 fps of video, GL draws only
for new content (about 30 a second), 95 ms glass to glass (7 samples),
the headset scenarios pass. The phone numbers come from the log lines.
Released as 0.4.1.

### Picture size against FreeFlight

FreeFlight (jadx of 5.2.7, `FpvGLRenderer`, `FpvEye`, `FpvController`)
sizes each eye in mm from `xdpi` and `ydpi`, like GroundSdk. Our lens mesh
is FreeFlight's Cockpitglasses 2 mesh. FreeFlight zooms the video by a
"view scale", 1.25 by default, changed in its eyes calibration. At the
defaults both pictures are about the same: ours 52.9 x 30.0 mm,
FreeFlight 49.9 x 31.4 mm (Cockpitglasses 1) or 52.5 x 31.1 mm
(Cockpitglasses 2). At a view scale of 1.0, FreeFlight's picture is about
19 % wider and 27 % taller than ours. The new zoom covers that. Our render
area stays capped at 54 x 41 mm, so a strong zoom cuts the picture's
sides.

### Take-off and landing against FreeFlight

FreeFlight, like us, leaves take-off, landing, return home and emergency
to the controller's buttons. Its own commands for a Disco are
`UserTakeOff(1)` to start, `UserTakeOff(0)` to cancel, `Landing`, and
`TakeOff` to cancel a landing. What we lack:
1. The HUD shows LANDED while the Disco waits to be thrown or ramps its
   motor (GroundSdk reports `USERTAKEOFF` as LANDED, WAITING_USER_ACTION).
   FreeFlight shows "Throw your drone".
2. No cancel for a landing (FreeFlight: CANCEL sends `TakeOff`).
3. No landing type (linear or circular): GroundSdk does not decode
   `LandingStateChanged`.
4. The fake's take-off button sends `TakeOff`; the real controller's may
   send `UserTakeOff`. To check on the bench.
5. FreeFlight sends the phone's GPS (`SendControllerGPS`); we don't.

### Ideas from FPV_VR_OS (Consti10), not done yet

- Decode to a Surface (zero copy, OES texture) instead of byte buffers and
  a YUV upload in pdraw: a large change.
- Front buffer rendering with each eye drawn half a refresh apart
  ("SuperSync"): needs `EGL_KHR_mutable_render_buffer`, 60 Hz only there.
- A presentation time on each swap (`eglPresentationTimeANDROID`).
- Fewer GL passes: pdraw draws to a renderbuffer, then four more passes.
- If the decoder still holds frames: rewrite the SPS VUI
  (`num_reorder_frames=0`, `max_dec_frame_buffering=1`).

## 48. The real Disco's beacon (2026-12-13)

### How to capture

The PC's card (Intel BE201, iwlwifi) hears nothing when it is alone in
monitor mode, even on the right channel: two captures that way held only
the PC's own frames. A monitor interface works next to an active
interface on the same channel. So the PC joins the Disco's open Wi-Fi as
a plain client, like a phone, and `tcpdump` runs on a monitor interface
added beside it (`iw phy phy0 interface add discomon type monitor`).
The card then hears the Disco's beacons and broadcast frames, but only
1 beacon in 20 (the firmware filters the beacons of the network it is
in) and no unicast frames between the Disco and the controller.

### The beacon

DISCO-007377, BSSID a0:14:3d:c6:9a:ef, channel 6, every 100 ms:

| | real Disco | our access point |
|---|---|---|
| capability | 0x0501: ESS, short slot, spectrum management (802.11h) | 0x0401: no spectrum management |
| rates | 6 Mbps only, basic | 1, 2, 5.5, 11 basic, then 6 to 54 |
| country | FR, channels 1 to 13, 20 dBm | none by default |
| 802.11h | power constraint 0, TPC report (17 dBm) | none |
| ERP | 42 and 47 | 42 |
| HT | capabilities 0x198d, operation on 6 | 20 MHz |
| vendor | Parrot (90:03:b7, 09 0e, serial), Broadcom (00:10:18), WMM | Parrot, WMM |

The serial in the Parrot element is PI040381AA6G007377.

The controller's join check for 802.11h (`wlc_join_attempt`, 0x6fa94)
drops a network without the spectrum management bit only when its
802.11h mode is strict (`wlc_11h_get_spect` returns 2) and the channel's
locale flags have bit 2. Both are set at run time, so this can't be
settled by reading the code. The difference is the first one that the
earlier tests did not cover.

### Next

`AP_LIKE_DISCO=1` in the env file (for example `out/real-disco.env`
with `DISCO=real`, or the fake Disco's) makes our access point copy the
beacon: spectrum management with a power constraint, country FR, 6 Mbps
as the only legacy rate, and the Broadcom element. Test it with
`make real-sc2`, the real Disco off.

Two things were needed for that:
- hostapd 2.10 sets the spectrum management bit on 5 GHz only
  (`src/ap/ieee802_11.c`, `hostapd_own_capab_info`). The wifi-ap image
  rebuilds Debian's hostapd from its source without that 5 GHz condition.
  hostapd does not add the power constraint and TPC report elements on
  2.4 GHz either, so they go in as raw elements.
- The kernel refused the beacon (-22) with the power constraint before
  the TPC report, and took it the other way round. Each alone was fine.

Checked from hostapd's log: capability 0x0501, rates 0x8c only, country
FR, TPC report, power constraint, Parrot and Broadcom elements.
`out/real-disco.env` holds the real Disco's SSID, serial and BSSID from
its beacon, plus `AP_LIKE_DISCO=1`.

### Result: no change

Test on 2026-12-13 with `make real-sc2 DISCO=real` and
`AP_LIKE_DISCO=1`: the PC as DISCO-007377, its BSSID and serial, on
channel 10, with the copied beacon. The controller (a0:14:3d:c6:a7:15)
behaved as before. It sent full scans (18 probes in a burst), then one
probe every 1.5 seconds, each answered by our probe response, and never
an authentication frame. 119 probes in 3 minutes. So 802.11h, the rate
set and the Broadcom element are not what makes it drop our network.

Same test with the card doing nothing else (`/var/tmp/standalone-ap.sh`
outside the repo: home Wi-Fi unmanaged, `CHANNEL=6`, like the real
Disco): same result, 768 probes from the controller in 4 minutes, all
answered, no authentication. So sharing the radio with the home
connection, and the channel, are not the cause either.

## 49. Review: the real controller and the PC's Disco (2026-12-13)

A second pass over sections 43, 46 and 48, the firmware model
(`/var/tmp/sc2elf/LOGIC.md`) and the saved captures and logs.

### What is now proven

- The controller never sends an authentication frame. This is no longer
  a guess from "our card saw none". The proof is in the frame sequence
  numbers. `wlc_d11ac_hdrs` (wl.ko 0x24124) gives a per-station counter
  only to unicast QoS data frames (0x24548). Every other frame gets
  `TXC_HWSEQ` (0x24300): one hardware counter. So probe requests and an
  authentication frame share that counter. In `/var/tmp/sc2-mgmt.pcap`
  the directed probes are 1.5 s apart and their sequence numbers go up
  by exactly 1 (1340, 1341, ... 1349). The standalone test shows the same
  in hostapd's log (`seq_ctrl`). Nothing is sent between two probes, on
  any channel, at any rate.
- The controller receives our probe responses. hostapd asks for an ACK on
  the responses to directed probes, and 95 of 110 got one
  ("Frame TX status ... stype=5 ack=1" in `out/standalone-ap-hostapd.log`).
- Ten directed probes, then a full scan: this is mppd's "10 connection
  failures, then discovery" loop. So each directed probe is one join
  attempt that fails within the 1.5 s cycle.
- The driver always puts the broadcast address in a probe's BSSID field
  (`wlc_scan_sendprobe`, 0xa8428). A directed join still shows a broadcast
  BSSID on the air.

### What the driver code says, read again

- `wlc_recv_scan_parse` stores the response, then ends the scan when the
  scan has a unicast BSSID (0x312d4 to 0x31314). That is why there is one
  probe per attempt and not ten.
- `wlc_assoc_scan_complete` (0x713e0) moves the results to the join
  targets, sorts them (`wlc_cook_join_targets` with roam = 0 only sorts),
  and calls `wlc_join_attempt`.
- `wlc_join_attempt` (0x6f3f4), every branch read: valid chanspec, chanspec
  in the join list, BSSID not used by another interface, privacy bit, MAC
  filter, strict 802.11h, channel switch element, rates, HT membership,
  existing station entry. Our frames pass each one on paper.
- `wlc_join_BSS` (0x6df28) has no "wait for a beacon" step for an
  infrastructure network. It goes straight to `wlc_sendauth`.

So the code says an authentication frame should follow, and the air says
none does. One assumption is wrong, and reading more code will not say
which. Two cases remain:

1. The join filter drops us on a value we cannot see from outside (a
   run-time setting of the controller, or a field of our response parsed
   in a way we did not expect). The driver then raises PRUNE with a
   reason, and SET_SSID with status 3.
2. The authentication frame is queued and never leaves (transmit muted or
   blocked). The 300 ms timer then gives AUTH status 2.

The controller logs both: "bcm_evt: %d status %d reason %d" and
"bcm_network: SET_SSID %d %d". One line of its log settles it.

### Reading the controller's log

Section 46 said nothing starts `adbd`. That was wrong. The update holds
`etc/default.mppboard.prop` with `ro.debuggable=1` and
`service.adb.tcp.port=9050`. This matches what dema-rc and uavpal
document: `adb connect 192.168.53.1:9050`, no change to the controller.
`usbnetd` gives `192.168.N.1` and a DHCP server to any `eth*` or `usb*`
interface of the controller.

- Way in: a USB to Ethernet adapter in the controller's USB port, cabled
  to the PC. dema-rc's author says only USB 2.0, 10/100 adapters with an
  ASIX chip worked.
- Then, read only: `adb shell ulogcat` during a join attempt, the saved
  log in `/update/log` (it should still hold the tests of today), and
  `bcmwl` queries (`status`, `country`, `spect`, `assoc`).
- The crash report folder on the controller's FTP is the other way in,
  but a rejected join writes no report.

### A USB adapter as the access point: the controller joins (2026-12-13)

With a USB Wi-Fi adapter (Realtek RTL8192EU, driver `rtl8xxxu`) as the
access point, the real controller joined the PC's Disco at once:
authentication, association, DHCP lease 192.168.42.33, then the ARSDK
connection, the controller's GPS and the video (15000 RTP packets sent).
Its light went green. Same env file as the failed tests
(`out/real-disco.env`, `AP_LIKE_DISCO=1`, `CHANNEL=6`), same hostapd,
same fake Disco. Only the radio changed.

This pointed at the Intel BE201. The next subsection shows it is not
that simple.

How to run it:
- `make real-sc2 DISCO=real WIFI_IFACE=wlx...` with `CHANNEL=6` in the
  env file. The home Wi-Fi stays on the Intel card.
- The adapter's own interface must be down first (`ip link set wlx...
  down`). `rtl8xxxu` refuses a second interface while the first is up
  ("Could not set interface discoap flags (UP): Device or resource
  busy").
- `rig/scripts/real-sc2-wifi.sh` checked the log with `grep -q` under
  `pipefail`. On a long log `docker logs` got a SIGPIPE and the check
  failed with the access point up. Fixed.

The same adapter in monitor mode recorded a real join
(`out/real-join-130834.pcap`, the real Disco on channel 6):
- One directed probe from the controller, the Disco's probe response
  1.3 ms later, the authentication frame 180 ms after that at 6 Mbps,
  then association within 15 ms. Sequence numbers 706, 707, 708: the
  shared counter, as read in the driver.
- Both authentication frames carry a Broadcom element.
- The real probe response: capability 0x0501, rates 8c, country FR
  (20 dBm), power constraint, TPC report, ERP 00 (elements 42 and 47),
  HT capabilities `8d 19 1e ff 00`: one stream, HT operation
  `06 08 04 00`, extended capabilities, Parrot, Broadcom and WMM
  elements.

### The Intel card on the air, and a join that works with it (2026-12-13)

Two runs with the Intel card as the access point (alone on channel 6,
unmanaged by NetworkManager, home Wi-Fi off) and the USB adapter
recording the channel.

On the air, Intel against the real Disco:
- Beacons: Intel at 1 Mbps (CCK), the Disco at 6 Mbps (OFDM). The Intel
  card ignores the 6 Mbps only rate set for its beacons.
- Probe responses: Intel at 6 Mbps, the Disco at 1 Mbps.
- Intel's authentication reply has no Broadcom element. Its association
  response carries our HT capabilities (0x000c, two streams).

Second run (`out/intel-ap-air-132320.pcap`), the controller just
switched on, no phone plugged in: the controller did join the Intel
card. Probe, response, authentication 200 ms later, association, DHCP
lease. So "the controller refuses the Intel card" is too strong. But
the link did not hold: three joins in 100 seconds. The controller
retried its authentication frames up to five times, the access point
sent some 200 unanswered action frames, and the controller ended one
session with a deauthentication, reason 7.

What differs from the failed tests of the morning is not settled:
- The controller was freshly switched on.
- No phone was plugged into it. In the morning the app was running on
  the phone.
- It had joined the same SSID and BSSID on the USB adapter minutes
  before.

Next: the USB adapter rig with the phone and the app plugged in, to see
if the join still happens and holds. Then the same with the Intel card.

### The Intel card does not answer the controller's RTS (2026-12-13)

The controller sends an RTS frame before every frame it addresses to the
access point, the authentication frame included. It waits for the CTS
answer before it sends the frame itself. The captures show how each access
point answers:

| Access point | Controller RTS | Followed by a CTS to the controller |
| --- | --- | --- |
| Real Disco | 6782 | 6025 (89 %) |
| Intel card, no phone, joined three times | 14228 | 30 seen, about 7 % judged by the frames that follow |
| Intel card, phone plugged in, app open | 1577 | 0 |

In the last run the controller sent directed probes, got our responses,
then sent bursts of about 35 RTS every 1.5 seconds. No CTS came back, and
no authentication frame went on the air. This is the pattern of the morning
failures: probes 1.5 seconds apart and no authentication frame. So the
morning failures are explained: the authentication frame was waiting behind
an RTS that the Intel card did not answer.

In the run with joins, a few RTS were answered and the frames behind them
went out. That is why the link came up and dropped again.

Checks on the Intel card alone, with the USB adapter as a client in its own
network namespace: 30 of 30 pings of 1000 bytes, 0 retries, with the RTS
threshold of the client at its default and at 0. So the card acknowledges a
normal client on the Disco's address. The capture was not possible in this
test, so it does not prove the client really sent RTS frames.

Not known yet:

- Why the Intel card ignores these RTS frames. The controller is heard at
  -22 dBm, the same level as the USB client, so a too strong signal alone
  does not explain it.
- Why the run without the phone got a few answers and the run with the
  phone got none. Two runs are not enough to blame the phone.
- What the CTS frames to `e0:3e:44:04:00:00` are. They come 0.1 ms after a
  controller RTS, at the controller's signal level, 226 times in the run
  with the phone. The address has a Broadcom prefix.

For the rig, the answer is to use a USB adapter as the access point for the
real controller. The RTL8192EU one works.

### The full simulator with the real controller (2026-12-13)

`make real-sc2 DISCO=real WIFI_IFACE=<USB adapter>` then `make sim
SIM_ENGINE=gazebo`: the controller joined the USB adapter's access point,
the Gazebo camera video reached the app, the plane took off by itself
(`--auto-takeoff`) and the telemetry showed on the HUD.

The real controller's mapping is not the one the fake assumed. The HUD
showed "B: RECORD VIDEO, NOT TAKEN" and "A: TAKE PICTURE, NOT TAKEN": on
the real controller A takes a picture and B records. The fake puts these
on the rear buttons and leaves A and B to the app. So with the real
controller the app's default map button (B) and recentre button (A) do
nothing. What the real rear buttons do is not known yet.

Fixed: the app's defaults are now the rear right button for the map and
the rear left button for the recentre. The fake controller's default
mapping now matches the real one: A takes a picture, B records, the rear
buttons are free (APP_1, APP_2). The scenarios press B to record, A for a
photo, and the rear buttons for the map and the recentre.

App changes:
- Return home in progress is a HUD warning, first in the list: "RETURN
  HOME", or with its reason "RETURN HOME: LINK LOST", "RETURN HOME: LOW
  BATTERY" (ReturnHomePilotingItf active, its reason).
- The warning for refused buttons shows for 10 seconds when the screen
  opens or the list changes, no longer all the time.

### Bench with the real Disco, part A (2026-12-13)

App 0.4.1 on a Fairphone 5 (Android 15), Disco 1.7.1 (hardware HW_04,
motor 6.6.R.1), SkyController 2 1.0.9. Propeller off, indoors. The phone's
log was recorded over wireless debugging, kept outside the repository.

- Connection: the controller asks to open the app when switched on. No
  crash.
- Video: ok in the flight view and in the headset view. Head tracking and
  the recentre button (rear left) work.
- Telemetry: battery, controller battery, link, free storage, GPS satellites
  and camera tilt shown.
- PITOT warning: the Disco sends `PitotCalibrationStateChanged
  State=REQUIRED`. The app has no calibration screen; FreeFlight did it.
- Two "DISCO-007377" lines on the main screen, one CONNECTED and one
  CONNECTING. Not explained yet. The controller itself sees only one Disco (in range,
  connected, strong signal), so the second line comes from the phone's
  own GroundSdk store.
- The screen "Discos the controller sees" is renamed "Visible Discos".
- Tilt slider: works. The centre target and the CAM value were hidden
  within 2 degrees, so three slider steps (-1, 0, +1) looked centred. Now
  hidden only below 0.5 degree.
- Tilt slider in the headset view, head tracking on: it works too.
- Cable pulled and plugged back 5 times: the link came back each time.
- Elevons: they do not move with the sticks on the ground, so the stick
  check with the app unplugged or stopped could not be done this way.
- Photo and video from the controller's A and B: both listed in the
  media screen. No sign on the HUD that a photo was taken.
- FreeFlight is not on the phone (too old for it), so the checklist
  steps that compare with FreeFlight cannot be done.

Changes from this bench (app 0.4.2):
- A calibration screen (Disco settings, Calibrate the sensors), since FreeFlight
  did these: the airspeed sensor (pitot, hold the Disco vertical 5 s),
  the Disco's compass (three axes, `MagnetometerWith3StepCalibration`),
  the level (flat trim, `ManualFlightPilotingItf.flatTrim`) and the
  controller's compass (`MagnetometerWith1StepCalibration`). The Disco's
  commands have no gyroscope calibration, and FreeFlight Pro had none for
  the Disco. Not yet tried on the real Disco.
- A red dot and "REC" near the top of the HUD in every mode and in the
  headset while recording; "PHOTO" flashes when a photo is taken.
- "CAM -12" is now "TILT -12°" ("TILT +1°" up, "TILT R30 -20°" with
  head tracking): CAM read like a camera number.
- "Media" is now "Photos and videos".
- The PC's fake Disco (DISCO=fake) is now named DISCO-999, so it cannot
  be mistaken for a real Disco. The double DISCO-007377 line on the main
  screen most likely comes from the fake run with the real Disco's name
  (DISCO=real); the app now logs each known Disco's uid to confirm it.
- Wish for later: on-screen feedback when the sticks ask for more or less
  speed or a climb or dive.

App 0.4.3, after the bench:
- Each flight file now starts with the Disco's name (`# disco: DISCO-999`),
  and the flights list shows it next to the date. Flights recorded before
  show "Disco not recorded". The three flights on the phone come from
  before this change, so their Disco is not known.
- Settings, Diagnosis: one check box per kind of log line instead of
  "Log every command": the commands, the frame rates (headset, every
  5 s), the app's events, and the Parrot SDK and Android messages. The
  log runs while at least one box is checked. Each box sets a tag in the
  logcat filter (`LogKind.filter`); the others are silenced. The old
  "Log every command: on" becomes all four boxes checked.
- The HUD's free storage read "SD 29.4 GB", but the Disco has no SD
  card: it records to internal storage. It now reads "MEM 29.4 GB".
- Settings, SkyController 2: the controller's firmware, hardware and
  battery (percent, and charging or on battery). The controller sends no
  voltage: in the bench log it sends only
  `Skyctrl.SkyControllerState.BatteryChanged` (percent) and `BatteryState`
  (charging or discharging), and GroundSdk's `BatteryInfo` has no voltage
  either.

The real controller's mapping for the Disco (product 2318), from the
log:

| Input | Action |
| --- | --- |
| Left stick, sideways (axis 0) | YAW |
| Left stick, up and down (axis 1) | PITCH (climb or dive) |
| Right stick, sideways (axis 2) | ROLL |
| Right stick, up and down (axis 3) | GAZ (speed) |
| Left slider (axis 4) | CAMERA_TILT |
| Settings button | APP_1 |
| Return home, take-off/land | RETURN_HOME, TAKEOFF_LAND |
| B | VIDEO_RECORD |
| A | TAKE_PICTURE |
| Rear left, rear right | APP_2, APP_6 |
| Right slider ends | CAMERA_EXPOSITION_DEC, _INC |

All axes linear, none inverted. The fake had pitch and gaz on the other
sticks, A and B free, and the settings button as APP_0. It now matches
this table.

### The HUD redrawn with icons (2026-12-14)

FreeFlight 6 and 7 (Anafi) were the inspiration, not a model: icons
instead of words where an icon is clear, values large with a small unit,
white by default.

- **Colours:** white when fine, amber (#FFB020) to watch, red (#FF4D4D)
  to act now. The battery bar is green when fine. Rules in `HudStyle`
  (unit-tested): the battery is red at or under what the way home needs
  (or 10 % when unknown), amber within 10 points of it (or 20 %).
- **Battery gauge:** a white tick marks what the way home needs; the part
  under it is amber, so the spare is the green part above it.
- **Classic:** one row along the top. Air speed (ground speed under it),
  height, distance home; a heading strip with home (green) and the wind
  on it; then the Disco's battery, the controller's, the Wi-Fi bars and
  the satellites, with "3 min home, spare 47 %" under them. At the
  bottom left the state in a pill, the recording time or the free
  storage, and the camera tilt.
- **Minimal:** speed and height large in the bottom corners, a faint ring
  around the centre with the home arrow and distance and the wind arrow.
  The controller, Wi-Fi and GPS are small icons, green while fine; their
  numbers show only when something is wrong.
- **Jet fighter:** unchanged, with icons for the tape labels and the
  bottom row.
- **Warnings:** pills in the middle (below the centre in jet fighter),
  with an icon each: red to act, amber to watch, dark for a notice. Four
  at most, the rest counted.
- **Exposure:** the controller's right wheel (the right slider's ends)
  already sends `CAMERA_EXPOSITION_DEC/INC` through its own mapping; the
  app does not grab it. The HUD shows "+0.3 EV" for 2 s after each
  change, read from `MainCamera.exposureCompensation()`.
- **Font:** sans-serif medium with tabular digits (`tnum`), so numbers do
  not jump as they change.
- The views draw on a canvas, sized from the HUD area's height, so the
  same views serve the flight view and the headset. Their accessibility
  descriptions keep the old text ("ALT 42.5 m", "BAT 64 %"...), which the
  end-to-end scenarios read.
- **Headset:** sized from the area's height alone, the values were about
  12 px in the lens area, against 20 px for the old text HUD. The views
  now take a scale (`hudScale`), 1.3 in the headset. Classic then lacks
  room for one row: when the area is under 2000 layout units wide, the
  heading strip goes under the top row and the time home to the bottom
  right. The unplug scenario's blank check moved below the warning
  pills, which now sit where the old HUD drew nothing.
- **Fix found on the way:** the wind and the way home are averaged over
  time, but the binder updated them only when the SDK reported a change.
  With steady telemetry they stayed stale (the wind scenario failed after
  90 s). The screen now ticks the binder every second.

### The double Disco line: a GroundSdk bug, patched (2026-12-14)

The pairing scenario (`app-controller-drones.yaml`) failed at its last
step. After the controller switches to DISCO-123456, the main screen
lists it twice:

    DISCO-123456 (serial ...123456) (DISCO): CONNECTING
    DISCO-123456 (serial ...6:2318) (DISCO): CONNECTED

The cause is in GroundSdk (`RCController`, `ArsdkProxy`):

- The app connects a Disco from the controller's list by its serial
  (`DroneFinder.connect`). GroundSdk makes a device under the serial and
  asks the drone manager to connect. That device stays CONNECTING.
- The SkyController 2 then reports the link with the older
  `DeviceState.ConnexionChanged`, which has only the name and the model.
  GroundSdk makes up a uid for it, `SC:<name>:<model id>` (2318 is the
  Disco), and that second device gets the link.

The fake controller sends only `ConnexionChanged`. The double
DISCO-007377 line on the real bench is very likely the same bug.

Fixed in GroundSdk, patch
`patches/packages/groundsdk-android/0010-sc2-one-uid-per-drone.patch`, to
offer to Unified GroundSdk later with the other patches. When
`ConnexionChanged` arrives, `RCController` asks `ArsdkProxy` for the uid:

1. the drone last asked to connect, if it has this name and model;
2. else the only known drone with this name and model;
3. else the made-up `SC:` uid, as before.

So a Disco connected from Visible Discos has one device, under its
serial. A Disco the controller joins by itself, never connected from the
list, keeps the `SC:` uid. Once the serial is found, an old `SC:` device
with that name is forgotten on the phone only
(`DeviceController.forgetLocally`). The usual forget would also send a
forget for the made-up uid to the controller. This also cleans the bench
phone's double DISCO-007377 record at the next connection.

The pairing scenario caught that second case: DISCO-FAKE01, first joined
by the controller (`SC:`), then connected from the list (serial), showed
twice until the old device was forgotten. It passes now.

### SDK patches as branches on forks (2026-12-14)

To offer the patches upstream as pull requests, the four patched
projects are forked under BitOne: groundsdk-android, arsdk-ng,
libvideo-decode and libvideo-streaming. Each patch is one branch, based
on the upstream master, with the patch's subject and text as the commit
message. No pull request is open yet.

- Most branches hold one commit. Two are stacked:
  - `wifi-regulation-peripheral` sits on `rc-receiver-peripheral`.
  - `hmd-faster-headset-view` sits on `stream-frame-count`.
- The arsdk-ng patch had no header, so its message was written then.
- libvideo-decode's master is newer than our pin. The decoder moved to
  `mediacodec/src/`, and master already sets the real video size and
  the `low-latency` key. The branch only adds what is still missing:
  `priority` 0 and the two Qualcomm keys, when low delay is on. It is
  not built or tested: our app still uses the pinned revision.
- The build stays on the pinned upstream plus `patches/`. When a pull
  request is merged, bump `sdk.lock.xml` and delete that patch.

### Newer library versions upstream: not worth it now (2026-12-14)

Twenty pinned projects are behind their repository's master. The
Unified GroundSdk manifest pins these same old revisions on purpose: its
latest commit (2026-06-12) still uses them. The newer commits are
Parrot's own releases, PDrAW 2.0 then GroundSDK Tools 7.3 to 8.3
(2019 to 2025), made for the Anafi drones.

- The video chain moves together: pdraw, libvideo-decode,
  libvideo-streaming, librtp, libsdp, libh264, libmp4,
  libvideo-metadata. `pdraw.h` alone changes by about 2900 added and 800
  removed lines. groundsdk-android's native stream code (sdkcore JNI)
  is written for the old API, so it would need a port, and it would no
  longer match what Unified GroundSdk tests.
- What it would bring for the Disco is small: master already has
  low-latency keys for Exynos decoders, and our patch covers Qualcomm.
- libfutils, libpomp and ulog have many small fixes from 2019 to 2021,
  mostly for other systems (Windows, Mingw, Linux drivers). None
  matches a problem seen here.
- olympe, ctypeslib, python-native and dragon_build are desktop or build
  tools, not in the app.

So the pins stay. If a real bug shows up in one of these libraries,
look for its fix upstream and carry it as a patch.

### FreeFlight's pitot calibration

From the decompiled FreeFlight Pro (`DroneCalibrationUiController`): one
Calibrate button starts the pitot calibration first
(`Calibration.PitotCalibration 1`). When the Disco answers `ready`,
FreeFlight says "Please keep your drone in a vertical position for 5
seconds". On `done` it starts the magnetometer calibration, axis by axis.
FreeFlight counts the Disco as calibrated when both are done. Parrot's
printed guide does not describe the pitot step.

### Frame differences still open

Our copied beacon against the real one (section 48): HT capabilities
(ours 0x000c, real 0x198d), HT operation (real `06 08 04 00`), ERP (ours
0x04, real 0x00, and the real one also sends element 47), WMM QoS info
(ours 0x01, real 0x80), extended capabilities (ours has 0x02 in byte 3),
our extra element 59, country power 22 against 20 dBm. None of these is
read by the join filter. They are the next thing to copy only if the log
points at the frame.

### A USB Wi-Fi adapter with monitor mode

It is no longer needed to know whether the controller sends an
authentication frame. It is still the way to record a full join of the
controller to the real Disco (authentication, association, first data
frames), which the Intel card cannot see.

## Sources

- Disco firmware 1.7.1: https://firmware.parrot.com/Drones/090e/1.7.1/ALL/disco_update.plf
- jadx (decompiler): https://github.com/skylot/jadx
- OpenStreetMap tile usage policy: https://operations.osmfoundation.org/policies/tiles/
- IGN Géoplateforme WMTS (orthophotos): https://geoservices.ign.fr/services-geoplateforme-diffusion
- FPV_VR_OS: https://github.com/Consti10/FPV_VR_OS
- LiveVideo10ms: https://github.com/Consti10/LiveVideo10ms
- RenderingX: https://github.com/Consti10/RenderingX
- ArduPilot Parrot Disco setup guide: https://ardupilot.org/plane/docs/airframe-disco.html
- Controlling Parrot Disco video (ArduPilot forum): https://discuss.ardupilot.org/t/controlling-parrot-disco-video/39828
- tridge's Disco gpio.sh: https://github.com/tridge/ardupilot/blob/pr-disco-video/Tools/Frame_params/Parrot_Disco/gpio.sh
- Bebop2 video stream thread: https://discuss.ardupilot.org/t/bebop2-video-stream/34920
- Controlling Parrot drones using SkyController2 (ArduPilot forum): https://discuss.ardupilot.org/t/controlling-parrot-drones-using-skycontroller2/52647
- dema-rc: https://github.com/ArduPilot/dema-rc
- dema-rc ArduPilot install doc: https://github.com/ArduPilot/dema-rc/blob/master/docs/install-ardupilot.md
- uavpal disco-docs, SkyController 2: https://github.com/uavpal/disco-docs/wiki/skycontroller-2
- uavpal disco4g: https://github.com/uavpal/disco4g
- Parrot libmux: https://github.com/Parrot-Developers/libmux
- Parrot libARDiscovery: https://github.com/Parrot-Developers/libARDiscovery
- PixelPilot (OpenIPC): https://github.com/OpenIPC/pixelpilot
- SkyController 2 firmware 1.0.9: https://firmware.parrot.com/Drones/090f/1.0.9/ALL/mpp_update.plf
- uavpal wiki, manual SkyController 2 firmware upgrade (versions, MD5): https://github.com/uavpal/disco4g/wiki/Manual-firmware-upgrade-and-downgrade-of-Parrot-Skycontroller-2
- parrotpilots: installing FreeFlight Pro 5.2.7 on Android 10 to 15: https://parrotpilots.com/threads/how-to-install-freeflight-pro-3-v5-2-7-on-newer-android-phones-or-tablets-tested-on-android-10-11-12-13-14-15.5577/
- parrotpilots: Bebop 1 + SkyController + Android 14 (black video): https://parrotpilots.com/threads/parrot-bepop-1-parrot-skycontroller-tab-7-pro-tablet-incl-android-14-parrot-freeflight-pro-how-do-i-get-this-constellation-to-run-or-fly.5720/
- parrotpilots: FreeFlight Pro Legacy Edition: https://parrotpilots.com/threads/5930/ and https://parrotpilots.com/threads/5931/
- Drone Feature, FreeFlight Pro on Android 15: https://www.dronefeature.com/parrot/install-free-flight-pro-on-android-15-apk
- APKMirror, FreeFlight Pro versions: https://www.apkmirror.com/apk/parrot-sa/freeflight-pro
- Parrot ARSDK3 samples: https://github.com/Parrot-Developers/Samples and manifests: https://github.com/Parrot-Developers/arsdk_manifests
- Unified GroundSdk manifest: https://github.com/UnifiedGroundSdk/groundsdk-manifest
- Unified GroundSdk, Android: https://github.com/UnifiedGroundSdk/groundsdk-android
- Unified GroundSdk, build product: https://github.com/UnifiedGroundSdk/groundsdk-product
- Parrot GroundSDK Android (upstream): https://github.com/Parrot-Developers/groundsdk-android
- Shellware, AR.Pro 3: https://shellware.com/page/ar-pro-3-for-bebop-drones
- Shellware, Unified GroundSdk: https://www.shellware.com/?p=9
- Auriga Bebop (iOS): https://apps.apple.com/fr/app/auriga-bebop/id1455241275?l=en
- Auriga Bebop (Android, AppFollow): https://apps.appfollow.io/android/auriga-bebop/com.swg.andrea.auriga?country=gr
- Helicomicro on Auriga Bebop: https://www.helicomicro.com/2019/07/12/auriga-bebop-pour-bebop-et-disco-de-parrot-dispo-sur-lappstore/
- Parrot open-source drone software (OpenFlight): https://www.parrot.com/en/open-source-drone-software
- Parrot forum, "Sphinx 1.8 and Parrot Bebop 2 not supported anymore?" (Nov 2022): https://forum.developer.parrot.com/t/sphinx-1-8-and-parrot-bebop-2-not-supported-anymore/17698
- Parrot forum, old Sphinx versions availability: https://forum.developer.parrot.com/t/does-parrot-intend-to-make-the-old-version-of-sphinx-available/14917
- Parrot forum, Disco in Sphinx: https://forum.developer.parrot.com/t/problem-connecting-to-disco-drone/7754
- arsdk-ng (Unified GroundSdk fork), including `examples/device.c`: https://github.com/UnifiedGroundSdk/arsdk-ng
- ArduPilot SITL: https://ardupilot.org/dev/docs/sitl-simulator-software-in-the-loop.html
- ardupilot_gazebo: https://github.com/ArduPilot/ardupilot_gazebo
- Parrot developer forum, "Skycontroller 2 - Wifi and HDMI out" (2016-2017), archived PDF: http://parrot.disco.free.fr/wp-content/uploads/2021/06/Skycontroller-2-Wifi-and-HDMI-out-ARSDK3-_-Sky-Controller-Parrot-Developers-Forum.pdf
- parrotpilots, Parrot Disco and FreeFlight Pro (2023-2024): https://parrotpilots.com/threads/parrot-disco-and-freeflight-pro.5397/
- parrotpilots, altitude limitation: https://parrotpilots.com/threads/altitude-limitation.12/
- parrotpilots, Galaxy Z Fold5, Android 13 and FreeFlight Pro: https://parrotpilots.com/threads/galaxy-zfold5-and-android-13-and-free-flight-pro.5486/
- Digital Trends, Parrot Disco review: https://www.digitaltrends.com/cool-tech/parrot-disco-review/
- FreeFlight Pro on the App Store (reviews): https://apps.apple.com/us/app/freeflight-pro/id889985763
- ArduPilot forum, Pushing a Parrot Disco to the limit: https://discuss.ardupilot.org/t/pushing-a-parrot-disco-to-the-limit/12171
- parrotpilots, FreeFlight Pro Android issue: https://parrotpilots.com/threads/freeflight-pro-android-issue.1192/
- Parrot firmware server, Disco 1.7.0 and 1.4.1: https://firmware.parrot.com/Drones/090e/1.7.0/ALL/disco_update.plf and https://firmware.parrot.com/Drones/090e/1.4.1/ALL/disco_update.plf
