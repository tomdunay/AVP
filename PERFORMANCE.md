# AVP 1.1.5 device checks, 16 December 2026

The isolated development app exercised the production PlayerScreen on real hardware. Tests ran during development, so individual results cover the build containing the relevant fix. The final reconnect budget and frozen-stream detection came from these live tests. A separate unit test checks that the frozen-stream detector requires both counters to stop for 15 seconds and ignores missing frame data. The installable APK is optimized and signed with the existing benchmark certificate.

| Device | UI and database | 1080p cycles | 4K HEVC cycles | Extended checks |
| --- | ---: | ---: | ---: | --- |
| Fire TV .89 | 5/5 | 20/20 | 3/3 | 4 min HTTP |
| Sony BRAVIA | 5/5 | 20/20 | 3/3 | Live IPTV |
| Lenovo TB370FU | 5/5 | 20/20 | 3/3 | 4 min HTTP and 60 additional cycles |
| Fire TV Stick 4K Max | 5/5 | 20/20 | 3/3 | 4 min HTTP and 60 additional cycles |
| Basement Fire Stick | 5/5 | 20/20 | 3/3 | 4 min HTTP |

Counts use the latest complete run for each scenario. Several earlier runs failed. Fire TV Auto initially failed 4K codec configuration using indirect rendering. Direct rendering allowed playback. After pausing, the two Android API 30 Fire TVs stalled at 6 seconds after a seek. Reopening the decoder at the selected offset fixed this in all six retests. Earlier starts also timed out on several devices, including the Sony. These timeouts did not recur in the latest runs. First-position timeouts were increased from 7.5 seconds to 10 seconds for local files and 30 seconds for streams. UHD seek checks allow 9 seconds including a decoder restart.

The 1080p fixtures cover 24, 30 and 60 fps across Auto, decoding only and Full. The first nine cycles include pause, seek and resume. All three 3840 × 2160 HEVC cycles per device use Auto, 24 fps and silent 5.1 AC-3. They check playback progress, video pixels, pause and post-seek progress. Silent tracks do not establish speaker routing, passthrough or audio/video synchronization. A physical listening check and a real NAS workload remain unverified.

The four HTTP tests each streamed a looped 1080p30 MPEG-TS clip for 240 seconds over a local ADB reverse connection. All advanced beyond 241 seconds with visible pixels. The last sampled VLC dropped-picture count was zero on each. This measures a controlled stream over Wi-Fi, not SMB throughput.

On the Sony, Red Bull TV failed to open. DW English started in 2.8 seconds. Over 300 one-second samples, the app reported no buffering and 27 unchanged playback positions. VLC reported 6,694 displayed and zero lost pictures at the last sample, with a flat frame count between 270 and 285 seconds. The run met the automation threshold of at most 10% stalled samples, but exposed a real freeze. Live tests use a public adaptive stream, so the results depend on the provider and network at test time.

Two comparison runs on the Sony, Al Jazeera English and a fixed DW English 720p rendition, did not advance within the 30-second startup window. The fixed rendition was tested with the final freeze detector, which deliberately waits for video frames before treating a stall as a freeze. Stable end-to-end IPTV recovery remains unconfirmed.

Memory remained elevated after 60 cycles and ten seconds idle. On the 4K Max, PSS went from 207 MiB after cycle 1 to 298 MiB idle. The native heap was 146 MiB by cycle 10 and 148 MiB at idle. On Lenovo, PSS went from 265 to 425 MiB, but the native heap fell from 46 MiB near cycle 40 to 26 MiB at idle. This warrants profiling and does not establish a continuous leak.

## Repeat the additional tests

Generate the three 1080p clips as described below. Add the following 4K fixture before building the isolated app. The stream mode serves only the test clip on host loopback and removes its temporary ADB reverse mapping when finished. Live mode plays public DW English on the selected test device.

~~~powershell
ffmpeg -f lavfi -i "testsrc2=size=3840x2160:rate=24" -f lavfi -i "anullsrc=r=48000:cl=5.1" -t 12 -c:v libx265 -preset ultrafast -x265-params "pools=4" -g 24 -b:v 25M -c:a ac3 -b:a 448k -movflags +faststart -y app/build/fixtures/uhd.mp4
.\gradlew.bat assembleDebug assembleDebugAndroidTest -PavpLab
node scripts/Regression.mjs install DEVICE_SERIAL
node scripts/Regression.mjs smoke DEVICE_SERIAL
node scripts/Regression.mjs cycles DEVICE_SERIAL
node scripts/Regression.mjs uhd DEVICE_SERIAL
node scripts/Regression.mjs stream DEVICE_SERIAL
node scripts/Regression.mjs live DEVICE_SERIAL
~~~

﻿# AVP device measurements, 15 December 2026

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
