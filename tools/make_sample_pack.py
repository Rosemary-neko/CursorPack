#!/usr/bin/env python3
"""
Generate a realistic Windows cursor theme pack (.zip) containing:
  - Install.inf (UTF-16LE BOM, [Scheme.Cur] + [Strings])
  - .cur files (ICONDIR type=2, wPlanes/hotspotX, wBitCount/hotspotY, 32bpp DIB with XOR+AND masks)
  - .ani files (RIFF/ACON with anih, rate, LIST/fram/icon chunks of full .cur resources)
Also renders a preview contact-sheet PNG so visuals can be checked by eye.
"""
import io
import math
import os
import struct
import sys
import zipfile
from PIL import Image, ImageDraw

OUT_DIR = sys.argv[1] if len(sys.argv) > 1 else "/tmp/sample_pack"
os.makedirs(OUT_DIR, exist_ok=True)


def draw_arrow(size, fill, outline, accent=None):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    pts = [(4, 2), (4, 26), (11, 20), (16, 30), (20, 28), (15, 18), (24, 18)]
    pts = [(x * s, y * s) for x, y in pts]
    d.polygon(pts, fill=outline, outline=outline)
    cx, cy = 12 * s, 14 * s
    inner = [(x + (cx - x) * 0.20, y + (cy - y) * 0.20) for x, y in pts]
    d.polygon(inner, fill=fill)
    if accent:
        # little star badge for help etc
        d.ellipse([19 * s, 1 * s, 30 * s, 12 * s], fill=accent, outline=outline)
    return im


def draw_spinner(size, angle_deg, primary, secondary):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    pad = 3.5 * s
    box = [pad, pad, size - pad, size - pad]
    w = max(2, int(3.2 * s))
    d.arc(box, start=0, end=360, fill=secondary, width=w)
    d.arc(box, start=angle_deg - 95, end=angle_deg + 20, fill=primary, width=w)
    return im


