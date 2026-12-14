# Bench checklist (app 0.4.3)

The app was built and tested against the fake SkyController 2 and Disco
(firmware 1.7.1 for the Disco, 1.0.9 for the controller). This list is
what only the real hardware can tell. It extends the risk
review in `NOTES.md` section 29 (task T8.6) with what was built since.

Note that section 29's "the app sends no flight command" is no longer
true: a flight plan start takes off, and the Disco settings, Wi-Fi
country and RC receiver screens write to the Disco.

Mark each line ok, failed (with what happened) or skipped, and bring
the results back for `NOTES.md`.

The first bench (2026-12-13, app 0.4.1, propeller off, indoors) is in
`NOTES.md`, "Bench with the real Disco, part A". Its lines are ticked
below, with its date. A line ticked then but changed since says what to
check again. Unticked lines are still to do.

FreeFlight is not needed: the app has the settings, the calibrations and
the media that FreeFlight had.

## 0. Before

- [x] **Remove the propeller.** It stays off for all of part A.
  (2026-12-13)
- [ ] Install `out/disco-fpv-0.4.3.apk`. It is signed with the same key
  as the earlier versions, so it updates in place and keeps the settings
  and plans.
- [ ] Open Disco settings in the app and write down the geofence, the
  return home altitude and delay. Part A changes some.
- [ ] Work outdoors with a clear sky, so both the Disco and the phone get
  a GPS fix.
- [x] Record logcat for the whole session. (2026-12-13) The phone's USB port is taken
  by the controller, so use wireless debugging:
  `adb connect <phone>:<port>`, then `adb logcat -v time > bench.log`.
- [ ] Turn on Do Not Disturb on the phone.

## A. On the bench, propeller off

### Connection and video (section 29, steps 2, 5, 6)

- [x] The controller is plugged in and the app is chosen as its default
  app: it connects, with no crash on this Android version (T8.1).
  (2026-12-13, Fairphone 5, Android 15)
- [x] Video shows in the flight view and in the headset view.
  (2026-12-13, with head tracking and the recentre button)
- [ ] The firmware versions on screen are the Disco's 1.7.1 and the
  controller's.
- [x] Telemetry: battery, GPS and alarms make sense. (2026-12-13: the
  batteries, link, free storage, satellites and tilt showed; the PITOT
  warning came from the Disco, which asked for a pitot calibration)
- [ ] Calibration (Disco settings, Calibrate the sensors): the airspeed sensor
  (hold the Disco vertical, nose up, 5 s), the Disco's compass (three
  axes), the level on a flat surface, the controller's compass. Note what
  each step reports, and whether the PITOT warning goes away. (The
  calibration screen was added after the first bench, for this warning.)
- [x] Pull and replug the cable 5 times. The video comes back each time,
  and the HUD flags the outage. (2026-12-13: the link came back each
  time. Whether the HUD flagged it was not noted)
- [x] Move the tilt slider through its range. The horizon and the TILT
  value match the picture. (2026-12-13, also in the headset view with
  head tracking on. The centre target hid too early; fixed in 0.4.2)
- [ ] HUD: Wi-Fi signal, recording time or free storage, battery to get
  home. (2026-12-13: the link and free storage showed. The battery to
  get home needs a flight, part B)
- [ ] logcat: look for acknowledgement retries, the lag FreeFlight has
  (risk 7).

### The controller and the app (section 29, steps 3, 4; T8.3)

- [ ] Unplug the phone, then force stop the app. In both cases the
  controller still flies the Disco. The surfaces do not move with the
  sticks on the ground (seen 2026-12-13), so this needs a flight
  (part B).
- [ ] With the app in front: the take-off/land, return home, loiter and
  record buttons act on the Disco, and the map, HUD and recenter buttons
  work. (2026-12-13: record, photo and recentre worked; the others are
  still to check)
- [ ] Kill the app. Those buttons go back to their normal actions (the
  button grabs are released).
- [ ] If the controller's mapping was ever changed: no flight action is
  taken over by the app.

### Disco settings, Wi-Fi (T9.1, T9.2)

- [ ] Each setting the app shows makes sense: geofence, maximum altitude
  and distance, return home delay and home type, circling direction and
  altitude.
- [ ] Change one value, reconnect, and check it stayed. Then put it
  back.
- [ ] Wi-Fi country and outdoor mode: the Disco's Wi-Fi restarts and the
  app reconnects. Leave it set to what your regulation allows.

### Media (T9.6)

- [ ] Record a short video (B) and take a photo (A) from the controller.
  The HUD shows the red REC dot, then PHOTO. Both show in Photos and
  videos. (2026-12-13: both listed in the media screen, but the HUD
  showed nothing. The REC time and PHOTO were added in 0.4.2: check
  them)
- [ ] Download them to the gallery, cancel one download partway, then
  delete one.

### Flight plans (T9.8): upload and start, propeller off

