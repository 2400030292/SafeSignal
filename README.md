# Project Connect (Faculty → Students alert app)

One Android app, two roles:
- **Faculty** sends a message to all students or one class. The message ends with `Location: <area, city>` (from the faculty's GPS).
- **Student** phones get it instantly (even with the app closed). **Urgent** messages make the phone flash the screen and torch, vibrate and ring loudly like a severe-weather alert. Students tap **"I got it"**, and faculty see who has seen it.

No SMS or call permissions, so the app is Play-Store friendly. Calling was removed.

## How it works
```
Faculty app --> Firebase Cloud Function (checks faculty code) --> Firebase Cloud Messaging --> Student apps
Student app --> "seen" --> Cloud Function --> History tab on faculty phone
```

## One-time setup (about 30 minutes)

### A. Firebase project
1. Go to https://console.firebase.google.com and create a project.
2. Add an **Android app** with package name `com.projectconnect.emergency`.
3. Download `google-services.json` and put it in `d:\Project Connect\app\`. **The app will not build without it.**
4. Build > Firestore Database > Create database (production mode, region `asia-south1` Mumbai).
5. Upgrade to the **Blaze** plan. Cloud Functions require it. A card is needed, but a class of 300 stays inside the free quota (about Rs 0).

### B. Deploy the backend
Install Node 20 and run, in `d:\Project Connect`:
```
npm install -g firebase-tools
firebase login
firebase use --add            # pick your project
firebase functions:secrets:set FACULTY_CODE     # type the secret code for faculty
cd functions && npm install && cd ..
firebase deploy --only functions,firestore
```
Faculty log in to the app with that FACULTY_CODE. Keep it private.

### C. Build the app
Open the folder in Android Studio, let it sync, and run on a phone. Delete the two empty files `SmsSender.kt` and `DeliveryUi.kt` if you like.

## Using it
1. **Students:** install, choose *Student*, enter name and class (e.g. `CSE-A`), tap Register. Press *Test alarm* to see what an alert looks like.
2. **Faculty:** choose *Faculty*, enter name and code. On the *Send* tab, pick ALL or a class, type or pick a quick message, choose Urgent or Normal, and send. **Test mode is ON by default**: it only shows the alert on your own phone. Switch it off to go live.
3. *History* tab: tap an alert to see who has seen it and who hasn't.

## Notes
- Needs internet on both phones.
- Phone makers' battery savers (Xiaomi, Oppo, Vivo, Samsung) can delay alerts. Tell students to set the app's battery usage to *Unrestricted*.
- Android 14+ may need students to allow "full-screen notifications" for the screen to pop up on its own. The alarm and notification still work without it.
- The alarm rings up to 60 seconds, or until the student taps Stop.
- Location is the faculty phone's position when sending. If GPS is off, the message says `Location: unavailable`.

## Publishing on Google Play
1. Play Console account (US$25). New personal accounts must run a closed test with 12 testers for 14 days first.
2. Create a signing key: `keytool -genkey -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias connect`, then create `keystore.properties` in the project root with `storeFile=release.jks`, `storePassword=...`, `keyAlias=connect`, `keyPassword=...`.
3. Build > Generate Signed App Bundle, then upload the `.aab`.
4. You need a 512x512 icon, screenshots, and a **privacy policy URL**. Say that it collects name, class and a notification token, and the faculty's location when a message is sent.
5. In the Play "Data safety" form, declare name, location (faculty only) and device ID (token).
6. Alert apps with loud alarms and full-screen notifications should be described honestly as "class announcements". Don't call it an emergency/disaster service, because Play has extra rules for those.

I could not compile this here, so the first Gradle sync may need small fixes. Send me any error text.
