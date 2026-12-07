#!/usr/bin/env python3
"""Fetch observed KSPCB/CPCB air temperatures for six Bengaluru stations.

OpenAQ API v3 requires OPENAQ_API_KEY. The key is read from the process
environment first, then from the project-root .env without printing it.

Default window: the latest 72 hours in Asia/Kolkata. Outputs are a Java
desktop CSV import and station metadata/provenance files. Availability varies
by station. This fetches air temperature, not surface temperature.

Example:
    python analysis/acquire_openaq_stations.py \
      --from 2024-05-05T10:10:00+05:30 \
      --to 2024-05-05T11:10:00+05:30
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

API_ROOT = "https://api.openaq.org/v3"
PROJECT_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_END = datetime.now(ZoneInfo("Asia/Kolkata")).replace(microsecond=0)
DEFAULT_START = DEFAULT_END - timedelta(days=3)
SOURCE_LABEL = "CSV"
PAGE_LIMIT = 1000


@dataclass(frozen=True)
class Station:
    location_id: int
    location_code: str
    role: str


STATIONS = (
    Station(6984, "OA6984", "reference_proxy"),
    Station(5644, "OA5644", "urban"),
    Station(3409388, "OA3409388", "urban"),
    Station(6975, "OA6975", "urban"),
    Station(5607, "OA5607", "urban"),
    Station(6973, "OA6973", "urban"),
)


def load_api_key() -> str:
    key = os.environ.get("OPENAQ_API_KEY", "").strip()
    if key:
        return key

    env_file = PROJECT_ROOT / ".env"
    if env_file.is_file():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            candidate = line.strip()
            if candidate.startswith("OPENAQ_API_KEY="):
                value = candidate.split("=", 1)[1].strip()
                if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
                    value = value[1:-1]
                if value:
                    return value
    raise RuntimeError(
        "OPENAQ_API_KEY is missing. Set it in the process environment or add it to the ignored project-root .env file."
    )


def parse_datetime(value: str, option: str) -> datetime:
    try:
        parsed = datetime.fromisoformat(value)
    except ValueError as exc:
        raise argparse.ArgumentTypeError(f"{option} must be an ISO-8601 datetime") from exc
    if parsed.tzinfo is None or parsed.utcoffset() is None:
        raise argparse.ArgumentTypeError(f"{option} must include a UTC offset")
    return parsed


def api_get(path: str, params: dict[str, Any], api_key: str) -> dict[str, Any]:
    query = urllib.parse.urlencode(params)
    request = urllib.request.Request(
        f"{API_ROOT}{path}?{query}",
        headers={
            "X-API-Key": api_key,
            "User-Agent": "urbanheat_map/1.0 (+https://github.com/sridharjrao07-bit/urbanheat_map)",
            "Accept": "application/json",
        },
    )
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                payload = json.loads(response.read().decode("utf-8"))
            if not isinstance(payload, dict):
                raise RuntimeError(f"Unexpected OpenAQ response for {path}")
            return payload
        except urllib.error.HTTPError as exc:
            if exc.code in (429, 500, 502, 503, 504) and attempt < 2:
                time.sleep(0.5 * (2**attempt))
                continue
            if exc.code == 401:
                raise RuntimeError("OpenAQ rejected OPENAQ_API_KEY (HTTP 401). Check the local key.") from exc
            raise RuntimeError(f"OpenAQ request failed with HTTP {exc.code} for {path}") from exc
        except urllib.error.URLError as exc:
            if attempt < 2:
                time.sleep(0.5 * (2**attempt))
                continue
            raise RuntimeError(f"Could not reach OpenAQ: {exc.reason}") from exc
    raise RuntimeError("OpenAQ request retry limit reached")


def result_rows(payload: dict[str, Any], endpoint: str) -> list[dict[str, Any]]:
    rows = payload.get("results")
    if not isinstance(rows, list):
        raise RuntimeError(f"OpenAQ response did not contain results for {endpoint}")
    return [row for row in rows if isinstance(row, dict)]


def paged_results(path: str, base_params: dict[str, Any], api_key: str) -> list[dict[str, Any]]:
    collected: list[dict[str, Any]] = []
    page = 1
    while True:
        payload = api_get(path, {**base_params, "limit": PAGE_LIMIT, "page": page}, api_key)
        rows = result_rows(payload, path)
        collected.extend(rows)
        meta = payload.get("meta", {})
        found = meta.get("found") if isinstance(meta, dict) else None
        if not rows or len(rows) < PAGE_LIMIT or (isinstance(found, int) and len(collected) >= found):
            return collected
        page += 1


def is_celsius_temperature(sensor: dict[str, Any]) -> bool:
    parameter = sensor.get("parameter")
    if not isinstance(parameter, dict):
        return False
    name = str(parameter.get("name", "")).strip().lower()
    display_name = str(parameter.get("displayName", "")).strip().lower()
    units = str(parameter.get("units", "")).strip().lower().replace("°", "")
    is_temperature = "temp" in name or "temp" in display_name
    return is_temperature and units in {"c", "degc", "celsius", "degree celsius", "degrees celsius"}


def station_location(station: Station, api_key: str) -> dict[str, Any]:
    payload = api_get(f"/locations/{station.location_id}", {}, api_key)
    rows = result_rows(payload, f"/locations/{station.location_id}")
    if not rows:
        raise RuntimeError(f"OpenAQ returned no metadata for location {station.location_id}")
    location = rows[0]
    coordinates = location.get("coordinates")
    if not isinstance(coordinates, dict):
        raise RuntimeError(f"OpenAQ location {station.location_id} has no coordinates")
    latitude = coordinates.get("latitude")
    longitude = coordinates.get("longitude")
    if not isinstance(latitude, (float, int)) or not isinstance(longitude, (float, int)):
        raise RuntimeError(f"OpenAQ location {station.location_id} has invalid coordinates")
    return {
        "location_id": station.location_id,
        "location_code": station.location_code,
        "station_role": station.role,
        "name": location.get("name", f"OpenAQ station {station.location_id}"),
        "latitude": latitude,
        "longitude": longitude,
        "timezone": location.get("timezone", "Asia/Kolkata"),
        "provider": (location.get("provider") or {}).get("name", "OpenAQ"),
        "owner": (location.get("owner") or {}).get("name", "Unknown"),
        "openaq_url": f"https://explore.openaq.org/locations/{station.location_id}",
    }


def station_sensors(station: Station, api_key: str) -> list[dict[str, Any]]:
    sensors = paged_results(
        f"/locations/{station.location_id}/sensors", {}, api_key
    )
    temperature_sensors = [sensor for sensor in sensors if is_celsius_temperature(sensor)]
    if not temperature_sensors:
        raise RuntimeError(
            f"Location {station.location_id} has no Celsius temperature sensor in OpenAQ metadata"
        )
    return temperature_sensors


def parse_measurement_time(row: dict[str, Any]) -> str | None:
    period = row.get("period")
    if isinstance(period, dict):
        start_record = period.get("datetimeFrom")
        end_record = period.get("datetimeTo")
        if isinstance(start_record, dict) and isinstance(end_record, dict):
            start_raw = start_record.get("local") or start_record.get("utc")
            end_raw = end_record.get("local") or end_record.get("utc")
            if isinstance(start_raw, str) and isinstance(end_raw, str):
                try:
                    start = datetime.fromisoformat(start_raw.replace("Z", "+00:00"))
                    end = datetime.fromisoformat(end_raw.replace("Z", "+00:00"))
                    if start.tzinfo is None:
                        start = start.replace(tzinfo=timezone.utc)
                    if end.tzinfo is None:
                        end = end.replace(tzinfo=timezone.utc)
                    # OpenAQ reports a period for interval measurements. Timestamp
                    # its midpoint so 15-minute means are compared symmetrically.
                    return (start + (end - start) / 2).isoformat(timespec="seconds")
                except ValueError:
                    return None

    # Some OpenAQ response variants expose a direct datetime object.
    date_time = row.get("datetime")
    if isinstance(date_time, dict):
        raw = date_time.get("local") or date_time.get("utc")
        if isinstance(raw, str):
            try:
                parsed = datetime.fromisoformat(raw.replace("Z", "+00:00"))
            except ValueError:
                return None
            if parsed.tzinfo is None:
                parsed = parsed.replace(tzinfo=timezone.utc)
            return parsed.isoformat(timespec="seconds")
    return None


def fetch_sensor_measurements(
    sensor_id: int, start: datetime, end: datetime, api_key: str
) -> list[dict[str, Any]]:
    return paged_results(
        f"/sensors/{sensor_id}/measurements",
        {
            "datetime_from": start.isoformat(timespec="seconds"),
            "datetime_to": end.isoformat(timespec="seconds"),
        },
        api_key,
    )


def write_csv(path: Path, header: list[str], rows: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="", encoding="utf-8") as output:
        writer = csv.DictWriter(output, fieldnames=header, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)


def collect(
    start: datetime, end: datetime, api_key: str
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], list[str]]:
    readings: list[dict[str, Any]] = []
    locations: list[dict[str, Any]] = []
    missing: list[str] = []

    for station in STATIONS:
        location = station_location(station, api_key)
        locations.append(location)
        sensors = station_sensors(station, api_key)
        by_timestamp: dict[str, dict[str, Any]] = {}
        for sensor in sensors:
            sensor_id = sensor.get("id")
            if not isinstance(sensor_id, int):
                continue
            metadata = sensor.get("parameter", {})
            for row in fetch_sensor_measurements(sensor_id, start, end, api_key):
                flag_info = row.get("flagInfo")
                if isinstance(flag_info, dict) and flag_info.get("hasFlags") is True:
                    continue
                timestamp = parse_measurement_time(row)
                value = row.get("value")
                if timestamp is None or not isinstance(value, (float, int)) or not math.isfinite(value):
                    continue
                by_timestamp[timestamp] = {
                    "location_code": station.location_code,
                    "recorded_at": timestamp,
                    "temperature_c": f"{float(value):.3f}",
                    "source": SOURCE_LABEL,
                    "openaq_location_id": station.location_id,
                    "openaq_sensor_id": sensor_id,
                    "sensor_name": sensor.get("name", "Temperature"),
                    "units": metadata.get("units", "c"),
                }
        station_rows = list(by_timestamp.values())
        if not station_rows:
            missing.append(f"{station.location_code} (OpenAQ #{station.location_id})")
        readings.extend(sorted(station_rows, key=lambda row: row["recorded_at"]))

    if not any(row["location_code"] == STATIONS[0].location_code for row in readings):
        raise RuntimeError("The Hebbal reference station returned no temperatures in this date window")
    if not any(row["location_code"] != STATIONS[0].location_code for row in readings):
        raise RuntimeError("No urban comparison station returned temperatures in this date window")
    return readings, locations, missing


def main() -> int:
    parser = argparse.ArgumentParser(description="Fetch real OpenAQ station temperatures for Bengaluru.")
    parser.add_argument("--from", dest="start", default=DEFAULT_START.isoformat(), help="ISO-8601 start with offset")
    parser.add_argument("--to", dest="end", default=DEFAULT_END.isoformat(), help="ISO-8601 end with offset")
    parser.add_argument(
        "--out",
        type=Path,
        default=PROJECT_ROOT / "data/real/openaq_station_readings.csv",
        help="App-import CSV path",
    )
    parser.add_argument(
        "--locations-out",
        type=Path,
        default=PROJECT_ROOT / "data/real/openaq_station_locations.csv",
        help="Station metadata CSV path; use it to register locations in the app",
    )
    parser.add_argument(
        "--provenance-out",
        type=Path,
        default=PROJECT_ROOT / "data/real/openaq_station_provenance.csv",
        help="Separate CSV with OpenAQ location/sensor IDs for source traceability",
    )
    args = parser.parse_args()
    try:
        start = parse_datetime(args.start, "--from")
        end = parse_datetime(args.end, "--to")
        if end <= start:
            raise argparse.ArgumentTypeError("--to must be later than --from")
        api_key = load_api_key()
        readings, locations, missing = collect(start, end, api_key)
        reading_header = ["location_code", "recorded_at", "temperature_c", "source"]
        provenance_header = [
            "location_code", "recorded_at", "openaq_location_id", "openaq_sensor_id",
            "sensor_name", "units",
        ]
        location_header = [
            "location_code", "location_id", "station_role", "name", "latitude",
            "longitude", "timezone", "provider", "owner", "openaq_url",
        ]
        write_csv(args.out, reading_header, readings)
        write_csv(args.locations_out, location_header, locations)
        write_csv(args.provenance_out, provenance_header, readings)
    except (argparse.ArgumentTypeError, RuntimeError, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    counts: dict[str, int] = {}
    for row in readings:
        counts[row["location_code"]] = counts.get(row["location_code"], 0) + 1
    print(f"OpenAQ window: {start.isoformat()} to {end.isoformat()}")
    print(f"Stations: {len(locations)}; readings: {len(readings)}; source label: {SOURCE_LABEL}")
    for location in locations:
        print(f"{location['location_code']} | {location['name']} | rows={counts.get(location['location_code'], 0)}")
    if missing:
        print("WARNING: no readings returned for: " + ", ".join(missing))
    reference_times = [
        datetime.fromisoformat(row["recorded_at"])
        for row in readings
        if row["location_code"] == STATIONS[0].location_code
    ]
    paired = 0
    for urban in (station for station in STATIONS if station.role == "urban"):
        urban_times = [
            datetime.fromisoformat(row["recorded_at"])
            for row in readings
            if row["location_code"] == urban.location_code
        ]
        paired += sum(
            1
            for urban_time in urban_times
            if reference_times
            and min(abs((urban_time - reference_time).total_seconds()) for reference_time in reference_times)
            <= 30 * 60
        )
    print(f"Urban readings with a Hebbal observation within 30 minutes: {paired}")
    print(f"App import CSV: {args.out} ({args.out.stat().st_size} bytes)")
    print(f"Station metadata: {args.locations_out} ({args.locations_out.stat().st_size} bytes)")
    print(f"Measurement provenance: {args.provenance_out} ({args.provenance_out.stat().st_size} bytes)")
    print("Air temperature only; do not label these values satellite LST.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
