# Device acceptance checks

These are proposed tests. Passing the JVM suite alone does not establish any device result.

| Target | Checks |
| --- | --- |
| Android 7 ARMv7 | Cold launch, surface sizing, 20 player open/close cycles, navigation after long playback |
| Fire TV Stick | AUTO, decoding only and FULL with the same high-bitrate clip, PCM delay, passthrough, 24/30/60 fps sources |
| BRAVIA or Google TV | Sustained D-pad scrolling, startup, memory pressure, focus after refresh and Back |
| Shield or equivalent ARM64 | 4K HEVC, subtitles, frame-rate changes, multichannel audio |
| Phone and tablet | Rotation during browse and playback, keyboard search, touch selection, menu, dialogs and picture-in-picture |
| Two TVs and a test share | Concurrent updates, dropped connections, 1,200 watched items, favorite order, deleted records and interrupted writes |

## Repeatable scenarios

1. Start from a fresh test installation and from an upgraded installation. Check the existing startup selection, app lock, language and saved servers.
2. Set Home as the startup screen. Play a 10-minute file to 60 seconds, pause for 15 seconds, leave, reopen and test Resume, Start over and Cancel separately. Repeat from a favorite and a folder. Test resume mode Off and Auto.
3. Check 92.9% and 93% completion. Mark 55 other episodes watched and confirm the original completed item is still hidden with Hide Watched enabled. Confirm a manually unwatched episode returns.
4. Navigate into a folder, change its layout, reorder the parent, return and verify focus by filename. Disconnect a test NAS, refresh and confirm the previous list remains visible and retry restores connectivity.
5. Search a playlist with 10,000 channels. Type multiple characters quickly, clear, reopen and verify the latest query wins. Check exact names, favorites, hidden channels and more than 120 results.
6. Search from inside a provider group for a channel from a different service and one from a custom M3U. Check source labels, playback, duplicate streams, unavailable providers and clearing back to the original group.
7. Change audio and subtitle tracks and timing, close and reopen the file. Switch files and confirm settings stay independent. Check sleep timer cancellation, expiry and automatic next episode.
8. Repeat the same navigation at each scale in all seven locales. Test held OK, Back, fast repeated arrows, touch, and screen-reader labels. Confirm focus is always visible.
9. Verify settings export and import using a test folder. Check that a canceled import and invalid file leave current settings intact.
10. Use disposable sync data. Verify the backup is readable after two successful updates. Check that invalid and future versions do not overwrite the last valid data. Simulate concurrent writers and retry after the change warning.

## Measurements

Record median and worst cold launch over five runs. Capture frame time percentiles during continuous navigation and memory before and after 20 playback cycles. For playback, record time to first frame, audio drift after 20 minutes, dropped frames where available and stall count. Compare results with the previous build rather than assuming an improvement.
