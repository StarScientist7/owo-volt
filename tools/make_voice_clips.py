#!/usr/bin/env python3
"""Pre-record every OWO VOLT phrase with Ava (en-US-AvaMultilingualNeural) so the app speaks offline,
even during a power cut when the router is down.  Safe to re-run: existing clips are skipped.

    python3 tools/make_voice_clips.py           # -> app/src/main/assets/voice/*.ogg
Raw recordings are cached in tools/.voice-raw; each is trimmed (no silence at the ends, so chained
clips flow) and stored as small Opus .ogg in the app.
"""
import asyncio, os, subprocess, sys
import edge_tts

VOICE = "en-US-AvaMultilingualNeural"   # chosen over Sonia, Emma, Asilia and Imani
HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.join(HERE, ".voice-raw")
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "voice")
TRIM = ("silenceremove=start_periods=1:start_threshold=-45dB,areverse,"
        "silenceremove=start_periods=1:start_threshold=-45dB,areverse,apad=pad_dur=0.12")

def s(n, word):  # "1 minute" / "2 minutes"
    return f"{n} {word}{'' if n == 1 else 's'}"

def phrases():
    p = {}
    for n in range(0, 101):  p[f"check_{n}"] = f"Oh-woh, Volt voice check. Battery at {n} percent."   # "Oh-woh," = OWO said as a name
    p["full_100"] = "Battery full, 100 percent. Unplug the charger now."
    for n in range(50, 100): p[f"full_{n}"] = f"Battery at {n} percent. Unplug the charger now."
    for n in range(1, 21):   p[f"low_{n}"] = f"Battery low. {n} percent left."
    for n in range(40, 71):  p[f"hot_{n}"] = f"Warning. Battery is hot, {n} degrees."
    p["hot_unplug"] = "Consider unplugging."
    p["cut_off"] = "Power is off. I'm timing the outage."
    p["back"] = "Power is back, after"
    p["dur_lt1"] = "less than a minute."
    for m in range(1, 60):
        p[f"min_{m}"] = s(m, "minute") + "."
        p[f"and_min_{m}"] = "and " + s(m, "minute") + "."
    # anti-theft
    p["theft_on"] = "Anti-theft on. If the charger is pulled while the phone is locked, I will sound the alarm."
    p["theft_off"] = "Anti-theft off."
    p["theft_back"] = "Anti-theft off. Welcome back."
    p["theft_alarm"] = "Stop! This phone is protected. Put it back now!"
    p["theft_nolock"] = "Anti-theft needs a screen lock. Set a PIN or pattern first."
    for h in range(1, 49):
        p[f"hr_{h}"] = s(h, "hour")            # followed by "and N minutes."
        p[f"hr_{h}_end"] = s(h, "hour") + "."
    # power-cut battery time left (2026-12-23)
    for n in range(21, 51): p[f"cutlvl_{n}"] = f"Power still off. Battery at {n} percent."
    p["left_lt10"] = "Less than 10 minutes left."
    for m in (10, 20, 30, 40, 50): p[f"left_m_{m}"] = f"About {m} minutes left."
    for h in range(1, 31): p[f"left_h_{h}"] = f"About {s(h, 'hour')} left."
    return p

async def main():
    os.makedirs(OUT, exist_ok=True); os.makedirs(RAW, exist_ok=True)
    todo = {k: v for k, v in phrases().items() if not os.path.exists(os.path.join(RAW, k + ".mp3"))}
    print(f"{len(phrases())} phrases, {len(todo)} to record")
    sem = asyncio.Semaphore(6); failed = []

    async def one(key, text):
        async with sem:
            tmp = os.path.join(RAW, key + ".part")
            for attempt in range(3):
                try:
                    await edge_tts.Communicate(text, VOICE).save(tmp)
                    os.replace(tmp, os.path.join(RAW, key + ".mp3")); return
                except Exception as e:
                    await asyncio.sleep(2 * (attempt + 1)); err = e
            failed.append(key); print(f"FAILED {key}: {err}", file=sys.stderr)

    await asyncio.gather(*(one(k, v) for k, v in todo.items()))
    print("failed:", failed if failed else "none")
    made = 0
    for key in phrases():
        src, dst = os.path.join(RAW, key + ".mp3"), os.path.join(OUT, key + ".ogg")
        if os.path.exists(src) and not os.path.exists(dst):
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", src, "-af", TRIM, "-ac", "1",
                            "-c:a", "libopus", "-b:a", "32k", dst], check=True); made += 1
    print(f"trimmed + converted: {made}")
    theft_loop()
    sys.exit(1 if failed else 0)

def theft_loop():
    """ALL HELL BREAKS LOOSE: distorted police yelp + hi-lo + Ava, compressed to the limit (generated here, no copyrighted sound)"""
    dst = os.path.join(OUT, "theft_loop.ogg")
    if os.path.exists(dst): return
    sr = 24000
    yelp = os.path.join(RAW, "yelp.wav"); hilo = os.path.join(RAW, "hilo.wav")
    # yelp: 800-2200 Hz sweep, 7 times a second; tanh() squares the sine off = harsh buzz full of harmonics
    p = "2*PI*(1500*t-700/(2*PI*7)*cos(2*PI*7*t))"
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i",
        f"aevalsrc=0.75*tanh(6*sin({p}))+0.25*tanh(6*sin(2*{p}+1)):s={sr}:d=2.5", yelp], check=True)
    # hi-lo: 1300/2100 Hz square, switching 5 times a second
    f = "if(lt(mod(t\\,0.375)\\,0.1875)\\,1300\\,2100)"
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i",
        f"aevalsrc=tanh(8*sin(2*PI*{f}*t)):s={sr}:d=1.5", hilo], check=True)
    warn = os.path.join(RAW, "theft_alarm.mp3")
    mono = f"aresample={sr},aformat=channel_layouts=mono"
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", yelp, "-i", hilo, "-i", warn, "-i", yelp, "-filter_complex",
        f"[0]{mono}[a];[1]{mono}[b];[2]{mono}," + TRIM + ",highpass=f=300,acompressor=threshold=-30dB:ratio=12:attack=2:release=80:makeup=18[c];"
        f"[3]{mono},atrim=0:1.5[d];[a][b][c][d]concat=n=4:v=0:a=1,"
        "acompressor=threshold=-18dB:ratio=20:attack=1:release=40:makeup=12,alimiter=limit=0.98:attack=1:release=20:level=false",
        "-c:a", "libopus", "-b:a", "96k", dst], check=True)
    print("made theft_loop.ogg (all hell)")

asyncio.run(main())
