# Sky Img

Android app for flashing a single `.img` file to a Xiaomi device in fastboot mode. The phone running the app connects to the target device with a USB OTG cable.

Sky Img is the Android version of the FLASH FILE IMG menu in [Sky Flasher](https://github.com/skypin969/sky-flasher). Sky Flasher runs in Termux and is not changed by this project.

## Status

Work in progress. The current stage has the main screen only. USB detection, flashing, and the menu after a flash are added in later stages.

## Open in Android Studio

1. Open the `sky-img` folder in Android Studio.
2. Wait for Gradle sync to finish. The project uses JDK 17.
3. Run the `app` configuration on a phone with Android 8.0 (API 26) or newer.
