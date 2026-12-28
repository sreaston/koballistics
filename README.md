# Koballistics

An Android app that estimates where an airsoft replica's BB will land, and shows it as a circle on a live
map. Fix your phone to the replica, and the circle moves as you tilt and turn. Sibling to
[Kobold Krhono](https://github.com/sreaston/kobold-krhono), and built by the same kobolds.

```text
 \\_____//    ^
<(  o o  )>   |
  \  "  /     |
   \vVv/      |
  /(===)\_____|
   d   b\_/>  |
```

## Using it

Needs Android 8 or newer, with a compass. A gyroscope makes the aim much steadier.

1. Fix the phone to the replica. By default its **top edge** should point at the target. If its **back**
   does, change that under **Settings**, **mounting**.
2. Hold the replica level and press **It is level now** in the same place.
3. Choose a preset at the bottom of the map. Add your own from that menu or from Settings, where presets
   can also be edited and deleted. The four to start with are only typical figures.
4. Switch **Wind** on to include it, in the US only.

Magnets and steel upset a phone's compass, and electric replicas have a motor full of magnets. Mount the
phone away from the motor, check the line on the map against something you can see, and set the
**heading trim** if it is off.

## How the landing point is worked out

The BB is flown in small steps as a 5.95 mm smooth sphere:

- **Muzzle speed** is converted to the BB's own weight at equal energy, if it was measured with 0.20 g.
- **Drag** uses Morrison's sphere correlation, and air density from the temperature and altitude in Settings.
- **Hop-up** lifts the BB by a share of its weight, set per preset, that falls as it slows.
- **Wind** is taken at the 10 m height stations report, and reduced nearer the ground by the one-seventh power law.

The circle covers being off by 1° of tilt, 3° of heading, or 3% of speed. It does not cover a poor GPS fix,
a disturbed compass, or wind that differs from the report. The ground is assumed flat, and the replica
upright rather than canted. If real BBs land short of the circle or past it, adjust **Drag factor** or hop-up.

It is an estimate for play. Never use it to decide whether a shot is safe.

## What it fetches

- Map tiles from [OpenStreetMap](https://www.openstreetmap.org/copyright), kept on the phone for use without a signal.
- With wind on, the latest observation from the nearest stations of the
  [US National Weather Service](https://www.weather.gov/documentation/services-web-api), or its hourly
  forecast if they have none. Your location is rounded to about a kilometre first.

Nothing else leaves the phone.

## Building

Needs JDK 17 or newer and the Android SDK (platform 36).

```bash
./gradlew :app:assembleDebug
```

```bash
./gradlew test
```

| Path | Contents |
|---|---|
| `core/` | Flight, map and compass arithmetic: plain Kotlin, no Android |
| `app/` | Sensors, location, weather, map and screens |

App tests save pictures of the screens to `app/build/screens/`.

## Credits

The typeface is VT323 by Peter Hull, under the [SIL Open Font License](licenses/VT323-OFL.txt).
Map data © OpenStreetMap contributors.
