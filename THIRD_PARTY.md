# Other people's work

This project's own code, designs, print files, icons and pictures are under the [MIT licence](LICENSE). The parts below belong to others and keep
their own licences.

## In this repository

| What | Where | Licence |
|---|---|---|
| Mapsforge 0.25.0 (core, map reader, datastore), [source](https://github.com/mapsforge/mapsforge/tree/0.25.0) | `maps/libs/mapsforge-*.jar`, and inside the phone app | LGPL-3.0, with the project's own waiver of sections 4(d) and 4(e). [LGPL](licenses/LGPL-3.0.txt), [GPL](licenses/GPL-3.0.txt) |
| BRouter 1.7.11, [source](https://github.com/abrensch/brouter/tree/v1.7.11) | `maps/libs/brouter-1.7.11.jar`, and inside the phone app | MIT. [Text](licenses/BRouter-MIT.txt) |
| BRouter's `lookups.dat` and car profile | `phone/src/main/assets/brouter/` | MIT, as above |
| Saira, bold and semibold, © 2016 The Saira Project Authors | `dial/assets/`, and inside both apps | SIL OFL 1.1, reserved font name "Saira". [Text](licenses/Saira-OFL-1.1.txt) |
| Gradle wrapper | `gradlew`, `gradle/wrapper/` | Apache-2.0. [Text](licenses/Apache-2.0.txt) |

Changes: the four jars are trimmed to the packages used here. The classes inside are not changed. `moto.brf` is BRouter's `car-vario.brf`
with a lower top speed (70), less weight (220 kg) and motorways avoided.

To use another Mapsforge version, replace its jars in `maps/libs` and build again.

## Downloaded by the build

| What | Used for | Licence |
|---|---|---|
| Kotlin 2.0.21 standard library, JetBrains annotations | Inside both apps | Apache-2.0. [Text](licenses/Apache-2.0.txt) |
| Android Gradle plugin 8.7.2, Kotlin Gradle plugin 2.0.21, Gradle 8.11.1 | Building | Apache-2.0 |
| JUnit 4.13.2 | Tests | EPL-1.0. [Text](licenses/JUnit-EPL-1.0.txt) |
| Hamcrest 1.3 | Tests | BSD. [Text](licenses/Hamcrest-BSD.txt) |

The Android SDK has its own terms from Google.

## Downloaded by the app

| What | From | Licence |
|---|---|---|
| Street maps | download.mapsforge.org | Made from OpenStreetMap, © OpenStreetMap contributors, [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/) |
| Road files for routing | brouter.de | Made from OpenStreetMap, ODbL 1.0, as above. BRouter's files may also use height data |

No map data is in this repository.

## Icons and pictures

The icons are simple line drawings made for this project. `design-first-looks.png` also shows letters in Barlow Condensed and Figtree
and the pictures in `docs/pictures/tour/` show letters in Inter
(all SIL OFL 1.1). Those fonts are not in this repository.
