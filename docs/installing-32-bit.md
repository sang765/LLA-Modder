# 32-bit installation troubleshooting

LLAM ships separate `arm64-v8a`, `armeabi-v7a`, and `universal` APKs. Use the
`armeabi-v7a` APK on a 32-bit device. The `universal` APK contains both ABIs and
is a safe choice when you are unsure. The in-app updater picks the ABI reported
by the device.

If the package installer says **App not installed as package appears to be
invalid**, work through these checks in order.

1. **Confirm the download is complete.** A partial download or an HTML error
   page saved with a `.apk` extension produces this error. Compare the file size
   with the release page and download it again from the release page.
2. **Check for a conflicting installation.** If LLAM or LeviLauncher is already
   installed, the new APK may be older than the installed build or signed with a
   different key. Back up your data, uninstall the conflicting app, and install
   the APK you want. The in-app updater now refuses older or differently signed
   APKs and explains the problem before trying to install.
3. **Free storage and allow the source.** Make sure the device has enough free
   space, and allow installation from unknown sources for the file manager or
   browser you used.
4. **Get the exact error.** Use Android Debug Bridge:

   ```sh
   adb install -r LLAM-v1.7.8-m18-armeabi-v7a-release.apk
   ```

   The output distinguishes the common causes:

   - `INSTALL_FAILED_VERSION_DOWNGRADE`: the installed version is newer. Update
     to a newer release or uninstall and reinstall after backing up.
   - `INSTALL_FAILED_UPDATE_INCOMPATIBLE`: the installed app is signed with a
     different key. Uninstall the conflicting app after backing up.
   - `INSTALL_PARSE_FAILED_INVALID_APK` or `INSTALL_FAILED_INVALID_APK`: the
     file is incomplete, corrupt, or not an APK. Re-download it.
   - `INSTALL_FAILED_NO_MATCHING_ABIS`: the APK has no native library for the
     device. Use the `armeabi-v7a` or `universal` APK on a 32-bit device.

   You can also inspect the package manager log with `adb logcat` and look for
   `PackageManager` or `PackageInstaller` around the install attempt.
5. **Use the right APK.** A 32-bit device needs the `armeabi-v7a` APK; the
   `universal` APK also works. A 64-bit device can use `arm64-v8a` or
   `universal`.

Every release APK is checked by CI before it is uploaded. The check covers the
ZIP structure, ELF architecture of every native library, core library
presence, APK signature schemes, zip alignment, and consistency between the
universal and standalone APKs. If a release fails the check, it is not
published.
