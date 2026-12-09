# OWO Volt

**Battery guardian for Android: a voice that tells you when to unplug, a timer that logs every power cut, and an anti-theft alarm that films whoever pulls your charger.**

Part of the **OWO** family, alongside [OWO Planner](https://github.com/StarScientist7/owo-planner), [OWO TIK](https://github.com/StarScientist7/owo-tik), [OWO Buzz](https://github.com/StarScientist7/owo-buzz), [OWO Sentinel](https://github.com/StarScientist7/owo-sentinel), [OWO DROP](https://github.com/StarScientist7/owo-drop), and the desktop [OWO Match Centre](https://github.com/StarScientist7/DLS-match-centre).

<p align="center">
  <img src="docs/screens/panel.png" width="40%">
</p>

## What it does

### 🔌 Unplug alarm
At **100%** (or any level you choose, 50–100%), a voice says *"Battery full, 100 percent. Unplug the charger now."* It repeats every minute, up to 5 times, until you unplug.

### ⚡ Power-cut timer
Every time the charger is unplugged, OWO Volt asks: **"Was that a power cut?"** (a notification and a panel in the app).
- **Yes** starts the outage timer from the moment the charger lost power.
- **No answer in 5 minutes** counts it as a power cut, so cuts at night still get logged. Exception: if you unplug right after the *"battery full"* alarm, no answer means it was you.
- If the power comes back before you answer, it asks about the whole gap (*"off 23:10 → 06:40, log it?"*).

> *"Power is off. I'm timing the outage."* … *"Power is back, after 2 hours and 14 minutes."*

Every outage is logged, e.g. **"This week: 4 cuts · 7 h 40 min"**, with a bar for each. Tap an entry to remove it. It works offline, which matters because the router is off too.

### 🚨 Anti-theft mode
Arm it while charging in a public place (it asks every time you plug in). If the charger is pulled while the phone is **locked**:

- a **harsh siren** and *"Stop! This phone is protected. Put it back now!"* play at full volume, and turning the volume down doesn't help
- the screen **strobes** red and white and the **flash blinks**
- the **front camera films the thief**, with sound, and comes straight back if they turn the screen off
- **only unlocking the phone** (PIN, pattern or face) stops it. Then the video plays back for you.

### ⛑ Meet OWO
A little engineer in an amber hard hat lives at the top of the panel. He tightens the panel's screws, checks the dial with a multimeter, recharges himself, catches sparks in a jar and naps late at night with his headlamp off. He cheers when you plug in, tells you when it's time to unplug, fans himself when the phone runs hot, holds up a lantern during a power cut and stands guard while the charger guard is armed. Tap him to say hi, or pick him up and drop him. He never appears on the thief alarm screen.

### Also
- 🔋 **Low battery** warnings at 20% and 10%, and 🌡 **too hot** warnings at 45 °C
- Readouts for temperature, voltage, health and current (mA / W)
- **A short tour** on first open, plus occasional "did you know?" tips
- **Updates itself:** when a new version is out, it offers it in the app (no GitHub hunting). On free Wi-Fi it downloads the update in the background, so installing is one tap

## The look: an instrument panel
A dark graphite panel with one warm amber colour (red only for danger, green only for full), the **B612** cockpit font, and a real **analogue meter**: the needle swings in on a spring, with a red low zone and a red mark at your unplug-alarm level.

⚡ **Lightning only when something electrical happens:** a bolt strikes from the lamp into the dial when you plug in, sparks crackle at the needle tip while charging, and a distant storm flickers behind the panels during a power cut.

## Install

1. Download the APK from **[Releases](../../releases)**. Android 10+.
2. Open OWO VOLT and allow notifications.
3. Tap the warning banner to turn on **OWO VOLT keep-alive** (Settings → Accessibility).
4. For anti-theft: you need a **screen lock** (PIN, pattern or password), and you allow camera and microphone when you first arm it.

### Why an accessibility service?
Some phones (TECNO / Infinix / itel with HiOS, and others) **freeze background apps**, even protected ones. OWO VOLT's *keep-alive* is an accessibility service that **does nothing and reads nothing**: it has no capabilities, can't see the screen, and only listens to its own app. Those systems never freeze apps that have one switched on. See [`KeepAlive.kt`](app/src/main/java/com/owo/volt/KeepAlive.kt) and [`keepalive.xml`](app/src/main/res/xml/keepalive.xml); it's only a few lines.

> ⚠️ **Force-stopping OWO VOLT** (App info → Force stop, or some "memory cleaner" buttons) makes Android switch the keep-alive **off**. The app shows a warning banner when that happens; tap it to switch it back on.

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
- **Font:** [B612](https://github.com/polarsys/b612) by Airbus and the B612 Project (SIL Open Font Licence 1.1, see `app/src/main/assets/fonts/OFL.txt`).
- **Camera:** [CameraX](https://developer.android.com/jetpack/androidx/releases/camera) (Apache 2.0).

## Use it responsibly

Anti-theft films whoever holds the phone when the alarm goes off. Only arm it on your own phone, and check the laws on recording people where you live.

## Privacy

Your battery readings and power-cut log stay on your phone. No account, no ads, no location tracking.

So the developer can see how many phones use OWO Volt (right now, and ever), the app sends a few **anonymous** numbers to the OWO stats server (Google Firebase):

- a random ID made on first launch (not linked to your name, number, Google account or phone serial)
- once a day: the app version, your country (from the mobile network or SIM, not GPS), phone model, Android version, how many times you opened the app, and how many power cuts were logged that day
- while the app is on screen: a tiny "I'm here" ping every 3 seconds, so the live count stays accurate (about 2 MB per hour of screen time; nothing when the app is closed)

Only the developer can read these numbers.

## Support OWO ♥

OWO apps are free, with no ads, made by one person. If one of them made your day easier, a small tip helps keep them coming:

**MTN Mobile Money: 0780 449828**

(In the app: About → *Support OWO* copies the number and opens the MoMo menu for you.)

## Licence

**GNU GPL v3.0**. See [LICENSE](LICENSE).
