# Riding companion

A small round display for a motorcycle handlebar. It shows the next turn, the streets around you and a warning before
a bump you have hit before. An old Galaxy Watch 4 is the screen, your Android phone does the work, and a 3D printed
mount holds it on the bar and charges it.

![The display in its printed mount](docs/pictures/photo-in-hand.jpg)

> **Never ridden.** Everything here was tried at a desk and on emulators. The mount has not been on a moving bike, bumps
> were only simulated, and some of the mount's strength checks **fail**. Read [Limits](#limits) before you build it, and have
> someone qualified check the mount before it goes on a road.

## Why

Bike navigation displays are very expensive. The usual way out, a phone on the bar, is awkward and keeps falling. An old
smartwatch is small, bright and already has Bluetooth. So the phone stays in your pocket and the bar
gets a display that shows one thing at a time.

## What it does

![Display screens](docs/pictures/design-display.png)

**Navigation**
- Start navigation in Google Maps as usual. The phone app reads its notification and the display shows the arrow, distance and road.
- Between turns it shows your own offline street map. It goes back to the arrow close to the turn (300 m, can be changed).
- If the ride starts from this app, a red line shows our own route. It appears only while it matches Google's turns. Google always wins.

**Between rides**
- Opens by itself when the bike powers the charger, and sleeps when the power goes.
- Eight still main screens and one with pulse rings. Swipe the round screen on the phone to change it.
- Cards on the display's Back button: nearest petrol pump, way home, music, save this spot.
- Remembers where you parked and how far you have ridden since fuel.

**The road**
- Feels the road with the display's motion sensor, with the engine's own vibration filtered out, and draws rough stretches on a map.
- Warns "Bump" about 6 seconds ahead (45 m at least) where an earlier ride felt one, on the same road in the same direction.

**The Back button**

| Press | While navigating | On the main screen |
|---|---|---|
| Once | Map or arrow | Next card |
| Twice | Cards about the ride | Do what the card is for |
| Three times | Mark a bad spot | Mark a bad spot |

**Private by design.** No accounts, no servers, no analytics. Rides, places and location stay on the phone. The phone uses the
internet only to download maps and to open a Google Maps link you share with it. The display app has no internet permission.

More pictures: [designs and photos](docs/PICTURES.md).

## Parts

| Part | Notes |
|---|---|
| Samsung Galaxy Watch 4, 44 mm (SM-R870) | The only display tested. The mount fits only this size |
| Android phone, Android 12 or newer | Tested on one Pixel |
| Watch charging puck with cable | The pocket is for a 29.3 mm wide, 9.1 mm high puck. Measure yours |
| 12 V to 5 V converter, fused and sealed | On a feed that goes off with the ignition. Not tested here |
| Printed parts, about 89 g of black PETG | See [mount/](mount/README.md) |
| 2 x M5x40 countersunk screws and M5 nuts | Clamp. Lock nuts are better |
| 2 x M4x25 countersunk screws and M4 nuts | Top cover |
| 1 mm rubber strip (EPDM, about 60 Shore A), 23 mm wide | Between clamp and bar |
| 4 mm soft silicone sponge, 0.5 mm silicone tape, a cable tie | Under the puck, under the cover's lip, on the cable |

The clamp is drawn for a 22.3 mm bar on a Yamaha XSR 155.

## Build the apps

