#!/usr/bin/env python3
"""Build Play Store / GitHub promo graphics from the brand files and v2.45 screenshots.

Run from the repo root after make_icons.py: python3 make_store_graphics.py
"""
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

STORE = "fastlane/metadata/android/en-US/images"
HERO = "site/assets/hero.jpg"
WORDMARK = "docs/brand/fobhelm-wordmark.png"
SHOTS = "docs/screenshots/v2.45"
BG = (12, 14, 11)
TEXT = (233, 236, 228)
MUTED = (162, 169, 154)
GREEN = (155, 212, 105)
F = "/usr/share/fonts/truetype/lato/"


def font(weight, size):
    return ImageFont.truetype(F + f"Lato-{weight}.ttf", size)


def fit_w(img, w):
    return img.resize((w, round(img.height * w / img.width)), Image.LANCZOS)


def cover(img, w, h, anchor_x=1.0):
    s = max(w / img.width, h / img.height)
    r = img.resize((round(img.width * s), round(img.height * s)), Image.LANCZOS)
    x = round((r.width - w) * anchor_x)
    y = (r.height - h) // 2
    return r.crop((x, y, x + w, y + h))


def left_fade(w, h, solid=0.36, clear=0.78):
    """Alpha mask: opaque background on the left, fading to show the photo on the right."""
    m = Image.new("L", (w, h))
    px = m.load()
    for x in range(w):
        t = x / w
        a = 255 if t < solid else (0 if t > clear else round(255 * (1 - (t - solid) / (clear - solid)) ** 1.6))
        a = max(a, 70)  # keep the photo a little dimmed everywhere
        for y in range(h):
            px[x, y] = a
    return m


def banner(w, h, pad, wm_w, title_px, sub_px, path):
    photo = cover(Image.open(HERO).convert("RGB"), int(w * 0.70), h)
    canvas = Image.new("RGB", (w, h), BG)
    canvas.paste(photo, (w - photo.width, 0))
    canvas.paste(Image.new("RGB", (w, h), BG), (0, 0), left_fade(w, h))
    c = canvas.convert("RGBA")
    d = ImageDraw.Draw(c)

    wm = fit_w(Image.open(WORDMARK).convert("RGBA"), wm_w)
    t1, t2 = "Your entire YubiKey,", "managed from Android."
    sub = "OATH codes · passkeys · PIV · OTP · OpenPGP over USB or NFC"
    ft, fs = font("Black", title_px), font("Regular", sub_px)
    gap = int(title_px * 0.55)
    block_h = wm.height + gap + title_px * 2 + int(title_px * 0.25) + int(sub_px * 1.4) + sub_px
    y = (h - block_h) // 2
    c.alpha_composite(wm, (pad - int(wm_w * 0.01), y))
    y += wm.height + gap
    d.text((pad, y), t1, font=ft, fill=TEXT)
    y += int(title_px * 1.12)
    d.text((pad, y), t2, font=ft, fill=GREEN)
    y += int(title_px * 1.12) + int(sub_px * 1.2)
    d.text((pad, y), sub, font=fs, fill=MUTED)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    c.convert("RGB").save(path, optimize=True)  # 24-bit, no alpha (Play requirement)
    print("wrote", path, c.size)


# Play feature graphic (1024x500) and GitHub social preview (1280x640)
banner(1024, 500, 64, 330, 50, 21, f"{STORE}/featureGraphic.png")
banner(1280, 640, 84, 420, 64, 26, "docs/brand/github-social-preview.png")

# Play phone screenshots: 1080x1920 (9:16) with a caption above a framed screenshot.
CAPTIONS = [
    ("accounts", "Authenticator codes", "Your OATH codes, one tap away"),
    ("fido2", "Passkeys", "FIDO2 PIN, security settings and passkeys"),
    ("smart-card", "PIV smart card", "Certificates and slots, no computer needed"),
    ("otp-configure", "OTP slots", "Yubico OTP, challenge-response, HOTP"),
    ("openpgp-keys", "OpenPGP", "Key status, PINs and touch policies"),
    ("home", "USB or NFC", "Plug in or tap. FobHelm does the rest"),
]
W, H = 1080, 1920
glow = Image.new("RGB", (W, H), BG)
gd = ImageDraw.Draw(glow)
gd.ellipse([W * 0.1, H * 0.35, W * 0.9, H * 1.05], fill=(40, 70, 28))
glow = glow.filter(ImageFilter.GaussianBlur(160))
mark = fit_w(Image.open("docs/brand/fobhelm-mark.png").convert("RGBA"), 120)
for i, (name, title, line) in enumerate(CAPTIONS, 1):
    c = glow.copy().convert("RGBA")
    d = ImageDraw.Draw(c)
    c.alpha_composite(mark, ((W - mark.width) // 2, 70))
    for text_, f_, fill, y in ((title, font("Black", 76), TEXT, 170), (line, font("Regular", 40), MUTED, 268)):
        tw = d.textlength(text_, font=f_)
        d.text(((W - tw) / 2, y), text_, font=f_, fill=fill)
    shot = Image.open(f"{SHOTS}/{name}.webp").convert("RGB")
    sw = 660
    shot = shot.resize((sw, round(shot.height * sw / shot.width)), Image.LANCZOS)
    x, y = (W - sw) // 2, 380
    bez = 18
    frame = Image.new("RGBA", (sw + bez * 2, shot.height + bez * 2), (0, 0, 0, 0))
    ImageDraw.Draw(frame).rounded_rectangle([0, 0, frame.width - 1, frame.height - 1], 64, fill=(8, 8, 8, 255), outline=(70, 76, 66, 255), width=3)
    sm = Image.new("L", shot.size, 0)
    ImageDraw.Draw(sm).rounded_rectangle([0, 0, sw - 1, shot.height - 1], 48, fill=255)
    frame.paste(shot, (bez, bez), sm)
    shadow = Image.new("RGBA", (frame.width + 120, frame.height + 120), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([60, 70, frame.width + 60, frame.height + 70], 64, fill=(0, 0, 0, 170))
    c.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(30)), (x - bez - 60, y - bez - 60))
    c.alpha_composite(frame, (x - bez, y - bez))
    out = f"{STORE}/phoneScreenshots/{i}_{name}.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    c.convert("RGB").save(out, optimize=True)
    print("wrote", out)
