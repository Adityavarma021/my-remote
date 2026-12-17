# My Remote + HQ Launcher for your Sony Bravia

Two private apps from one project:
- **My Remote** (phone): the remote control, with Kids mode.
- **HQ Launcher** (TV): a new home screen with 4 skins (Neon, Midnight, Crimson, Forge), your own wallpapers and Kids mode that runs on the TV itself.

## My Remote (phone)

A private Android app that controls your Sony Bravia (Android TV / Google TV) over Wi-Fi.
It uses the same pairing method as Google's own TV app, so nothing needs to be installed on the TV.

**What it does**
- Remote: D-pad or touchpad, OK, Back, Home, Menu, volume with level bar, mute, play/pause, rewind, fast forward,
  power, TV input, TV settings, typing on the TV, quick-open for YouTube, YouTube Kids, Netflix, Prime Video and Hotstar.
- The phone's own volume buttons change the TV volume while the app is open.
- Kids mode (behind a 4-digit parent PIN): daily TV time limit, bedtime, volume cap, allowed/blocked apps.
  When time is up it turns the TV off. Parents add 15 minutes with the PIN.

---

## Option A: get the APK from GitHub (no Android Studio needed)

1. Create a **private** repository on github.com (for example `my-remote`).
2. Upload everything in this folder: **Add file › Upload files**, then drag in the folder's contents.
   - The `.github` folder is hidden on Mac and Windows. If it doesn't upload, use **Add file › Create new file**,
     name it `.github/workflows/build.yml`, and paste in the contents of that file from this folder.
3. Open the **Actions** tab. The "Build APKs" run starts by itself (or press **Run workflow**). It takes about 5 minutes.
4. When it shows a green tick, open the run and download **MyRemote-and-HQLauncher** at the bottom.
   Unzip it: you get `MyRemote.apk` (phone), `HQLauncher.apk` (TV) and the TV setup scripts.

## Option B: Android Studio

Open this folder in Android Studio, let it sync, then **Build › Build App Bundle(s) / APK(s) › Build APK(s)**.

## Install on each phone

1. Send the `.apk` to the phone (WhatsApp to yourself, Google Drive or a USB cable).
2. Tap it. Android asks to allow installing from that app: allow it, then **Install**.
3. Every family phone can have it. Each phone pairs once.

Updates install over the old version, because every build is signed with the same key in `keystore/`.
Keep the repository private: that key is in it.

## First time

1. Phone and TV on the same Wi-Fi, TV switched on.
2. Open **My Remote**. Your Bravia appears under "Connect your TV". Tap **Pair**.
3. A 6-character code appears on the TV. Type it in the app. Done.

If the TV doesn't appear, type its IP address (on the TV: Settings › Network & Internet › your Wi-Fi network).

## Kids mode: good to know

- Open the **Kids** tab, set a parent PIN, then switch Kids mode on.
- It works while a phone with the app is connected to the TV. Leave the app open in the background at home.
- Blocking apps needs the TV to report which app is open. Some Sony models don't, so test it once:
  switch Kids mode on, open a blocked app on the TV and see whether it goes back to Home.
- It's a helper, not a hard lock: the physical remote can still turn the TV back on.
- If YouTube Kids or Hotstar doesn't open from the quick-launch row, the app name on your TV differs. Tell Claude and it can update the link.

---

# HQ Launcher (TV home screen)

**What it does**
- Replaces Google's home screen. Your apps show with their own original banners.
- 4 skins with the same layout: **Neon**, **Midnight**, **Crimson**, **Forge**. Change any time in **Themes**.
- Each skin keeps its own wallpaper, and Kids home has a separate one.
- **All apps**: hold OK on an app to pin it to (or remove it from) the home row.
- **Kids mode on the TV**: only allowed apps, daily time limit, bedtime, parent PIN.
  It works with any remote, and no phone needs to be connected.
- **From your phone**: open `http://<TV-IP>:8765` in the phone's browser (same Wi-Fi) to switch the skin
  or upload a wallpaper. In My Remote, the ⋮ menu has **TV theme & wallpaper**, which opens that page.

## Install (one time, from a laptop on the same Wi-Fi)

1. **On the TV**: Settings › System › About › tap **Build** 7 times until it says you're a developer.
   Then Settings › System › Developer options › turn on **USB debugging**.
2. **Find the TV's IP address**: Settings › Network & Internet › your Wi-Fi network (for example `192.168.1.50`).
3. **On the laptop**: download Google's free **SDK Platform-Tools** (it contains `adb`) and unzip it.
   Put `HQLauncher.apk` and the `tv-setup` scripts in that same folder.
4. Open a terminal in that folder and run:
   - Windows: `setup-tv.bat 192.168.1.50`
   - Mac/Linux: `./setup-tv.sh 192.168.1.50`
5. The TV asks **Allow USB debugging?** the first time. Tick "Always allow" and press OK. If the script stopped, run it again.
6. Press **Home** on the remote: HQ Launcher is now your home screen.

The script installs the app, gives Kids mode its two permissions (to see which app is open and to come back to the front)
and switches off Google's home screen.

**To undo everything**: `restore-tv.bat 192.168.1.50` (or `./restore-tv.sh`). Google's home screen comes back and HQ Launcher is removed.

**Updating**: run `setup-tv` again with the new `HQLauncher.apk`. Your skin, wallpapers and Kids settings stay.

**Bloatware**: `list-apps.bat 192.168.1.50` saves every app on the TV to `tv-apps.txt`. Send that file to Claude
to get a safe clean-up script for your exact model.

## Good to know
- A big Sony system update can switch Google's home screen back on. If that happens, run `setup-tv` again.
- The phone page (port 8765) only works inside your home Wi-Fi. Anyone on your Wi-Fi can change the skin or wallpaper, nothing else.
- Kids mode: press the face icon at the top right (or Kids mode › Start). The first time, you choose a 4-digit parent PIN.
  To leave Kids mode, press **Parent** and enter the PIN. When time is up, the TV shows "See you tomorrow" until a parent adds time.
- In Kids mode, opening any app that isn't allowed (even from the remote's Netflix button) brings the kids' home screen back.
