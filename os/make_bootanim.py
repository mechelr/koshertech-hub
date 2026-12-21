#!/usr/bin/env python3
"""KosherTech startup animation (Android bootanimation.zip), 480x854 @ 30 fps.

part0 (plays once, 2.4 s): a light ring draws itself, the hexagon mark traces in,
the glass tile settles behind it, the wordmark rises in letter by letter.
part1 (loops, 2 s, seamless): the hexagon spins a full 360, then a soft light sweeps across the tile; the aura breathes.
"""
import math, os, sys, shutil
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

W, H, FPS = 480, 854, 30
S = 2                                  # supersampling for clean edges
SW, SH = W * S, H * S
CX, CY = SW // 2, int(SH * 0.43)
OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
FONT_B = "/usr/share/fonts/opentype/inter/InterDisplay-SemiBold.otf"
FONT_L = "/usr/share/fonts/opentype/inter/Inter-Medium.otf"

def clamp(x, a=0.0, b=1.0): return max(a, min(b, x))
def seg(t, a, b): return clamp((t - a) / (b - a))
def ease_out(x): return 1 - (1 - x) ** 3
def ease_io(x): return 3 * x * x - 2 * x * x * x
def ease_back(x, s=1.4):
    x -= 1
    return 1 + (s + 1) * x ** 3 + s * x ** 2

# ---------- static layers (drawn once) ----------
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
bg = np.zeros((H, W, 3), np.float32)
top, bot = np.array([5, 8, 24], np.float32), np.array([9, 18, 52], np.float32)
g = (yy / H)[..., None]
bg[:] = top * (1 - g) + bot * g
cy_n = CY / S
dist = np.sqrt((xx - W / 2) ** 2 + ((yy - cy_n) * 0.9) ** 2)
aura_shape = np.exp(-(dist / 150.0) ** 2)[..., None]          # soft round glow
aura_col = np.array([60, 110, 255], np.float32)
aura_col2 = np.array([140, 90, 255], np.float32)

TILE = int(150 * S)            # tile size (supersampled)
R = int(38 * S)                # corner radius

def tile_image(scale, alpha, sweep):
    """Glass tile with gradient, top highlight and an optional light sweep (0..1, None = off)."""
    size = max(2, int(TILE * scale))
    t = np.zeros((size, size, 4), np.float32)
    v = np.linspace(0, 1, size, dtype=np.float32)[:, None]
    c1, c2 = np.array([79, 140, 255], np.float32), np.array([30, 58, 196], np.float32)
    t[..., :3] = c1 * (1 - v) + c2 * v
    hl = np.clip(1 - v / 0.45, 0, 1) ** 2 * 38                 # top highlight
    t[..., :3] += hl
    if sweep is not None:
        u = np.linspace(0, 1, size, dtype=np.float32)
        d = (u[None, :] + u[:, None]) / 2                      # diagonal 0..1
        band = np.exp(-((d - sweep) / 0.07) ** 2) * 70
        t[..., :3] += band[..., None]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1], radius=int(R * scale), fill=255)
    t[..., 3] = np.asarray(mask, np.float32) * alpha
    return Image.fromarray(np.clip(t, 0, 255).astype(np.uint8), "RGBA")

HEX_R = 46 * S
HEX = [(CX + HEX_R * math.cos(math.radians(-90 + 60 * i)), CY + HEX_R * math.sin(math.radians(-90 + 60 * i))) for i in range(7)]

def hex_points(angle_deg):
    return [(CX + HEX_R * math.cos(math.radians(-90 + angle_deg + 60 * i)),
             CY + HEX_R * math.sin(math.radians(-90 + angle_deg + 60 * i))) for i in range(7)]

def hex_partial(frac, angle_deg=0.0):
    HEX = hex_points(angle_deg)
    if frac <= 0: return []
    seglen = [math.dist(HEX[i], HEX[i + 1]) for i in range(6)]
    total, want, pts = sum(seglen), sum(seglen) * frac, [HEX[0]]
    for i in range(6):
        if want >= seglen[i]:
            pts.append(HEX[i + 1]); want -= seglen[i]
        else:
            r = want / seglen[i]
            pts.append((HEX[i][0] + (HEX[i + 1][0] - HEX[i][0]) * r, HEX[i][1] + (HEX[i + 1][1] - HEX[i][1]) * r))
            break
    return pts

font_word = ImageFont.truetype(FONT_B, 40 * S)
font_tag = ImageFont.truetype(FONT_L, 13 * S)
WORD = "KosherTech"
TAG = "KOSHER  ·  SIMPLE  ·  SAFE"
word_w = font_word.getlength(WORD)
WORD_Y = CY + int(118 * S)
TAG_Y = WORD_Y + int(58 * S)