def draw_ibeam(size, fill, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    def line(p0, p1, col, w):
        d.line([p0, p1], fill=col, width=int(w * s))
    for col, w in ((outline, 4.2), (fill, 2.0)):
        line((11 * s, 4 * s), (21 * s, 4 * s), col, w)
        line((11 * s, 28 * s), (21 * s, 28 * s), col, w)
        line((16 * s, 4 * s), (16 * s, 28 * s), col, w)
    return im


def draw_crosshair(size, color, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    for col, w in ((outline, 3.5), (color, 1.8)):
        for a, b in (((3, 16), (12, 16)), ((20, 16), (29, 16)), ((16, 3), (16, 12)), ((16, 20), (16, 29))):
            d.line([(a[0] * s, a[1] * s), (b[0] * s, b[1] * s)], fill=col, width=max(1, int(w * s)))
    return im


def draw_prohibit(size, ring):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    box = [3 * s, 3 * s, 29 * s, 29 * s]
    d.ellipse(box, outline=ring, width=max(2, int(4.5 * s)))
    d.line([(9 * s, 9 * s), (23 * s, 23 * s)], fill=ring, width=max(2, int(4.2 * s)))
    return im


def draw_hand(size, fill, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    # Simplified hand pointer silhouette
    poly = [(11, 3), (16, 3), (16, 13), (19, 12), (26, 15), (28, 19), (26, 29), (12, 29),
            (8, 23), (5, 19), (4, 16), (7, 15), (11, 18)]
    pts = [(x * s, y * s) for x, y in poly]
    d.polygon(pts, fill=fill, outline=outline, width=max(1, int(1.6 * s)))
    return im


def draw_move(size, fill, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    # 4 arrows up/down/left/right
    arrows = [
        [(16, 2), (22, 9), (18, 9), (18, 15), (14, 15), (14, 9), (10, 9)],
        [(16, 30), (22, 23), (18, 23), (18, 17), (14, 17), (14, 23), (10, 23)],
        [(2, 16), (9, 10), (9, 14), (15, 14), (15, 18), (9, 18), (9, 22)],
        [(30, 16), (23, 10), (23, 14), (17, 14), (17, 18), (23, 18), (23, 22)],
    ]
    for a in arrows:
        d.polygon([(x * s, y * s) for x, y in a], fill=fill, outline=outline)
    return im


def draw_resize(size, deg, fill, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    base = [(3, 16), (10, 10), (10, 13.5), (22, 13.5), (22, 10), (29, 16),
            (22, 22), (22, 18.5), (10, 18.5), (10, 22)]
    d.polygon([(x * s, y * s) for x, y in base], fill=fill, outline=outline)
    if deg:
        im = im.rotate(deg, resample=Image.BICUBIC, center=(size / 2, size / 2))
    return im


def draw_pen(size, fill, outline):
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    s = size / 32.0
    poly = [(7, 24), (5, 29), (10, 27), (28, 9), (23, 4)]
    d.polygon([(x * s, y * s) for x, y in poly], fill=fill, outline=outline, width=max(1, int(1.5 * s)))
    return im


def encode_cur(img, hx, hy):
    """Encode RGBA PIL image into Windows .cur bytes (32bpp BGRA XOR + 1bpp AND mask)."""
    w, h = img.size
    and_stride = ((w + 31) // 32) * 4
    xor = bytearray()
    andm = bytearray()
    px = img.load()
    for y in range(h - 1, -1, -1):  # bottom-up
        row = bytearray()
        mrow = bytearray(and_stride)
        for x in range(w):
            r, g, b, a = px[x, y]
            row += bytes((b, g, r, a))
            if a < 128:
                mrow[x // 8] |= (1 << (7 - (x % 8)))
        xor += row
        andm += mrow
    bih = struct.pack("<IiiHHIIiiII", 40, w, h * 2, 1, 32, 0, len(xor) + len(andm), 0, 0, 0, 0)
    dib = bih + bytes(xor) + bytes(andm)
    # ICONDIRENTRY: w=hotspotX stored in planes (offset+4), hy in bitcount (offset+6)
    entry = struct.pack("<BBBBHHII", w % 256, h % 256, 0, 0, hx, hy, len(dib), 6 + 16)
    return struct.pack("<HHH", 0, 2, 1) + entry + dib


def encode_ani(cur_frames, delays_ms, hx=None, hy=None):
    """Encode .cur byte frames into Windows .ani RIFF container."""
    n = len(cur_frames)
    cFrames = n
    cSteps = n
    cbSize, cx, cy, cBitCount, cPlanes = 36, 32, 32, 32, 1
    dwFlags = 1  # AF_ICON

    anih_body = struct.pack("<9I", cbSize, cFrames, cSteps, cx, cy, cBitCount, cPlanes,
                            max(1, int(round(delays_ms[0] * 60 / 1000.0))), dwFlags)
    rate_body = b"".join(struct.pack("<I", max(1, int(round(d * 60 / 1000.0)))) for d in delays_ms)
    fram_payload = b"fram"
    for fr in cur_frames:
        fram_payload += b"icon" + struct.pack("<I", len(fr)) + fr
        if len(fr) % 2:
            fram_payload += b"\x00"

    def chunk(cid, body):
        b = cid + struct.pack("<I", len(body)) + body
        if len(body) % 2:
            b += b"\x00"
        return b

    body = b"ACON" + chunk(b"anih", anih_body) + chunk(b"rate", rate_body) + chunk(b"LIST", fram_payload)
    riff = b"RIFF" + struct.pack("<I", len(body)) + body
    return riff


def main():
    W = 32
    files = {}
    arrow = encode_cur(draw_arrow(W, (255, 255, 255, 255), (25, 25, 25, 255)), 4, 2)
    files["Arrow.cur"] = arrow

    # Animated arrow (10 frames subtle pulse / rotation of accent dot) to test arrow anim + native multi-role
    anim_arrow_frames = []
    for i in range(10):
        base = draw_arrow(W, (255, 255, 255, 255), (25, 25, 25, 255))
        d = ImageDraw.Draw(base)
        col = (int(80 + 175 * (1 + math.cos(2 * math.pi * i / 10)) / 2), 110, 255, 255)
        d.ellipse([14, 4, 22, 12], fill=col, outline=(20, 20, 40, 255), width=1)
        anim_arrow_frames.append(encode_cur(base, 4, 2))
    files["ArrowAnimated.ani"] = encode_ani(anim_arrow_frames, [80] * 10)

    files["Link.cur"] = encode_cur(draw_hand(W, (255, 255, 255, 255), (20, 20, 20, 255)), 11, 3)
    files["Beam.cur"] = encode_cur(draw_ibeam(W, (255, 255, 255, 255), (15, 15, 15, 255)), 16, 16)

    spin_frames = [encode_cur(draw_spinner(W, i * 30, (59, 130, 246, 255), (203, 213, 255, 255)), 16, 16) for i in range(12)]
    files["Working.ani"] = encode_ani(spin_frames, [65] * 12)
    wait_frames = [encode_cur(draw_spinner(W, i * 36, (139, 92, 246, 255), (233, 213, 255, 255)), 16, 16) for i in range(10)]
    files["Busy.ani"] = encode_ani(wait_frames, [75] * 10)

    files["Cross.cur"] = encode_cur(draw_crosshair(W, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["Help.cur"] = encode_cur(draw_arrow(W, (255, 255, 255, 255), (20, 20, 20, 255), (96, 165, 250, 255)), 4, 2)
    files["Unavail.cur"] = encode_cur(draw_prohibit(W, (220, 38, 38, 255)), 16, 16)
    files["Move.cur"] = encode_cur(draw_move(W, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["SizeWE.cur"] = encode_cur(draw_resize(W, 0, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["SizeNS.cur"] = encode_cur(draw_resize(W, 90, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["SizeNESW.cur"] = encode_cur(draw_resize(W, 45, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["SizeNWSE.cur"] = encode_cur(draw_resize(W, -45, (255, 255, 255, 255), (0, 0, 0, 255)), 16, 16)
    files["Pen.cur"] = encode_cur(draw_pen(W, (255, 220, 60, 255), (20, 20, 20, 255)), 5, 28)
    files["Handwriting.cur"] = files["Pen.cur"]

    inf_lines = [
        "[Version]",
        'signature="$CHICAGO$"',
        "",
        "[DefaultInstall]",
        "CopyFiles = Scheme.Cur",
        "",
        "[Scheme.Cur]",
        "Arrow = Arrow.cur",
        "Help = Help.cur",
        "AppStarting = Working.ani",
        "Wait = Busy.ani",
        "Crosshair = Cross.cur",
        "IBeam = Beam.cur",
        "NWPen = Pen.cur",
        "No = Unavail.cur",
        "SizeNS = SizeNS.cur",
        "SizeWE = SizeWE.cur",
        "SizeNWSE = SizeNWSE.cur",
        "SizeNESW = SizeNESW.cur",
        "SizeAll = Move.cur",
        "UpArrow = Arrow.cur",
        "Hand = Link.cur",
        "",
        "[Strings]",
        'SchemeName = "星澜蓝紫 (DSH 示例主题)"',
        'InfTitle = "星澜蓝紫"',
        "",
    ]
    inf_text = "\r\n".join(inf_lines)
    zip_path = os.path.join(OUT_DIR, "星澜蓝紫-cursor-pack.zip")
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("星澜蓝紫/Install.inf", b"\xff\xfe" + inf_text.encode("utf-16-le"))
        for name, data in files.items():
            zf.writestr("星澜蓝紫/Cursors/" + name, data)

    # Also an INF-less pack where filenames are Chinese/generic to exercise fallback matching
    zip_path2 = os.path.join(OUT_DIR, "纯文件映射-cursor-pack.zip")
    with zipfile.ZipFile(zip_path2, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("arrow.ani", files["ArrowAnimated.ani"])
        zf.writestr("link_hand.cur", files["Link.cur"])
        zf.writestr("text_ibeam.cur", files["Beam.cur"])
        zf.writestr("wait_busy.ani", files["Working.ani"])

    # Contact sheet preview
    sheet = Image.new("RGBA", (980, 720), (235, 238, 245, 255))
    d = ImageDraw.Draw(sheet)
    items = [
        ("Arrow.cur", draw_arrow(64, (255, 255, 255, 255), (25, 25, 25, 255))),
        ("ArrowAnim 3/10", Image.open(io.BytesIO(anim_arrow_frames[3])) and preview_cur(anim_arrow_frames[3], 64)),
        ("Link.cur", draw_hand(64, (255, 255, 255, 255), (20, 20, 20, 255))),
        ("IBeam.cur", draw_ibeam(64, (255, 255, 255, 255), (15, 15, 15, 255))),
        ("Working.ani 12f", draw_spinner(64, 0, (59, 130, 246, 255), (203, 213, 255, 255))),
        ("Busy.ani 10f", draw_spinner(64, 90, (139, 92, 246, 255), (233, 213, 255, 255))),
        ("No.cur", draw_prohibit(64, (220, 38, 38, 255))),
        ("Move.cur", draw_move(64, (255, 255, 255, 255), (0, 0, 0, 255))),
        ("Cross.cur", draw_crosshair(64, (255, 255, 255, 255), (0, 0, 0, 255))),
        ("Pen.cur", draw_pen(64, (255, 220, 60, 255), (20, 20, 20, 255))),
    ]
    for i, (label, im) in enumerate(items):
        x = 20 + (i % 5) * 192
        y = 20 + (i // 5) * 235
        d.rounded_rectangle([x - 8, y - 8, x + 172, y + 215], radius=12, fill=(255, 255, 255, 255), outline=(210, 215, 228, 255))
        sheet.paste(im, (x + 54, y + 12), im)
        # Show arrow frames row strip for spinner
        d.text((x + 6, y + 92), label, fill=(20, 20, 30, 255))
    # spinner strip
    for i in range(8):
        fr = preview_cur(spin_frames[i * 1], 48)
        sheet.paste(fr, (30 + i * 60, 530), fr)
    for i in range(8):
        fr = preview_cur(anim_arrow_frames[i + 1], 48)
        sheet.paste(fr, (30 + i * 60, 625), fr)
    d.text((540, 550), "Working.ani frames 1-8", fill=(30, 30, 50, 255))
    d.text((540, 645), "ArrowAnimated.ani frames 2-9", fill=(30, 30, 50, 255))
    preview_path = os.path.join(OUT_DIR, "sample-cursor-preview.png")
    sheet.convert("RGB").save(preview_path)
    print("ZIP1:", zip_path)
    print("ZIP2:", zip_path2)
    print("PREVIEW:", preview_path)


def preview_cur(cur_bytes, size):
    w, h = cur_bytes[6], cur_bytes[7]
    if w == 0: w = 256
    if h == 0: h = 256
    off = struct.unpack("<I", cur_bytes[18:22])[0]
    dib = cur_bytes[off:]
    stride = w * 4
    raw = bytearray()
    for y in range(h):
        row = dib[40 + (h - 1 - y) * stride: 40 + (h - y) * stride]
        for x in range(w):
            b, g, r, a = row[x * 4:x * 4 + 4]
            raw += bytes((r, g, b, a))
    im = Image.frombytes("RGBA", (w, h), bytes(raw))
    return im.resize((size, size), Image.NEAREST)


if __name__ == "__main__":
    main()
