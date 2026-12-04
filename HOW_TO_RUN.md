# HOW TO RUN (step by step)

## Phase 1: See the design (no Firebase, no internet account needed)
The app starts in **DEMO MODE** automatically because `app/google-services.json` does not exist yet.
Everything on screen works with fake data, including the flashing alarm.

### Step 1: Install Android Studio (your PC)
1. Download from https://developer.android.com/studio and install (Next, Next, Finish).
2. First start: choose "Standard" setup. It downloads the Android SDK (about 3-5 GB, needs internet).

### Step 2: Open the project
1. Android Studio > **Open** > choose the folder `d:\Project Connect` > OK > "Trust project".
2. Wait for the bottom bar "Gradle sync" to finish (first time 5-15 min). It downloads everything itself.
3. If it shows an error, copy the red text and send it to me.

### Step 3: Choose where to run (pick ONE)
**A. Your real Android phone (best: flash, vibration and alarm really work)**
1. Phone: Settings > About phone > tap **Build number** 7 times (developer mode).
2. Settings > Developer options > turn on **USB debugging**.
3. Connect by USB, tap "Allow" on the phone.
4. Your phone name appears in the top device dropdown of Android Studio.

**B. Emulator (virtual phone on your PC, good for checking layouts)**
1. Android Studio: Tools > Device Manager > **Create device** > Pixel 7 > Next > pick a system image (Tiramisu / API 34) > Download > Finish.
2. Press the play button next to it. Torch/flash won't flash on an emulator, but the screen flashing, sound and layout do.

### Step 4: Run
Press the green **Run (play)** button. The app installs and opens.

### Step 5: What to check
- **Student**: fill name and class > Register > press "Preview an URGENT alert".
- **Faculty** (go back via "Switch role"): any code works in demo > pick group > message > Send Test.
- Switch Test mode off and press SEND ALERT NOW: demo shows the alert on the same phone and adds it to History.

## Phase 2: Real backend (after you like the design)
Follow README.md part A and B (Firebase, google-services.json, deploy functions).
When `google-services.json` is present the DEMO banner disappears and real students receive real alerts.
