# What this is being built against

The seven clips the user sent on 14 December are the specification. He confirmed them on 15 December.
They are VR Shinecon adverts showing a spatial desktop, not a phone launcher.

## What the clips show

- Windows float over a real desk: the room is the background, the interface is a set of windows on it.
- Window chrome is light, Windows-like, with a title bar across the top of each window.
- A browser window carries tabs and an address bar.
- A media window carries a grid of tiles.
- A small floating control pill sits near the window it belongs to.
- A taskbar runs along the bottom of the frame.

## The merge test

A branch is merged only if it moves the app toward that: real windows with title bars, a browser
window with tabs and an address bar, a media window with a tile grid, the floating control pill, and
a taskbar. A branch that polishes a generic frosted launcher without moving toward the windows and
the taskbar is sent back rather than merged, however clean its code.

The room, the camera and the touch behaviour still matter: the windows have to be usable with
fingers on a phone, which is how the user will use this until he has a headset.
