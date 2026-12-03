#!/usr/bin/env python3
"""
Turns the "Nothing glyph" icon pack (512x512 white glyphs on a near-black
tile) into the 32x32 white-on-transparent PNGs the launcher draws.

    python3 tools/make_glyphs.py path/to/nothing_glyph_icon_pack.zip

Output goes to app/src/main/assets/glyphs/<key>.png (needs Pillow).

IMPORTANT: several file names in the original pack do not match what the
picture shows (camera.png is a gear, settings.png is a person, ...). The
table below is therefore keyed by what each file actually looks like, and
the launcher only ever refers to the glyph keys on the left.
"""
import io
import os
import sys
import zipfile

from PIL import Image

SIZE = 32          # the app menu draws icons at exactly 32x32 pixels
FIT = 27           # longest side of the glyph inside that canvas
LOW, HIGH = 45, 190   # luminance range that maps to alpha 0..1

# glyph key -> file name inside the zip (file names are NOT reliable)
GLYPHS = {
    "airplane": "airplane_mode.png",
    "battery": "battery.png",
    "bluetooth": "bluetooth.png",
    "calculator": "calculator.png",
    "calendar": "calendar.png",
    "settings": "camera.png",       # the file called camera.png is a gear
    "chrome": "chrome.png",
    "clock": "clock.png",
    "image": "contacts.png",        # mountain + sun
    "telegram": "discord.png",      # paper plane
    "document": "documents.png",
    "download": "downloads.png",
    "drive": "drive.png",
    "files": "files.png",
    "folder": "folder.png",
    "message": "gallery.png",       # chat bubble with three dots
    "games": "games.png",
    "gmail": "gmail.png",
    "instagram": "instagram.png",
    "linkedin": "linkedin.png",
    "lock": "lock.png",
    "maps": "maps.png",
    "camera": "messages.png",       # camera
    "microphone": "microphone.png",
    "netflix": "netflix.png",
    "notes": "notes.png",
    "phone": "phone.png",
    "photos": "photos.png",         # pinwheel
    "pinterest": "pinterest.png",
    "play_store": "play_store.png",
    "power": "power.png",
    "reddit": "reddit.png",
    "search": "search.png",
    "security": "security.png",
    "contacts": "settings.png",     # person
    "signal_bars": "signal.png",
    "snapchat": "snapchat.png",
    "spotify": "spotify.png",
    "discord": "telegram.png",      # game-controller face
    "tiktok": "tiktok.png",
    "translate": "translate.png",
    "trash": "trash.png",
    "voice_recorder": "voice_recorder.png",
    "weather": "weather.png",
    "whatsapp": "whatsapp.png",
    "rss": "wifi.png",              # dot + two arcs
    "x": "x.png",
    "youtube": "youtube.png",
}


def to_glyph(img):
    g = img.convert("L")
    alpha = g.point(lambda v: 0 if v <= LOW else
                    255 if v >= HIGH else int((v - LOW) * 255 / (HIGH - LOW)))
    box = alpha.point(lambda v: 255 if v > 64 else 0).getbbox()
    if box is None:
        return None
    alpha = alpha.crop(box)
    w, h = alpha.size
    k = FIT / max(w, h)
    nw, nh = max(1, round(w * k)), max(1, round(h * k))
    alpha = alpha.resize((nw, nh), Image.LANCZOS)
    canvas = Image.new("L", (SIZE, SIZE), 0)
    canvas.paste(alpha, ((SIZE - nw) // 2, (SIZE - nh) // 2))
    out = Image.new("RGBA", (SIZE, SIZE), (255, 255, 255, 0))
    out.putalpha(canvas)
    return out


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    dest = os.path.join(os.path.dirname(__file__), "..", "app", "src",
                        "main", "assets", "glyphs")
    os.makedirs(dest, exist_ok=True)
    with zipfile.ZipFile(sys.argv[1]) as z:
        names = {os.path.basename(n): n for n in z.namelist()}
        for key, fname in GLYPHS.items():
            data = z.read(names[fname])
            out = to_glyph(Image.open(io.BytesIO(data)))
            out.save(os.path.join(dest, key + ".png"), optimize=True)
    print("wrote %d glyphs to %s" % (len(GLYPHS), os.path.normpath(dest)))


if __name__ == "__main__":
    main()
