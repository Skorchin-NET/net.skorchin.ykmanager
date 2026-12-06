#!/usr/bin/env python3
"""Generate every FobHelm icon and logo asset from docs/brand/fobhelm-logo.jpg.

Run from the repo root: python3 make_icons.py
"""
import os
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SRC = "docs/brand/fobhelm-logo.jpg"
RES = "app/src/main/res"
SITE = "site/assets"
STORE = "fastlane/metadata/android/en-US/images"
BG = (0, 0, 0)

logo = Image.open(SRC).convert("RGB")


def bbox(img, x0=0, x1=None, thr=20):
    a = np.asarray(img.convert("L"))[:, x0:x1]
    ys, xs = np.where(a > thr)
    return x0 + xs.min(), ys.min(), x0 + xs.max() + 1, ys.max() + 1


def keyed(img):
    """Black background -> transparency. Exact: compositing on black restores the original."""
    a = np.asarray(img).astype(np.float32)
    alpha = a.max(axis=2)
    rgb = np.where(alpha[..., None] > 0, a * 255.0 / np.maximum(alpha[..., None], 1), 0)
    out = np.dstack([np.clip(rgb, 0, 255), alpha]).astype(np.uint8)
    return Image.fromarray(out, "RGBA")


MARK = keyed(logo.crop(bbox(logo, 0, 510)))          # emblem only
WORDMARK = keyed(logo.crop(bbox(logo)))              # emblem + "FobHelm"


def fit(img, width):
    h = round(img.height * width / img.width)
    return img.resize((width, h), Image.LANCZOS)


def place(canvas, img, width, cy=None):
    m = fit(img, width)
    x = (canvas.width - m.width) // 2
    y = (canvas.height - m.height) // 2 if cy is None else cy - m.height // 2
    canvas.alpha_composite(m, (x, y))
    return canvas


def square_icon(size, frac=0.78, radius=0.22, round_=False):
    c = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    if round_:
        d.ellipse([0, 0, size - 1, size - 1], fill=255)
    elif radius:
        d.rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * radius), fill=255)
    else:
        d.rectangle([0, 0, size, size], fill=255)
    c.paste(Image.new("RGBA", (size, size), BG + (255,)), (0, 0), mask)
    return place(c, MARK, int(size * frac))


def monochrome(img):
    a = np.asarray(img)
    lum = a[..., :3].max(axis=2).astype(np.float32) * a[..., 3] / 255.0
    alpha = np.clip((lum - 18) * 6, 0, 255).astype(np.uint8)
    out = np.dstack([np.full_like(alpha, 255)] * 3 + [alpha])
    return Image.fromarray(out, "RGBA")


def save(img, path, opaque=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if opaque:
        bg = Image.new("RGB", img.size, BG)
        bg.paste(img, (0, 0), img)
        img = bg
    img.save(path, optimize=True) if path.endswith(".png") else img.save(path, quality=90)
    print("wrote", path, img.size)


# ---- Android launcher icons ----
for dens, legacy in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    d = f"{RES}/mipmap-{dens}"
    save(square_icon(legacy, 0.80, 0.18), f"{d}/ic_launcher.png")
    save(square_icon(legacy, 0.72, round_=True), f"{d}/ic_launcher_round.png")
    fg_size = legacy * 108 // 48
    fg = place(Image.new("RGBA", (fg_size, fg_size), (0, 0, 0, 0)), MARK, int(fg_size * 0.54))
    save(fg, f"{d}/ic_launcher_foreground.png")
    save(monochrome(fg), f"{d}/ic_launcher_monochrome.png")

# ---- Website ----
save(square_icon(192, 0.80, 0.18), f"{SITE}/icon.png")
save(square_icon(512, 0.80, 0.18), f"{SITE}/icon-512.png")
save(square_icon(180, 0.80, 0), f"{SITE}/apple-touch-icon.png", opaque=True)
save(square_icon(32, 0.86, 0.12), f"{SITE}/favicon-32.png")
save(fit(MARK, 144), f"{SITE}/mark.png")  # header/footer emblem

# Social card: swap the old key tile for the new emblem.
og = Image.open(f"{SITE}/og.jpg").convert("RGBA")
ImageDraw.Draw(og).rectangle([66, 74, 166, 172], fill=(19, 19, 19, 255))
m = fit(MARK, 96)
og.alpha_composite(m, (70, 122 - m.height // 2))
save(og, f"{SITE}/og.jpg", opaque=True)

# ---- Store / F-Droid listing ----
save(square_icon(512, 0.80, 0), f"{STORE}/icon.png", opaque=True)
fg = Image.new("RGBA", (1024, 500), BG + (255,))
save(place(fg, WORDMARK, 820), f"{STORE}/featureGraphic.png", opaque=True)

# ---- README / docs ----
save(fit(WORDMARK, 900), "docs/brand/fobhelm-wordmark.png")
save(fit(MARK, 512), "docs/brand/fobhelm-mark.png")
