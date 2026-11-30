# ◢ OWO//VOLT

**Battery guardian for Android: a voice that tells you when to unplug, a timer that logs every power cut, and an anti-theft alarm that films whoever pulls your charger.**

Part of the **OWO** family, alongside [OWO TIK](https://github.com/StarScientist7/owo-tik).

<p align="center">
  <img src="docs/screens/main.png" width="23%"> <img src="docs/screens/storm.png" width="23%"> <img src="docs/screens/terminal.png" width="23%"> <img src="docs/screens/crimson.png" width="23%">
</p>

## What it does

### 🔌 Unplug alarm
At **100%** (or any level you choose, 50–100%), a voice says *"Battery full, 100 percent. Unplug the charger now."* It repeats every minute, up to 5 times, until you unplug.

### ⚡ Power-cut timer
Leave the phone charging. If the power goes off, OWO VOLT notices the charger has lost power while nobody is holding the phone, and starts a timer:

> *"Power is off. I'm timing the outage."* … *"Power is back, after 2 hours and 14 minutes."*

Every outage is logged, e.g. **"This week: 4 cuts · 7 h 40 min without power"**. It works offline, which matters because the router is off too.

### 🚨 Anti-theft mode
Arm it while charging in a public place (it asks every time you plug in). If the charger is pulled while the phone is **locked**:

- a **harsh siren** and *"Stop! This phone is protected. Put it back now!"* play at full volume, and turning the volume down doesn't help
- the screen **strobes** red and white and the **flash blinks**
- the **front camera films the thief**, with sound, and comes straight back if they turn the screen off
- **only unlocking the phone** (PIN, pattern or face) stops it. Then the video plays back for you.

### Also
- 🔋 **Low battery** warnings at 20% and 10%, and 🌡 **too hot** warnings at 45 °C
- Live gauge: charge %, current in mA / W, temperature, voltage and health
- **5 theme packs** with a live animated background: ⚡ **lightning storms** strike down the screen and crackle across the title (or choose STILL to save battery)

## Install

1. Download the APK from **[Releases](../../releases)**. Android 10+.
2. Open OWO VOLT and allow notifications.
3. Tap the warning banner to turn on **OWO VOLT keep-alive** (Settings → Accessibility).
4. For anti-theft: you need a **screen lock** (PIN, pattern or password), and you allow camera and microphone when you first arm it.

### Why an accessibility service?
Some phones (TECNO / Infinix / itel with HiOS, and others) **freeze background apps**, even protected ones. OWO VOLT's *keep-alive* is an accessibility service that **does nothing and reads nothing**: it has no capabilities, can't see the screen, and only listens to its own app. Those systems never freeze apps that have one switched on. See [`KeepAlive.kt`](app/src/main/java/com/owo/volt/KeepAlive.kt) and [`keepalive.xml`](app/src/main/res/xml/keepalive.xml); it's only a few lines.

> ⚠️ **Force-stopping OWO VOLT** (App info → Force stop, or some "memory cleaner" buttons) makes Android switch the keep-alive **off**. The app shows a warning banner when that happens; tap it to switch it back on.

## How it tells a power cut from you unplugging

Many phones light the screen for about 10 s whenever the charger goes in or out, so "screen on" alone means nothing. OWO VOLT waits **20 seconds** after the charger drops:
- screen still on, or the phone was unlocked → **you** unplugged it (it asks, just in case)
- screen dark and nobody unlocked it → **power cut**

If you unplug and put the phone down without unlocking it, it may log a false cut. Tap **POWER IS BACK** to close it.

## Build

```bash
git clone https://github.com/StarScientist7/owo-volt && cd owo-volt
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
JAVA_HOME=/path/to/jdk-17 ./gradlew assembleDebug
```

The voice clips are already in `app/src/main/assets/voice/`. To re-record them (or use another voice), run `pip install edge-tts`, then `python3 tools/make_voice_clips.py`. It also makes the siren from pure maths, so no recorded sound is used.

## Credits & notices

- **Voice:** *Ava* (`en-US-AvaMultilingualNeural`), a Microsoft Azure neural voice, recorded with [edge-tts](https://github.com/rany2/edge-tts). OWO VOLT is **not affiliated with or endorsed by Microsoft**. The clips will be removed on request from the rights holder.
- **Siren:** generated from maths by `tools/make_voice_clips.py` (two-tone yelp and hi-lo), so it isn't a recording.
- **Camera:** [CameraX](https://developer.android.com/jetpack/androidx/releases/camera) (Apache 2.0).

## Use it responsibly

Anti-theft films whoever holds the phone when the alarm goes off. Only arm it on your own phone, and check the laws on recording people where you live.

## Licence

**GNU GPL v3.0**. See [LICENSE](LICENSE).