Build the plans in the app at the bench. The **first waypoint must be
within 500 m** of the Disco, or the app asks first, and everything must
stay **within 2 km** and inside the flying zone.

- [ ] Plan "Bench all steps": 3 waypoints, 80 to 100 m high. Waypoint 1:
  speed 15 and start the video. Waypoint 2: circle 30 s and take photos
  every 2 s. Waypoint 3: stop the photos and the video. End: return home.
- [ ] Upload and start (landed). Expected: "Uploading the plan to the
  Disco…", then the start, then the motor spins up for the take-off.
  **Stop it** at once, as you would with the controller. What to note:
  - [ ] whether "The Disco refused the plan file." appears. If it
    does, remove the steps one at a time (speed first, then the photos,
    then circling) to find which one the firmware rejects;
  - [ ] what the controller and the app show next, and how the plan
    stops on the ground.
- [ ] The same with a plan using only plain waypoints, as a control.
- [ ] A waypoint beyond the flying zone: the app refuses it ("beyond its
  flying zone"). With the zone's distance check turned off in Disco
  settings, check whether the Disco itself refuses it ("The Disco
  refused: a waypoint is beyond its flying zone.").
- [ ] With no Disco GPS fix yet (just after power on), the start is
  refused: "The Disco has no GPS position yet".
- [ ] The Disco's waypoint limit: a plan with many waypoints (the app
  allows up to 200 steps). Upload it and note whether the Disco refuses
  it, and from what count. Unknown so far; it is in the firmware but not
  found yet.
- [ ] "If the link is lost": set it to "go on with the plan", reconnect,
  and check it reads back the same. Then set it back to "return home".
  Its behaviour in flight is for part B.

### RC transmitter (T8.8 step 5), only if a receiver is wired

- [ ] The receiver shows on the RC transmitter screen, and the channel
  bars move with the sticks.
- [ ] Calibrate. Then the take control switch: who wins between the RC
  and the controller, and what the controller's sticks do then.
- [ ] Turn the radio off: the receiver is shown lost, and the surfaces
  follow the controller again.
- [ ] Is the Wi-Fi link quality affected with the radio on?

### Soak (section 29, step 7; T8.5)

- [ ] 30 minutes in the headset view, the Disco on, propeller off. Log
  the phone's temperature and battery
  (`adb shell dumpsys thermalservice`, `adb shell dumpsys battery`).
- [ ] Video latency on the real link: film the phone's screen next to a
  clock that the Disco's camera is also filming.

### The new HUD (next version, after 0.4.3)

- [ ] Classic, minimal and jet fighter: the icons and values are easy to
  read over the real video, outdoors and in the headset.
- [ ] The battery gauge's colours and the tick for the way home make
  sense next to the percentage.
- [ ] Turn the controller's right wheel: the exposure changes on the
  video, and "+0.3 EV" shows for 2 s at the bottom of the HUD.
- [ ] Warnings show as coloured pills in the middle and do not hide the
  centre of the picture.
- [ ] Connect the Disco from Visible Discos: the main screen shows it on
  one line, CONNECTED, not twice (the DISCO-007377 double line). The
  old second line goes away by itself.

### Not on the bench

- Firmware update through the controller: the Disco already runs 1.7.1,
  the last version, so only test it if you want to reinstall 1.7.1. It
  takes long over USB 2.0, and the Disco must stay powered.

## B. First flights (propeller on, line of sight, a spotter)

1. [ ] Flight view, head tracking off. Loiter and return home from the
   controller. Check the HUD's wind and battery to get home against what
   you feel and see.
2. [ ] After landing: the flight is in the app's flight list, and the
   GPX export opens in a map app.
3. [ ] Then the headset, put on at altitude while loitering. Rehearse a
   video loss: headset off, line of sight. Turn head tracking on last.

### Flight plans in the air

Start with a short plan close by, everything in sight, the thumbs on the
sticks.

4. [ ] Plain waypoints, end "circle there". Then take over with the
   sticks. Check: the app counts the waypoints ("1 of 3 waypoints
   done"), and the sticks take back control.
5. [ ] Speed: waypoint 1 at 15 m/s, waypoint 2 at 10 m/s. Is the change
   visible in the HUD's speed, which is the ground speed type Parrot
   documents? Note the lowest and highest speeds the Disco keeps.
6. [ ] Circling: 30 s at a waypoint. Does the Disco circle there for
   about that long, and with what radius?
7. [ ] Photos every 2 s between two waypoints, then stopped. Count the
   photos in the Disco's storage against the time between those waypoints.
   Video start and stop at waypoints.
8. [ ] End "return home" and end "land": what the Disco does at the end.
9. [ ] Pause and resume in flight.
10. [ ] Link loss during a plan, only at a safe height in plain sight:
    switch the controller off for a few seconds with "go on with the
    plan", then again with "return home".

## Afterwards

- [ ] Keep `bench.log` (on the computer that ran logcat) out of the
  repository; bring a summary and the lines around anything that failed.
