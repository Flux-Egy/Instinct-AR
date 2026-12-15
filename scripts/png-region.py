#!/usr/bin/env python3
"""Report how much is drawn inside one rectangle of a screenshot.

A page that never painted and a page that painted are both "a rectangle in a window". The difference
is in the pixels: a blank region is one flat colour, a page with text on it is hundreds of colours.
This reads the PNG with the standard library only, so it runs on the CI runner with no extra packages.

  png-region.py shot.png X Y W H   ->  "colours=... flat=... verdict=painted|blank"
Exit code is 0 when the region has more than a flat fill in it, 1 when it is blank, 2 on a bad read.
"""
import struct
import sys
import zlib


def read_png(path):
    data = open(path, "rb").read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a png")
    pos, idat, header = 8, [], None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos:pos + 4])
        kind = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat.append(body)
        elif kind == b"IEND":
            break
        pos += 12 + length
    if header is None:
        raise ValueError("no header")
    width, height, depth, colour, _comp, _filt, interlace = header
    if depth != 8 or interlace != 0 or colour not in (2, 6):
        raise ValueError(f"unsupported png depth={depth} colour={colour} interlace={interlace}")
    channels = 3 if colour == 2 else 4
    raw = zlib.decompress(b"".join(idat))
    stride = width * channels
    out, prev = [], bytearray(stride)
    pos = 0
    for _ in range(height):
        filt = raw[pos]
        pos += 1
        line = bytearray(raw[pos:pos + stride])
        pos += stride
        if filt == 1:
            for i in range(channels, stride):
                line[i] = (line[i] + line[i - channels]) & 0xFF
        elif filt == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif filt == 3:
            for i in range(stride):
                left = line[i - channels] if i >= channels else 0
                line[i] = (line[i] + ((left + prev[i]) >> 1)) & 0xFF
        elif filt == 4:
            for i in range(stride):
                a = line[i - channels] if i >= channels else 0
                b = prev[i]
                c = prev[i - channels] if i >= channels else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pred) & 0xFF
        elif filt != 0:
            raise ValueError(f"bad filter {filt}")
        out.append(bytes(line))
        prev = line
    return width, height, channels, out


def main(argv):
    if len(argv) != 6:
        print("usage: png-region.py shot.png X Y W H", file=sys.stderr)
        return 2
    path = argv[1]
    x, y, w, h = (int(v) for v in argv[2:6])
    try:
        width, height, channels, rows = read_png(path)
    except Exception as exc:  # noqa: BLE001 - the reason goes to the log either way
        print(f"could not read {path}: {exc}", file=sys.stderr)
        return 2
    x0, y0 = max(0, x), max(0, y)
    x1, y1 = min(width, x + w), min(height, y + h)
    if x1 <= x0 or y1 <= y0:
        print(f"the rect {x},{y},{w}x{h} is off a {width}x{height} screen")
        return 1
    colours, total = {}, 0
    for row in range(y0, y1):
        line = rows[row]
        for col in range(x0, x1):
            i = col * channels
            colours[line[i:i + 3]] = colours.get(line[i:i + 3], 0) + 1
            total += 1
    top = max(colours.values())
    flat = top / total if total else 1.0
    verdict = "painted" if len(colours) > 24 and flat < 0.97 else "blank"
    print(f"colours={len(colours)} flat={flat:.3f} verdict={verdict}")
    return 0 if verdict == "painted" else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
