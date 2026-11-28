# Data Acquisition

## Bus stops (NaPTAN)

The stop list comes from the DfT NaPTAN API:

```text
https://naptan.api.dft.gov.uk/v1/access-nodes?dataFormat=xml&atcoAreaCodes=010,017,018,019,160,360,460,920
```

The ~22 MB XML response is bundled **gzipped** in `app/src/main/assets/naptan.xml.gz` (~1.3 MB). On first launch the app decompresses it, parses each `<StopPoint>` with a streaming `XmlPullParser`, keeps only `Status="active"` stops with valid coordinates, and stores them in Room.

A configurable `WorkManager` job (`NaptanSyncWorker`; daily/weekly/monthly/yearly/never, default monthly) downloads the same URL, computes a SHA-256 checksum of the downloaded XML, and compares it to the stored checksum. If the checksum is unchanged, nothing is re-imported; if it differs, the stops table is replaced atomically and the new checksum stored. A manual "Check for stop data updates" button in Settings runs the same check on demand.

Favourites are keyed by AtcoCode in a separate table, so re-importing the stop list preserves them.

## Arrivals (RTI)

For a selected stop the app calls:

```text
https://jp-api.travelwest.info/api/idox/rti/stops/{atcoCode}
```

The response is a JSON object keyed by stop AtcoCode, containing an `rti` array and an optional `lineNotice`:

| Field | Use |
| --- | --- |
| `lineName` | Line badge |
| `headsign` | Destination text |
| `scheduledArrival` / `scheduledDeparture` | Scheduled time |
| `expectedArrival` / `expectedDeparture` | Live prediction (preferred for countdown) |
| `vehicleID` | Links the arrival to a live vehicle |
| `lineNotice` | Shown as a banner in the app only — never in the widget |

A bus is considered **late** when its expected time is more than 60 seconds after its scheduled time; late rows are shown in red in the app and in red text in the widget. Countdown uses the expected time when present, otherwise the scheduled time.

The arrivals board refreshes at the user-selected interval (default 5 min, or never) and on manual refresh; countdowns re-render every 10 s from cached timestamps. Results are cached in Room, and the widget reads only this cache.

## Live bus locations

For the lines present at the selected stop the app calls:

```text
https://jp-api.travelwest.info/api/idox/live-bus-locations/{lineName}
```

The response is a JSON object keyed by line name, with each vehicle carrying `vehicleID`, `latitude`, `longitude`, `lastUpdated`, `originAtcoCode` and `destinationAtcoCode`. Vehicles are drawn as markers on the detail screen's map.

## Route metadata

`bus_stops?atco_code=...&fields=...` gives `line_name_list` (route numbers) and `services_list`; `bus_services/?service_code=...` gives geometry and ordered stops. Both are cached in Room's `api_cache` for 24 h, and only stops visible in a list are fetched.

## Refresh policy

| Data | Trigger | Mechanism |
| --- | --- | --- |
| NaPTAN stops | First launch, weekly, manual | `NaptanSyncWorker`, checksum comparison |
| RTI arrivals | Stop opened, configured interval, manual | Repository + Room cache |
| Live buses | Alongside each arrivals refresh | Repository |
| Widget content | Worker every 15 min, config save, stop navigation | `WidgetRefreshWorker` → cache → `RemoteViews` |

Widgets never initiate network activity; they render the latest Room cache. This keeps widget updates fast and avoids duplicate requests when several widgets are present.
