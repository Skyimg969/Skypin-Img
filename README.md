# Sky Img

Android app for flashing one `.img` file to a phone in fastboot mode. The phone running the app connects to the target phone with a USB OTG cable.

## Warning

Flashing overwrites a partition on the target phone. A wrong file or a wrong partition can stop the phone from starting. Back up anything important first, check the file name and the partition before you confirm, and flash only files that match your phone.

## Requirements

- Android 11 (API 30) or newer on the phone that runs the app.
- A USB OTG cable, and the target phone in fastboot mode.
- The "All files access" permission, so the app can find `.img` files.

## Download

Get the APK from the [Releases](https://github.com/Skyimg969/Skypin-Img/releases) page. The current release is a debug build, so Android may ask you to allow installs from this source.

## Status

Work in progress. These parts work now:

- Partition menu with slot options: switch to slot a, switch to slot b, and check the current slot.
- File list of `.img` files, found the same way as in Sky Flasher.
- Confirmation popup before any flash starts.
- Log of the fastboot output, and the menu after a flash.

Not done yet: files larger than the phone's download limit are not split.

## Build from source

Requires JDK 17.

- In Android Studio: open the project folder (the one that contains `settings.gradle.kts`), wait for Gradle sync, then run the `app` configuration.
- From a terminal: `gradle :app:assembleDebug`. The APK is written to `app/build/outputs/apk/debug/`.
