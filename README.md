# Sky Img

Android app for flashing a single `.img` file to a Xiaomi device in fastboot mode. The phone running the app connects to the target device with a USB OTG cable.

Sky Img is the Android version of the FLASH FILE IMG menu in [Sky Flasher](https://github.com/skypin969/sky-flasher). Sky Flasher runs in Termux and is not changed by this project.

## Status

Work in progress. The screens of the FLASH FILE IMG flow are in place: the partition menu with slot options, the file list, the fastboot prompt, the log, and the menu after a flash. The app asks for "All files access" first, then lists the `.img` files the same way Sky Flasher does. The device steps find a phone in fastboot mode over USB OTG, ask for USB permission, and run `set_active`, `getvar current-slot`, `reboot`, and `reboot-bootloader`. Flashing sends the chosen file to the chosen partition after a confirmation. Files larger than the phone's download limit are not split yet.

## Open in Android Studio

1. Open the `sky-img` folder in Android Studio.
2. Wait for Gradle sync to finish. The project uses JDK 17.
3. Run the `app` configuration on a phone with Android 11 (API 30) or newer.
