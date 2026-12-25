# Driver Switcher

Finds the graphics drivers on an Android phone and lets you choose one for each app. This can fix games that only show a black screen.

One-time setup, from a PC or Termux:

    adb shell pm grant com.yahia.angleswitcher android.permission.WRITE_SECURE_SETTINGS

It can also download custom drivers from GitHub. Those only work in apps that load their own driver, such as some emulators.

GitHub Actions builds the APK on every push.