You need JDK 17 and the Android SDK with platform 35. Tell the build where they are (these paths are examples):

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
```

Then, in this folder:

```bash
./gradlew :shared:test :maps:test :phone:assembleDebug :watch:assembleRelease
```

The first run downloads Gradle 8.11.1 and the build tools. If you already have Gradle 8.11.1, `gradle` works in place of `./gradlew`.

Without internet, and with the build tools already in Gradle's cache, add this. It leaves out only Android's lint check,
which is a separate download:

```bash
gradle --offline -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease :shared:test :maps:test :phone:assembleDebug :watch:assembleRelease
```

You get `phone/build/outputs/apk/debug/phone-debug.apk` and `watch/build/outputs/apk/release/watch-release.apk`. Both are signed with
your own debug key, which is fine for your own devices and not for a store. Use the display's release build: the debug one runs hot.

Four map tests need real map files. They are skipped unless you name a folder with `western-zone.map` and `E70_N15.rd5`:

```bash
BIKE_MAPS=/path/to/folder ./gradlew :maps:test
```

## Install

Turn on developer options and USB or wireless debugging on both devices, connect them with `adb`, then:

```bash
adb -s PHONE install -r phone/build/outputs/apk/debug/phone-debug.apk
adb -s DISPLAY install -r watch/build/outputs/apk/release/watch-release.apk
adb -s DISPLAY shell cmd package compile -m speed -f bike.companion.watch
```

`PHONE` and `DISPLAY` are the names from `adb devices`. Turn wireless debugging off again when you are done.

Open the app on both. The phone's setup page lists what is missing. When both say they are linked, press **Show a demo turn** in the Display tab.
That needs the Western India map. Without it, use **Send fake turn** under Tests at the bottom of the same tab.

## Permissions

**Phone**

| Permission | Why |
|---|---|
| Nearby devices (Bluetooth) | The link to the display |
| Notification access | Reads Google Maps' turns, and the song that is playing. Other apps' notifications are ignored. If Android calls it restricted: app info > three dots > Allow restricted settings |
| Location | Moves the map. "Allow all the time" lets a ride be followed without opening the app |
| Notifications | Keeps the link running |
| Start after restart | The link comes back by itself. The map needs the app opened once |
| Internet | Map downloads, and Google Maps links you share |

**Display**

| Permission | Why |
|---|---|
| Nearby devices (Bluetooth) | The link to the phone |
| Notifications | Keeps the link running |
| Display over apps | Opens by itself when power comes. If the watch has no such screen, use the first command below |
| Change secure settings, optional | Turns on the watch's power saving when the bike is off. Second command |

```bash
adb -s DISPLAY shell appops set bike.companion.watch SYSTEM_ALERT_WINDOW allow
```
```bash
adb -s DISPLAY shell pm grant bike.companion.watch android.permission.WRITE_SECURE_SETTINGS
```

To undo: the first with `default` in place of `allow`, the second with `revoke` in place of `grant`.

## Maps for any region

The app lists the six Mapsforge maps of India, because that is where it was made. To add yours:

1. Download your map from [download.mapsforge.org/maps/v5](https://download.mapsforge.org/maps/v5/), for example `europe/andorra.map`.
2. Print its line: `python3 tools/region.py andorra.map "Andorra" europe`
3. Paste the line into `regions` in [Maps.kt](phone/src/main/kotlin/bike/phone/Maps.kt) and build again.
4. In the app: Maps tab, **Get the map for where I am**, on Wi-Fi.

The road files for routing come from [brouter.de](https://brouter.de/brouter/segments4/) and cover the world. The app works out
their names. Without a map everything still works except the streets, the red line, the pump card and the way home.
Turns are read as English, so set Google Maps to English. Petrol pump names are filtered with Indian gas brands in mind.

The demo turn and demo rides use real streets in Mumbai, so they need the Western India map. For another city change the spots at the top of
[Demo.kt](phone/src/main/kotlin/bike/phone/Demo.kt).

## Assemble the mount

Printing, settings and strength numbers are in [mount/README.md](mount/README.md). In short:

1. Print the three parts in black PETG. For thumb buttons, print the other top cover.
2. Lay the cable in, put the sponge in the pocket, press the puck in on top. Leave a little slack, then tie the cable to the chin.
3. Slide the nuts into their slots. Place the watch without its strap, ears in the notches, buttons on the right.
4. Put silicone tape on the cover's lip. Fit the cover with two M4 screws, only until snug. The first time, each screw breaks through a thin closed layer.
5. **On a bench,** check that the watch charges, both buttons click and nothing holds a button down.
6. Wrap the bar with rubber and clamp the mount with the two M5 screws, evenly, until the halves just touch.
7. Turn the bar from lock to lock. Nothing may touch the tank, cables, brake hose or switches, and the throttle must snap back freely.
8. With the bike parked, step through the engine's range. If a thumb button presses itself, use the plain cover.
9. Ask a mechanic to look at it before the first ride.

## Limits

**Not proven**
- **Never ridden.** No kilometre has been done with it. The mount has been held in a hand and on a desk only.
- **Bumps are simulated.** The numbers that decide what a bump is are first guesses and need real rides.
- The red line, the moving map, vibration, rain and sun are all untested on a bike.
- Tested with one Galaxy Watch 4 and one Pixel.

**Heat**
- At 45 °C the display vibrates, warns and rests its screen. **It does not stop the charging.** Unplug it yourself.
- PETG goes soft at about 70 to 80 °C, and a black part in the sun may reach 60 to 80 °C. Do not leave it on a parked bike in the sun.
- Warm plastic slowly gives way, so the clamp loosens. Check and re-tighten it often.

**Strength checks that fail or fall short** (computer estimates, not tests)
- One of the two cover screws lost: **fails** (0.58 to 0.59, wanted 3). The watch can come out.
- A knock along the bar: just short (2.82, wanted 3).
- The older, larger shape **failed** a knock at 60 °C (1.82, wanted 3). No hot result is recorded for the current shape.
- One clamp bolt lost: the mount comes off. A hard knock may turn a clamp that has loosened.
- Vibration and wear over time are not covered at all.

**Software**
- The Bluetooth link has no pairing or password. Someone nearby who knows the app could read the turns.
- It depends on the wording of Google Maps' notification. An update to Maps can break it.
- It is not a safety device. Set it up before you ride and look at the road.
- A long press or many presses of the Home button can start an assistant or an SOS call on the watch. Check those settings.

## What is where

| Folder | What |
|---|---|
| `phone/` | Phone app |
| `watch/` | Display app |
| `dial/` | The round dial, used by both apps |
| `maps/` | Offline streets and routing |
| `shared/` | Messages, turn wording, geometry, road roughness |
| `tools/` | `region.py` for a new map, `road.py` for raw road recordings |
| `design/` | Scripts that draw the cards and main screens (need Python, Pillow and Chrome on a Mac) |
| `mount/` | Print files, STEP, design source |
| `docs/` | Pictures |

## Credits and licences

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors. Maps by [Mapsforge](https://github.com/mapsforge/mapsforge), routing by
[BRouter](https://github.com/abrensch/brouter), letters in [Saira](https://github.com/Omnibus-Type/Saira). Details and licence texts: [THIRD_PARTY.md](THIRD_PARTY.md).

This project's own code, designs, print files and pictures are under the [MIT licence](LICENSE). Third-party parts keep their own licences.

Not connected with Google, Samsung or Yamaha. Their names are used only to say what this works with.
