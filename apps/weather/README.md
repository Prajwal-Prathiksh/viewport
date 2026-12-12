# Viewport weather

A hidden helper that gives the personal launcher (`com.viewport.tv`) live weather. The launcher has no
internet permission and never will; this app has `INTERNET` and nothing else, and hands the reading over through
a ContentProvider that only apps signed with the same key can read.

- No activity and nothing in the app grid; its icon shows only in Settings, Apps. No service, no boot receiver, no schedule, no location
  permission, no analytics, no accounts. It runs only when the launcher queries it.
- Package `com.viewport.weather`, plain Java, `minSdk` 26, no dependencies. About 16 KB.

## What it sends, and where

One host: **`https://api.open-meteo.com/v1/forecast`**, over HTTPS only (cleartext is off in
`network_security_config.xml`). Each request carries the latitude and longitude **rounded to 2 decimals** (about
1 km) and the fields asked for: nothing else. No key, no device or account identifier, no cookie; the
User-Agent is just `viewport-weather`. The coordinates come from the launcher's chosen city, never from the TV's
location or IP address.

```
https://api.open-meteo.com/v1/forecast?latitude=51.48&longitude=-0.01
  &current=temperature_2m,apparent_temperature,weather_code,is_day
  &hourly=temperature_2m,weather_code,is_day&forecast_hours=25
  &daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset
  &timezone=auto&forecast_days=7&temperature_unit=celsius
```

## The provider

`content://com.viewport.weather.provider/current?lat=51.477&lon=-0.005`, read permission
`com.viewport.weather.permission.READ_WEATHER` (`protectionLevel="signature"`).

| Column | Type | |
|---|---|---|
| `temp_c` | float | now, °C |
| `code` | int | WMO weather code |
| `high_c`, `low_c` | float | today's high and low, °C |
| `is_day` | int | 1 by day, 0 by night |
| `updated_at` | long | when it was fetched, epoch ms |
| `lat`, `lon` | double | the rounded coordinates the reading is for |

`content://com.viewport.weather.provider/forecast?lat=51.477&lon=-0.005`, same permission, serves the gallery's
weather level: the whole reply from the same request, for the next hours and days.

| Column | Type | |
|---|---|---|
| `json` | string | Open-Meteo's reply as received: `current`, `hourly`, `daily`, local times, °C |
| `updated_at` | long | when it was fetched, epoch ms |
| `lat`, `lon` | double | the rounded coordinates the reply is for |

A query on either path returns the cached data for that place at once, or no row. If there is none, or it is
older than 30 minutes, it starts **one** fetch in the background (10 s timeouts; after a failure, none for that
place for 5 minutes), then calls `notifyChange` on both paths so observers query again. Without `lat`/`lon` it
uses the last place asked for, else Greenwich, London (51.477, -0.005). One reading and its reply are cached, in
the app's own SharedPreferences, and they are never backed up.

## Build, install, uninstall

```sh
export JAVA_HOME=$(mise where java@temurin-17) ANDROID_HOME=$HOME/Android/Sdk PATH=$(mise where java@temurin-17)/bin:$PATH
./gradlew --no-daemon testDebugUnitTest lintDebug assembleRelease
adb -s <tv ip>:5555 install -r app/build/outputs/apk/release/app-release.apk
# TCL: TclAppBoot refuses to start the provider for another app without its auto-start app-op.
adb -s <tv ip>:5555 shell 'appops set com.viewport.weather AUTO_START allow; appops write-settings'
```

The release build is signed with the Viewport release key, like the launcher (see the main README, The signing
key): the signature permission only works when both are signed with the same key, so a debug build of either app
breaks the weather line. Install this app **before** the launcher build that requests
`READ_WEATHER` (or reinstall the launcher afterwards): Android grants a permission only if it is defined when the
requesting app is installed.

Uninstall: `adb -s <tv ip>:5555 uninstall com.viewport.weather`. That only removes this helper. The launcher then
hides its weather line again (no reading).

`adb shell content query` is refused by the signature permission (`uid 2000` is not the launcher); that is the
point. To check it by hand, build once with `readPermission`/`writePermission` removed from the manifest, query
it, and reinstall the normal build.

## Attribution

Weather data by [Open-Meteo.com](https://open-meteo.com/), licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
