# Data Acquisition

## Bus stops (NaPTAN)

The stop list comes from the DfT NaPTAN API:

```text
https://naptan.api.dft.gov.uk/v1/access-nodes?atcoAreaCodes=010,017,018,019,160,360,460,920&dataFormat=xml
```

The ~22 MB XML response is bundled **gzipped** in `app/src/main/assets/naptan.xml.gz` (~1.3 MB). On first launch the app decompresses it, parses each `<StopPoint>` with a streaming `XmlPullParser`, keeps only `Status="active"` stops with valid coordinates, and stores them in Room.

A weekly `WorkManager` job (`NaptanSyncWorker`, 7 days with a 12-hour flex window) downloads the same URL, computes a SHA-256 checksum of the downloaded XML, and compares it to the stored checksum. If the checksum is unchanged, nothing is re-imported; if it differs, the stops table is replaced atomically and the new checksum stored. A manual "Check for stop data updates" button in Settings runs the same check on demand.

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

The arrivals board refreshes every 30 seconds while a stop is open, and results are cached in Room. The widget reads only this cache.

## Live bus locations

For the lines present at the selected stop the app calls:

```text
https://jp-api.travelwest.info/api/idox/live-bus-locations/{lineName}
```

The response is a JSON object keyed by line name, with each vehicle carrying `vehicleID`, `latitude`, `longitude`, `lastUpdated`, `originAtcoCode` and `destinationAtcoCode`. Vehicles are drawn as markers on the detail screen's map.

## Refresh policy

| Data | Trigger | Mechanism |
| --- | --- | --- |
| NaPTAN stops | First launch, weekly, manual | `NaptanSyncWorker`, checksum comparison |
| RTI arrivals | Stop opened, every 30 s, manual | Repository + Room cache |
| Live buses | Alongside each arrivals refresh | Repository |
| Widget content | Worker every 15 min, config save, stop navigation | `WidgetRefreshWorker` → cache → `RemoteViews` |

Widgets never initiate network activity; they render the latest Room cache. This keeps widget updates fast and avoids duplicate requests when several widgets are present.
