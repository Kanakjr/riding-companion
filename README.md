# Riding companion

![A small round display in a black 3D printed mount, held in a hand. Next to it: My phone kept falling. So I built this.](docs/pictures/tour/hero.png)

**The next turn on your handlebar. Your phone in your pocket.** A small round display you can print and build yourself. It shows
your next turn, warns you before a bump you have hit before, wakes up with your motorcycle and goes to sleep with it.

[See it move](#see-it-move) · [Why I built it](#why-i-built-it) · [How it works](#how-it-works) · [Build one](#build-one) · [Print files](mount/print)

![Eight retro faces sliding by: tank stripes, a sunset, a race number, an old gauge and more](docs/pictures/tour/faces.gif)

> **Not on the road yet.** I haven't ridden with it. Bumps were simulated, and some strength estimates for the mount fall short, so
> have someone qualified check yours before a ride. [All the limits, in plain words](docs/LIMITS.md).

## See it move

<table>
<tr>
<td width="33%" valign="top"><img src="docs/pictures/tour/turn-countdown.gif" width="100%" alt="A right turn counts down from 320 metres while the ring empties, and a yellow Bump warning pops in"><br><b>One turn at a time</b><br>The ring empties as you get closer. A yellow "Bump" pops in before a spot that shook you last time.</td>
<td width="33%" valign="top"><img src="docs/pictures/tour/wake-and-sleep.gif" width="100%" alt="The screen lights up when the bike is switched on and goes dark when it is switched off"><br><b>It wakes with the bike</b><br>Power on, it's awake. Power off, it sleeps. There is nothing to charge, pair or remember.</td>
<td width="33%" valign="top"><img src="docs/pictures/tour/cards.gif" width="100%" alt="Four coloured cards: nearest petrol pump, way home, music, save this spot"><br><b>Four cards, four colours</b><br>Nearest pump, way home, your music, save this spot. You know the card before you read it.</td>
</tr>
</table>

<sub>These loops are drawn with the app's own shapes and letters, and sped up. Below, the real thing.</sub>

<table>
<tr>
<td width="33%"><img src="docs/pictures/photo-turn.jpg" width="100%" alt="The real display in a hand, showing a left turn in 560 metres"></td>
<td width="33%"><img src="docs/pictures/photo-bump-warning.jpg" width="100%" alt="The real display showing 430 metres and a yellow Bump warning"></td>
<td width="33%"><img src="docs/pictures/photo-save-spot.jpg" width="100%" alt="The real display showing the blue Save this spot card"></td>
</tr>
</table>

## Why I built it

![A silver Yamaha XSR 155 loaded with luggage, with green hills behind it](docs/pictures/tour/loaded-for-a-trip.jpg)

I travel a lot, and I do it on this. Navigation displays made for motorcycles are crazy expensive. A phone on the handlebar is easy,
but not really convenient, and then it falls. Mine has fallen a lot of times.

I wanted a third way: a small screen that shows me the next turn while my phone stays safe in my pocket. I had one rule. It has to be
hassle-free, because a clever gadget that needs looking after is just another chore.

I already had the screen. My old smartwatch has a bright round display, a motion sensor, Bluetooth and two real buttons. So I
gave it a new job.

## How it works

![Diagram: the phone app in your pocket sends the next turn over Bluetooth to the display on the handlebar, and the display sends back every bump it feels. Bike power wakes it up.](docs/pictures/tour/how-it-works.png)

- **Google Maps gives the turns.** Start navigation as usual, and the arrow, distance and road show up on the bar.
- **Streets work offline.** Between turns you see your own map, saved on the phone.
- **It learns your roads.** The motion sensor feels a jolt, filters out the engine and remembers the place.
- **It stays private.** No accounts, no servers, no analytics. Your rides stay on your phone.

[Everything it does](docs/FEATURES.md)

![The phone app on its ride screen, next to four displays in the printed mount: the next turn in 270 metres, offline streets with the route in red, a yellow Bump warning, and an XSR 155 main screen with retro stripes](docs/pictures/tour/phone-and-display.png)

The phone runs the ride, and the display shows the one thing you need right then. Drawn from the app's own design, with made-up streets.

## 22 hours, start to click

![Timeline from the idea at 1:52 AM to the first button click at 12:23 AM the next night](docs/pictures/tour/one-day.png)

An AI agent and I started at 1:52 AM. It drew three mounts in 3D, and I picked the one that looks like a little headlamp.

![Three mount designs named Bowl, Bridge and Cradle, with Bowl marked as the chosen one](docs/pictures/tour/three-mounts.png)

I measured the bike, printed the first parts, and they didn't fit.

![The display sitting on the first printed parts. The guess was 45.4 mm, the real size was 50.9 mm](docs/pictures/tour/the-miss.jpg)

So I measured again. While fixing it, I asked why it had to be so bulky. It didn't.

![The bulky first mount next to the slim one: 70 by 70 mm became 49 by 64 mm, and six printed parts became three](docs/pictures/tour/bulky-to-slim.png)

The last idea was springy pads for a thumb, so you can find the buttons without looking. At 12:23 AM I pressed one.
*Click.*

![The top cover with two springy thumb pads on the right side](docs/pictures/mount-thumb-buttons.jpg)

This is where it's meant to sit, drawn onto a photo of my handlebar. That's the next step.

![The companion drawn on top of the handlebar beside the speedometer](docs/pictures/tour/where-it-goes.jpg)

## Build one

![How the mount goes together: top cover, display, charger, bottom, lower clamp](docs/pictures/tour/exploded.png)

You need a Galaxy Watch 4 (44 mm), an Android phone, a charging puck, 5 V from the bike, four screws and about 89 g of black PETG.

1. **Print the mount.** Three parts, no supports, about 3 hours. [Print files](mount/print) and [settings](mount/README.md)
2. **Build the two apps.** One command. [Build and install](docs/BUILD.md#build-the-apps)
3. **Get your map.** Any region that OpenStreetMap covers. [Maps](docs/BUILD.md#maps-for-any-region)
4. **Put it together.** Nine steps, with checks before you ride. [Assembly](docs/BUILD.md#assemble-the-mount)

It's drawn for a 22.3 mm bar on a Yamaha XSR 155. To fit another bike, start from the [STEP files](mount/step).

![Failed printed parts, screws and a caliper on the desk around the finished companion](docs/pictures/tour/the-pile.jpg)

Everything that failed on the way is still on my desk. Each piece was cheap, quick and told me exactly what to fix.

## What is where

| Folder | What |
|---|---|
| [`mount/`](mount/README.md) | Print files, STEP files, design source, strength estimates |
| `phone/` | Phone app |
| `watch/` | Display app |
| `dial/` | The round dial, used by both apps |
| `maps/` | Offline streets and routing |
| `shared/` | Messages, turn wording, geometry, road roughness |
| `tools/` | `region.py` for a new map, `road.py` for raw road recordings |
| `design/` | Scripts that draw the cards and main screens (need Python, Pillow and Chrome on a Mac) |
| [`docs/`](docs) | [Features](docs/FEATURES.md), [build guide](docs/BUILD.md), [limits](docs/LIMITS.md), [all designs and photos](docs/PICTURES.md) |

## Credits and licences

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors. Maps by [Mapsforge](https://github.com/mapsforge/mapsforge), routing by
[BRouter](https://github.com/abrensch/brouter), letters in [Saira](https://github.com/Omnibus-Type/Saira). Details and licence texts: [THIRD_PARTY.md](THIRD_PARTY.md).

This project's own code, designs, print files and pictures are under the [MIT licence](LICENSE). Third-party parts keep their own licences.

Not connected with Google, Samsung or Yamaha. Their names are used only to say what this works with.