def compose(t_intro, loop_phase):
    """t_intro: seconds into the intro (None when looping). loop_phase: 0..1 in the loop."""
    looping = t_intro is None
    t = 99 if looping else t_intro
    # background + aura
    aura_on = ease_out(seg(t, 0.0, 0.8))
    breath = 0.5 + 0.5 * math.sin(2 * math.pi * loop_phase) if looping else 0.5
    k = aura_on * (0.55 + 0.25 * breath)
    col = aura_col * (1 - breath * 0.4) + aura_col2 * (breath * 0.4)
    frame = bg + aura_shape * col * k
    base = Image.fromarray(np.clip(frame, 0, 255).astype(np.uint8), "RGB").resize((SW, SH), Image.BICUBIC).convert("RGBA")

    glow = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))   # things that glow
    sharp = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))
    gd, sd = ImageDraw.Draw(glow), ImageDraw.Draw(sharp)

    # 1) light ring draws itself, then dissolves into the tile
    ring_draw = ease_io(seg(t, 0.15, 1.05))
    ring_fade = 1 - seg(t, 1.05, 1.5)
    if ring_draw > 0 and ring_fade > 0:
        rr = 112 * S
        a = int(255 * ring_fade)
        end = -90 + 360 * ring_draw
        box = [CX - rr, CY - rr, CX + rr, CY + rr]
        sd.arc(box, -90, end, fill=(150, 200, 255, a), width=int(2.2 * S))
        gd.arc(box, -90, end, fill=(90, 150, 255, a), width=int(7 * S))
        hx, hy = CX + rr * math.cos(math.radians(end)), CY + rr * math.sin(math.radians(end))
        if ring_draw < 1:
            gd.ellipse([hx - 10 * S, hy - 10 * S, hx + 10 * S, hy + 10 * S], fill=(200, 230, 255, a))
            sd.ellipse([hx - 3 * S, hy - 3 * S, hx + 3 * S, hy + 3 * S], fill=(255, 255, 255, a))

    # 2) glass tile settles in
    tp = seg(t, 0.85, 1.55)
    if tp > 0:
        sc = 0.82 + 0.18 * ease_back(tp)
        sweep = None
        if looping:
            sweep = -0.3 + 1.6 * seg(loop_phase, 0.62, 0.98)   # light sweep right after the spin
        timg = tile_image(sc, ease_out(tp), sweep)
        # soft shadow / glow under the tile
        sh = Image.new("RGBA", timg.size, (40, 90, 255, 0)); sh.putalpha(timg.getchannel("A").point(lambda v: int(v * 0.55)))
        glow.alpha_composite(sh, (CX - timg.width // 2, CY - timg.height // 2 + int(10 * S)))
        sharp.alpha_composite(timg, (CX - timg.width // 2, CY - timg.height // 2))

    # 3) hexagon mark traces in (white, glowing)
    hp = ease_io(seg(t, 0.45, 1.35))
    spin = 360.0 * ease_io(seg(loop_phase, 0.05, 0.6)) if looping else 0.0   # full turn each loop
    pts = hex_partial(hp, spin)
    if len(pts) > 1:
        sd.line(pts, fill=(255, 255, 255, 255), width=int(7 * S), joint="curve")
        gd.line(pts, fill=(180, 215, 255, 200), width=int(16 * S), joint="curve")
        for p in (pts[0], pts[-1]):
            sd.ellipse([p[0] - 3.5 * S, p[1] - 3.5 * S, p[0] + 3.5 * S, p[1] + 3.5 * S], fill=(255, 255, 255, 255))

    # 4) wordmark rises in letter by letter, tagline fades in
    x = CX - word_w / 2
    for i, ch in enumerate(WORD):
        lp = ease_out(seg(t, 1.25 + i * 0.045, 1.75 + i * 0.045))
        if lp > 0:
            dy = (1 - lp) * 14 * S
            sd.text((x, WORD_Y + dy), ch, font=font_word, fill=(245, 248, 255, int(255 * lp)))
        x += font_word.getlength(ch)
    tg = ease_out(seg(t, 1.85, 2.35))
    if tg > 0:
        tw = font_tag.getlength(TAG)
        sd.text((CX - tw / 2, TAG_Y), TAG, font=font_tag, fill=(150, 175, 230, int(200 * tg)))

    # glow: blur at quarter size, add on top
    q = glow.resize((SW // 4, SH // 4), Image.BILINEAR).filter(ImageFilter.GaussianBlur(5))
    q = q.resize((SW, SH), Image.BILINEAR)
    base.alpha_composite(q)
    base.alpha_composite(sharp)
    return base.convert("RGB").resize((W, H), Image.LANCZOS)

def main():
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(f"{OUT}/part0"); os.makedirs(f"{OUT}/part1")
    n0, n1 = int(2.4 * FPS), int(2.0 * FPS)
    for i in range(n0):
        compose(i / FPS, 0.0).save(f"{OUT}/part0/{i:03d}.png")
    for i in range(n1):
        compose(None, i / n1).save(f"{OUT}/part1/{i:03d}.png")
    with open(f"{OUT}/desc.txt", "w") as f:
        f.write(f"{W} {H} {FPS}\np 1 0 part0\np 0 0 part1\n")
    print("frames:", n0, n1)

if __name__ == "__main__":
    if len(sys.argv) > 2:          # preview: make_bootanim.py out t1 t2 ...
        os.makedirs(OUT, exist_ok=True)
        for a in sys.argv[2:]:
            img = compose(None, float(a[1:])) if a.startswith("L") else compose(float(a), 0.0)
            img.save(f"{OUT}/preview_{a}.png")
    else:
        main()
