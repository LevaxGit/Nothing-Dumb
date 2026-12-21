Nothing-style glyph icons used by the launcher's Monochrome icon style.

32x32, white on transparent. Generated from "nothing_glyph_icon_pack.zip" by
tools/make_glyphs.py (run it again if you change the size or the pack).

Notes
- The original pack was made with an AI image generator. Several of its file
  names did not match the picture (camera.png was a gear, settings.png a
  person, ...). The files here are named by what they show.
- `tasks.png`, `snake.png`, `video.png`, `other_apps.png`, `wifi.png`,
  `sound.png`, `torch.png` and the newer `weather.png` come from the owner's
  "nothing_plain_black_icons" set (dark tiles, white glyphs), converted to
  the same 32x32 white-on-transparent format with the same alpha threshold as
  `tools/make_glyphs.py`.
- Logos of services (WhatsApp, Instagram, Spotify, ...) are simplified
  look-alikes of trademarked logos. Think about that before shipping the
  launcher publicly, and remove glyphs you are not comfortable with (the app
  falls back to the app's own monochrome icon when a glyph is missing).
- The glyph for each app is chosen in GlyphIcons.java.
