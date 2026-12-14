# Fidelity index

Per surface: the reference clip and timestamp, what our build does now, and the status.

Status values: `matched`, `close`, `not matched`, `untestable`, `preview only`. A surface can only be
`matched` after a capture from a real phone, with the gesture performed by a person, compared against
the reference. Reference pixels are never committed; comparisons live outside the repository.

| Surface | Reference | Our state | Status |
|---|---|---|---|
| Room passthrough with panels | 01 00:00-00:02, 01 00:22-00:41 | CameraX preview under the overlay | preview only |
| Control pill, seven items | 01 00:25.5, 02 00:19-00:29 | Drawn, order and colours match the frames | preview only |
| Media bar with knob | 01 00:36-00:37, 02 00:21.7-00:23.7 | Drawn, white idle and blue active | preview only |
| Handle bar and grab tint | 01 00:22, 07 00:04.0 | Drawn, pink when grabbed | preview only |
| Corner bracket | 03 00:15, 07 00:05.75 | Drawn on the addressed panel | preview only |
| Launcher, no background panel | 03 00:06 | Drawn, 5 + 4 round icons, two action pills | preview only |
| Launcher page two | 05 00:00-00:02 | Drawn with two game tiles | preview only |
| Palm button | 07 00:00-00:02.5 | Drawn in a fixture; not driven by a hand yet | preview only |
| Centre cursor and dwell fill | 02 00:12-00:23.7 | Drawn; dwell timing in `DwellController`, not yet fed by gaze | preview only |
| Hand overlay | 01 00:36-00:41 | Drawn from a fixed 21-joint fixture | preview only |
| Curved wide panel | 03 00:01-00:04, 06 00:14 | Bulged outline and content fill | preview only |
| Environment menu | 03 00:32-00:34 | Drawn, six labelled thumbnails, ringed selection | preview only |
| Environment backdrops | 03 00:36-00:45, 07 00:19-00:35 | Nine CC0 equirectangular panoramas drawn by the app painter, 70-degree window, yaw pan, seam wrap | preview only |
| VR split view | 04 00:06-00:13 | Two identical rounded views drawn | preview only |
| HUD hint and counter | 05 00:20 | Drawn | preview only |
| Arabic labels and digits | all clips | Rendered right to left, Western digits | preview only |
| App icons | 03 00:06 | Real launcher icons read from the device through PackageManager, clipped to the reference circle size | preview only |
| Adding your own apps | not in the reference | App picker lists installed apps, the choice persists and the tile opens the app | untestable here |
| Gestures: point, pinch-drag, resize, palm | 07 00:00-00:07.75 | Hit testing and drag maths with unit tests; no hand input | untestable here |
