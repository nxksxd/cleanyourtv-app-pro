#!/usr/bin/env python3
"""Renders the macOS app icon from the same vector as Android's adaptive launcher icon
(ui/design/src/main/res/drawable/cyt_ic_launcher_foreground.xml + black background).
Writes a 1024 px PNG and a .iconset directory ready for `iconutil -c icns`."""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "macos/app/icons")
OUT.mkdir(parents=True, exist_ok=True)
S = 4096  # supersampled canvas
K = S / 1024.0  # dp -> pixels for the outer canvas
# Android vector is 108 x 108 dp; the macOS squircle content sits at 100..924 (824 px).
INNER = 824 * K
OFF = 100 * K
u = INNER / 108.0  # one Android vector dp in canvas pixels


def pt(x, y):
    return (OFF + x * u, OFF + y * u)


# Rounded-square macOS mask (Big Sur proportions: 824 px content, radius ~22.3%).
mask = Image.new("L", (S, S), 0)
md = ImageDraw.Draw(mask)
md.rounded_rectangle((OFF, OFF, OFF + INNER, OFF + INNER), radius=185 * K, fill=255)

base = Image.new("RGB", (S, S), (0, 0, 0))

# 1) Radial blue gradient (center 40,72 r=44) over black.
rad = Image.radial_gradient("L").resize((int(2 * 44 * u), int(2 * 44 * u)), Image.LANCZOS)

def radial_alpha(v):
    t = v / 255.0  # 0 at centre, 1 at edge
    if t <= 0.5:
        a = 191 + (56 - 191) * (t / 0.5)
    else:
        a = 56 + (0 - 56) * ((t - 0.5) / 0.5)
    return max(0, min(255, int(round(a))))

rad_a = rad.point(radial_alpha)
cx, cy = pt(40, 72)
blue = Image.new("RGB", rad.size, (0x5B, 0x6C, 0xFF))
base.paste(blue, (int(cx - rad.width / 2), int(cy - rad.height / 2)), rad_a)

# 2) Overlay primitives in the 108-dp space, antialiased by supersampling.
over = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(over)


def vgrad_rect(x0, y0, x1, y1, radius, a0, a1):
    box = (*pt(x0, y0), *pt(x1, y1))
    r = radius * u
    # vertical alpha ramp inside the rounded rect
    w = int(box[2] - box[0]); h = int(box[3] - box[1])
    if w <= 0 or h <= 0:
        return
    ramp = Image.new("L", (w, h))
    px = ramp.load()
    for y in range(h):
        a = int(round(a0 + (a1 - a0) * (y / max(1, h - 1))))
        for x in range(w):
            px[x, y] = a
    shape = Image.new("L", (w, h), 0)
    ImageDraw.Draw(shape).rounded_rectangle((0, 0, w - 1, h - 1), radius=int(r), fill=255)
    alpha = Image.composite(ramp, Image.new("L", (w, h), 0), shape)
    fill = Image.new("RGBA", (w, h), (255, 255, 255, 0))
    fill.putalpha(alpha)
    over.alpha_composite(fill, (int(box[0]), int(box[1])))


# body: white 0x38 -> 0x0F top to bottom, corner 8dp
vgrad_rect(38, 36, 70, 66, 8, 0x38, 0x0F)
# top highlight band: 0x59 -> 0x00, corners 8dp (top)
vgrad_rect(38, 36, 70, 48, 8, 0x59, 0x00)

# stroke: rounded rect 38,36.75 .. 70,66.25 radius 7.25, width 1.5, #D9FFFFFF
stroke = Image.new("RGBA", (S, S), (0, 0, 0, 0))
sd = ImageDraw.Draw(stroke)
sw = max(1, int(round(1.5 * u)))
sd.rounded_rectangle((*pt(38, 36.75), *pt(70, 66.25)), radius=7.25 * u, outline=(255, 255, 255, 0xD9), width=sw)
over.alpha_composite(stroke)

# bottom bar: rounded pill x 47.25..60.75, y 71..73.5, #8CFFFFFF
bar = Image.new("RGBA", (S, S), (0, 0, 0, 0))
bd = ImageDraw.Draw(bar)
box = (*pt(47.25, 71.0), *pt(60.75, 73.5))
bd.rounded_rectangle(box, radius=int((box[3] - box[1]) / 2), fill=(255, 255, 255, 0x8C))
over.alpha_composite(bar)

base_rgba = base.convert("RGBA")
base_rgba.alpha_composite(over)
base_rgba.putalpha(mask)

final = base_rgba.resize((1024, 1024), Image.LANCZOS)
final.save(OUT / "cleanyourtv-1024.png")

iconset = OUT / "cleanyourtv.iconset"
iconset.mkdir(exist_ok=True)
for size, name in [
    (16, "icon_16x16.png"), (32, "icon_16x16@2x.png"),
    (32, "icon_32x32.png"), (64, "icon_32x32@2x.png"),
    (128, "icon_128x128.png"), (256, "icon_128x128@2x.png"),
    (256, "icon_256x256.png"), (512, "icon_256x256@2x.png"),
    (512, "icon_512x512.png"), (1024, "icon_512x512@2x.png"),
]:
    final.resize((size, size), Image.LANCZOS).save(iconset / name)
print("wrote", OUT / "cleanyourtv-1024.png", "and", iconset)

# Build the .icns container directly from the rendered PNGs (PNG chunks are standard since 10.7;
# no macOS iconutil needed to regenerate it on CI).
import io, struct
chunks = []
for ctype, size in [("icp4", 16), ("icp5", 32), ("icp6", 64), ("ic07", 128), ("ic08", 256),
                    ("ic09", 512), ("ic10", 1024), ("ic11", 32), ("ic12", 64), ("ic13", 256), ("ic14", 512)]:
    buf = io.BytesIO()
    final.resize((size, size), Image.LANCZOS).save(buf, format="PNG")
    data = buf.getvalue()
    chunks.append(ctype.encode("ascii") + struct.pack(">I", len(data) + 8) + data)
icns = b"icns" + struct.pack(">I", 8 + sum(len(c) for c in chunks)) + b"".join(chunks)
(OUT / "cleanyourtv.icns").write_bytes(icns)
print("wrote", OUT / "cleanyourtv.icns", len(icns), "bytes")
