# AVP device measurements, 15 December 2026

Five cold starts per device via Android am start -S -W, followed by 60 scripted D-pad presses. Both builds used Android speed compilation on the devices. The optimization can be lost after reinstalling. The apps retained their existing startup screens. Compare each row within a device, as screen contents and Android frame accounting vary.

| Device | Launch median 1.1.1 → 1.1.2 (ms) | Worst 1.1.2 (ms) | Navigation p95 1.1.1 → 1.1.2 (ms) | Playback progress median (ms) |
| --- | ---: | ---: | ---: | ---: |
| Fire TV .89 | 721 → 709 | 729 | 57 → 53 | 609 |
| Sony BRAVIA | 693 → 749 | 770 | 30 → 30 | 860 |
| Lenovo TB370FU | 212 → 217 | 265 | 11 → 11 | 775 |
| Basement 4K Max | 421 → 595 | 637 | 25 → 24 | 575 |
| Basement Fire Stick | 314 → 309 | 394 | 21 → 20 | 909 |

The table uses the fleet run with foreground checks, replacing a screensaver run on the basement Stick. A preliminary 1.1.2 run on .89 measured 848 ms median launch and 53 ms p95 navigation. Its median frame time varied from 34 to 44 ms across runs. Android flagged all 392 frames in the fleet run as janky. The new rail removes scaling and whole-rail opacity animation. The measurements show a modest improvement with substantial remaining delays. On .89 selecting Home displayed Continue Watching and kept the same AVP process alive.

## Playback scope

The isolated debug app exercised the real PlayerScreen with local 12-second synthetic 1080p H.264 clips targeting 12 Mbps at 24, 30 and 60 fps with silent AAC stereo. All five devices completed 20 opens and closes each, including all nine combinations of source rate and AUTO, decoding only and FULL. Each cycle checked position above 100 ms and sampled nonblack pixels. The first nine per device also checked pause, seek and resume. The playback column measures time until position advanced, including test overhead. The lab run predates the rail-only change.

These checks do not establish first-frame latency, audio drift, passthrough, 4K decoding, dropped frames, live IPTV, NAS throughput or sustained playback stability.

## Reproduce from the repository root in PowerShell

Use authorized adb serials. The navigation script wakes devices and restarts AVP. A label starting with compiled requests speed compilation. Use a fresh label for each comparison. The lab build has separate app storage.

~~~powershell
New-Item -ItemType Directory -Force app/build/fixtures
foreach ($fps in 24,30,60) {
    ffmpeg -loglevel error -f lavfi -i "testsrc2=size=1920x1080:rate=$fps" -f lavfi -i "anullsrc=r=48000:cl=stereo" -t 12 -c:v libx264 -threads 4 -preset ultrafast -b:v 12M -g $fps -c:a aac -y "app/build/fixtures/$fps.mp4"
}
.\gradlew.bat assembleDebug assembleDebugAndroidTest -PavpLab
node scripts/PlayFleet.mjs DEVICE_SERIAL
node scripts/Fleet.mjs compiledTrial DEVICE_SERIAL
~~~

Raw results go to build/fleet. For longer runs add -e cycles 40 to the instrumentation command. After testing, remove only the two test packages com.avp.tv.lab.test and com.avp.tv.lab.

## Follow-up runs

Independent five-launch repeats on 1.1.2 gave the Sony a median of 602 ms (worst 637 ms, navigation p95 30 ms) and the 4K Max 394 ms (worst 709 ms, navigation p95 27 ms). Launch variance was large enough to preclude a consistent speedup claim.

The Lenovo and 4K Max each passed 40 additional playback cycles, bringing the total to 180 with 63 pause/seek/resume checks. Debug process proportional set size (MiB) after cycles 1, 10, 20, 30, 40 and 10 seconds idle was 264/363/372/302/427/427 on Lenovo and 318/417/300/414/442/442 on the Max. The Max native heap held near 146 MiB from cycle 10 onward. The Lenovo native heap fell from 60 MiB at cycle 10 to 30 MiB at idle. Memory stayed elevated in both test processes. A production heap profile would help separate retained player allocations from framework caches and instrumentation overhead.

All five devices reported 1.1.2-benchmark after the test packages were removed.
