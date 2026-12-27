# Handlebar mount

Holds a Galaxy Watch 4 (44 mm) and its charging puck on a 22.3 mm bar. About 50 x 64 mm from above.

> **Never on a moving bike.** The parts were printed and put together on a desk. The numbers below are computer estimates for a
> typical print, and some fail. Have someone qualified check the mount before it is used on a road.

![How it goes together](../docs/pictures/mount-exploded.jpg)

## Parts and their state

"Fitted" means put together with the watch on a desk. It does **not** mean fitted to a bike.

| Part | File in `print/` and `step/` | State |
|---|---|---|
| Bottom: seat, charger pocket, upper clamp half | `bottom` | **Printed and fitted** |
| Lower clamp half | `lower-clamp` | **Printed and fitted** |
| Plain top cover | `top-cover` | **Printed and fitted** |
| Top cover with two thumb buttons | `thumb-button-cover` | **Printed and fitted.** How well the buttons click has not been written down |
| Fit test pieces | only in `cad/slim/fit*.txt` | **Not printed**, as far as recorded. For checking the fit only, never for a bike |

Older, larger shape, replaced by the parts above. Its files are not included:

| Part | State |
|---|---|
| Test ring with two keys | Printed only. The keys did not fit the watch |
| Loose puck holder | Printed only. The charger fitted, the holder was too loose |
| Second keys and holder, clamp test, first body and cap | Not printed, as far as recorded |

## Printing

| Setting | Value |
|---|---|
| Printer | Bambu Lab A1, 0.4 mm nozzle |
| Material | Black PETG. Not PLA: it goes soft in the sun |
| Layers | 0.2 mm |
| Infill | 100 %, straight lines |
| Walls | 6 for the bottom and lower clamp, 5 for the covers |
| Supports | None |
| Temperatures | As on the spool |

| File | What | Time | PETG |
|---|---|---|---|
| `print/mount-three-parts.3mf` | Bottom, lower clamp, plain cover | 3 h 2 min | 89 g |
| `print/thumb-button-cover.3mf` | Cover with thumb buttons | 55 min | 18 g |

The 3MF files carry the walls, infill and "no supports". STL files are the same shapes, already the right way up, but carry no
settings, so set them yourself. The STEP files are for editing. They were made from the same source and match the
printed shapes to 0.1 % in volume. The spring arms in the charger pocket hang over a small gap: the first push frees them.

## Fit

- Measured: bar 22.3 mm, puck 29.3 x 9.1 mm, watch 11.9 mm thick with its sensor, 50.9 mm between ear tips.
- Read from photos, so less certain: ear heights (0.4 mm), the buttons (0.3 mm), the slope and bends of the bar, the room round it.
- The straight piece of bar must be at least 23 mm long. Check your own bike.
- Rubber on the bar must be soft (about 60 Shore A) and 1 mm thick. Printed TPU is too stiff.

**Thumb buttons.** The rear pad (three grooves) is Back, the front pad (one dimple) is Home. They press the watch's own buttons.
They are probably **out of reach from the throttle**, so use them when stopped. If a pad presses without being touched,
use the plain cover. If a pad does not click, stick thin tape on its nose. If it holds the button down, file the nose.

![Thumb buttons](../docs/pictures/mount-thumb-buttons.jpg)

## Strength estimates

"Factor" is how many times stronger than the load. "Wanted" is what we aimed for.

| Load | Factor | Wanted | |
|---|---|---|---|
| **One cover screw lost, 20 N, plain cover** | 0.58 | 3 | **FAILS** |
| **One cover screw lost, 20 N, thumb cover** | 0.59 | 3 | **FAILS** |
| **Knock along the bar** | 2.82 | 3 | **Just short** |
| Watch pushed out, 50 N, plain cover | 3.15 | 3 | Meets it |
| Watch pushed out, 50 N, thumb cover | 3.26 | 3 | Meets it |
| Charger spring arm, 4 N | 3.19 | 2 | Meets it |
| Thumb pad pressed, 6 N | 3.14 | 3 | Meets it, rough |
| Thumb pad pushed along, 9 N | 3.64 | 3 | Meets it |
| Thumb pad pulled out, 30 N | 2.23 | 2 | Meets it |
| Ridge between the pads, 20 N | 2.85 | 2 | Meets it |
| Pad shoved against its stop, 60 N | 3.27 | 2 | Meets it |
| Thumb leaning down on a pad, 30 N | no clear answer | 3 | **Unknown** |

The older shape **failed** three checks: a knock at 60 °C (1.82, wanted 3), ring screws at 100 N each (1.56, wanted 2) and its first
22 mm clamp (1.18, wanted 2). No hot knock result is recorded for the current shape, so expect it to be weak when hot too.

Not covered: vibration, wear, creep over a summer, slipping on the bar, cold, crashes. By hand sums a loosened clamp may move on a
hard knock, and the thumb pads may resonate at about 170 to 280 Hz, near engine speeds. A bad print can be several times weaker.

**Heat:** PETG goes soft at about 70 to 80 °C, and black plastic in the sun may reach 60 to 80 °C. Don't leave the watch on a parked
bike, and don't lean on or pull a hot mount.

**If one clamp bolt is lost, the mount comes off.** Use lock nuts, mark the screws and look at them before every ride.

## Design source

`cad/slim/` is the whole design as text: every part, size and reason. `cad/thumb-top/` holds only what differs for the thumb button cover: copy
its files over a copy of `slim/`. The format is Partdown, which few programs read, so use the STEP files with other CAD programs.
The `*.test.txt` files are the loads behind the table.
