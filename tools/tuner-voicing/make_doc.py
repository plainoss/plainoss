"""Puts the scenes written by ListenerScenes (jvmTest) into docs/string-listener.html.

    cd apps/guitar-tuner-mobile
    TUNER_BENCH_DIR=~/.cache/plain-tuner-bench TUNER_SCENES_OUT=/tmp/scenes \
      ./gradlew :shared:cleanJvmTest :shared:jvmTest --tests '*ListenerScenes*' --no-configuration-cache
    python3 ../../tools/tuner-voicing/make_doc.py /tmp/scenes docs/string-listener.html

Each scene's audio is embedded as MP3 (needs ffmpeg) and its input bands as bytes, so the page
stays one file. Only the JSON inside <script id="scenes"> is replaced; the text is edited by hand.
"""
import base64, json, os, re, subprocess, sys

# In page order: file name, button label, one line on what the scene shows.
SCENES = [
    ("quiet", "Quiet room", "A quiet room. Both trackers find the string; the listener-led one two steps later."),
    ("dishes-0", "Dishes, as loud", "Dishes being washed, as loud as the string. The previous tracker waits a second and then reads flat; the listener-led one locks within 0.2 s."),
    ("talker-0", "Talker, as loud", "One talker as loud as the string. The previous tracker follows the voice; the listener-led one shows nothing until the pluck, then the string."),
    ("talker-5below", "Talker, louder", "A talker 5 dB louder than the string. The previous tracker shows the voice before the pluck; the listener-led one needs 0.4 s, then holds the string."),
    ("music-0", "Music, as loud", "Music as loud as the string. Before the pluck both show the music: the listener takes those notes for strings. After it, only the listener-led tracker stays on the string."),
    ("talker-alone", "Talker alone", "A talker and nobody playing. The previous tracker shows a pitch for the second half; the listener-led one shows nothing."),
    ("music-alone", "Music alone", "Music and nobody playing. Both trackers show pitches. This is the limit that remains."),
]
LOW, HIGH = -10.0, 12.0  # band values (log power minus the frame mean) mapped to one byte


def scene(folder, name, title, about):
    d = json.load(open(os.path.join(folder, name + ".json")))
    mp3 = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", os.path.join(folder, name + ".wav"), "-ac", "1", "-ar", "24000", "-b:a", "48k", "-f", "mp3", "-"],
        check=True, capture_output=True,
    ).stdout
    bands = bytes(int(round(255 * min(1.0, max(0.0, (v - LOW) / (HIGH - LOW))))) for step in d["bands"] for v in step)
    d.update(title=title, about=about, bands=base64.b64encode(bands).decode(), audio="data:audio/mpeg;base64," + base64.b64encode(mp3).decode())
    return d


def main(folder, page):
    data = json.dumps([scene(folder, *s) for s in SCENES], separators=(",", ":"))
    html = open(page, encoding="utf-8").read()
    html, n = re.subn(r'(<script id="scenes" type="application/json">).*?(</script>)', lambda m: m.group(1) + data + m.group(2), html, flags=re.S)
    assert n == 1, "scenes script not found"
    open(page, "w", encoding="utf-8").write(html)
    print(f"{page}: {len(SCENES)} scenes, {len(html) // 1024} KB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
