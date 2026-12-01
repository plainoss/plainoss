#!/usr/bin/env python3
"""Feed a simulated drive to an Android emulator's GPS, once per second.

Usage: python3 -I tools/drive_sim.py [--serial emulator-5554] [--cruise 110] [--loops 1]
                                     [--stop-after SECONDS] [--tunnel]

The drive pulls away, accelerates to the cruise speed (km/h) with a little noise,
slows to a second cruise, brakes to a stop at a light and waits, then repeats.
With --tunnel, fixes stop for 20 s in the middle of the first cruise.
Positions move along a gently curving road from Zurich main station, so trip
distance, heading and the speed shown in the app can be checked against the
printed values. Each fix is sent as NMEA through `adb emu geo nmea`: $GPGGA (position,
satellites, HDOP, altitude) and $GPRMC (speed over ground and course), so the app also
gets a bearing for the heading readouts, followed by the same fix as `geo fix` so the
emulator's own once-a-second repeat carries the current position and speed.
Note: the emulator's GNSS HAL reports every fix with a 30° bearing accuracy, which the
app treats as too coarse for a heading (it needs 20° or better), so headings stay dimmed
on the emulator; verify them on a real device.
"""

import argparse
import datetime
import math
import os
import random
import subprocess
import sys
import time

EARTH_RADIUS_M = 6_371_008.8


def profile(cruise_kmh: float) -> list[tuple[float, float]]:
    """(duration s, target km/h) segments of one loop."""
    return [
        (4, 0),  # waiting at the start
        (14, cruise_kmh * 0.55),  # pull away
        (10, cruise_kmh),  # accelerate
        (30, cruise_kmh),  # cruise
        (10, cruise_kmh * 0.85),  # ease off
        (20, cruise_kmh * 0.85),
        (12, 0),  # brake for a light
        (12, 0),  # stopped
    ]


def advance(lat: float, lon: float, bearing_deg: float, dist_m: float) -> tuple[float, float]:
    d = dist_m / EARTH_RADIUS_M
    b = math.radians(bearing_deg)
    p1, l1 = math.radians(lat), math.radians(lon)
    p2 = math.asin(math.sin(p1) * math.cos(d) + math.cos(p1) * math.sin(d) * math.cos(b))
    l2 = l1 + math.atan2(math.sin(b) * math.sin(d) * math.cos(p1), math.cos(d) - math.sin(p1) * math.sin(p2))
    return math.degrees(p2), math.degrees(l2)


def nmea(body: str) -> str:
    """Wraps a sentence body with $ and its XOR checksum."""
    checksum = 0
    for char in body:
        checksum ^= ord(char)
    return f"${body}*{checksum:02X}"


def nmea_coord(value: float, degree_digits: int, positive: str, negative: str) -> tuple[str, str]:
    """Decimal degrees as NMEA (d)ddmm.mmmm plus hemisphere."""
    hemisphere = positive if value >= 0 else negative
    value = abs(value)
    degrees = int(value)
    minutes = (value - degrees) * 60
    return f"{degrees:0{degree_digits}d}{minutes:07.4f}", hemisphere


def fix_sentences(when: datetime.datetime, lat: float, lon: float, alt: float, knots: float,
                  course: float, sats: int, hdop: float) -> list[str]:
    """
    $GPGGA then $GPRMC for one fix. The emulator's GNSS HAL (goldfish GnssHwListener) only
    reads whole-second times and an RMC with the magnetic variation filled in; it takes the
    altitude from GGA and reports the fix (with speed and course) on RMC.
    """
    clock = when.strftime("%H%M%S")
    date = when.strftime("%d%m%y")
    la, ns = nmea_coord(lat, 2, "N", "S")
    lo, ew = nmea_coord(lon, 3, "E", "W")
    gga = f"GPGGA,{clock},{la},{ns},{lo},{ew},1,{sats:02d},{hdop:.1f},{alt:.1f},M,47.4,M,,"
    rmc = f"GPRMC,{clock},A,{la},{ns},{lo},{ew},{knots:.2f},{course:.1f},{date},0.0,E"
    return [nmea(gga), nmea(rmc)]


def adb() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.path.expanduser("~/Library/Android/sdk")
    candidate = os.path.join(sdk, "platform-tools", "adb")
    return candidate if os.path.exists(candidate) else "adb"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", default="emulator-5554")
    parser.add_argument("--cruise", type=float, default=110.0, help="cruise speed in km/h")
    parser.add_argument("--loops", type=int, default=1)
    parser.add_argument("--stop-after", type=float, default=0, help="stop after this many seconds")
    parser.add_argument("--tunnel", action="store_true", help="drop fixes for 20 s during the first cruise")
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()

    rng = random.Random(args.seed)
    lat, lon, alt, bearing = 47.3779, 8.5403, 408.0, 20.0
    speed = 0.0
    distance = 0.0
    t = 0
    started = time.monotonic()
    tool = adb()
    for loop in range(args.loops):
        for duration, target in profile(args.cruise):
            ramp_from = speed
            for i in range(int(duration)):
                fraction = (i + 1) / duration
                speed = ramp_from + (target - ramp_from) * min(1.0, fraction * 1.6)
                noisy = max(0.0, speed + (rng.uniform(-1.5, 1.5) if speed > 5 else 0.0))
                mps = noisy / 3.6
                bearing = (bearing + rng.uniform(-1.2, 1.2) + 0.15) % 360
                lat, lon = advance(lat, lon, bearing, mps)
                alt += rng.uniform(-0.3, 0.3)
                distance += mps
                t += 1
                in_tunnel = args.tunnel and loop == 0 and 40 <= t < 60
                if not in_tunnel:
                    knots = noisy / 1.852
                    when = datetime.datetime.now(datetime.timezone.utc)
                    commands = [["geo", "nmea", sentence] for sentence in fix_sentences(when, lat, lon, alt, knots, bearing, 9, 0.9)]
                    # The emulator repeats its own last "geo fix" every second (bearing 0), so keep
                    # that in step too; the HAL takes at most one fix per second, usually ours.
                    commands.append(["geo", "fix", f"{lon:.7f}", f"{lat:.7f}", f"{alt:.1f}", "9", f"{knots:.2f}"])
                    for command in commands:
                        subprocess.run(
                            [tool, "-s", args.serial, "emu", *command],
                            check=True, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                        )
                status = "tunnel" if in_tunnel else "fix"
                print(f"t={t:4d}s {status:6s} {noisy:6.1f} km/h  dist {distance / 1000:6.3f} km  heading {bearing:5.1f}°", flush=True)
                if args.stop_after and time.monotonic() - started >= args.stop_after:
                    return 0
                next_tick = started + t
                time.sleep(max(0.0, next_tick - time.monotonic()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
