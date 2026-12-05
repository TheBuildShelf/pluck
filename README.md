# Pluck

Uninstall and debloat Android apps without root, powered by
[Shevery](https://github.com/HmnDev-Tech/shevery) (a Shizuku fork).

> **Early release, not yet tested on a real device.** Uninstalling a user app deletes
> its data for good, and removing system apps can break phone features. Use at your own risk.

## Install

1. Install Shevery and start its service.
2. Download `Pluck.apk` from [Releases](https://github.com/TheBuildShelf/pluck/releases/latest) and install it (Android 7+).
3. Open Pluck, tap the pill at the top and allow it.

## Features

- Uninstall, disable, enable, and restore removed system apps, in batches
- Search and filter by User, System, Disabled, Removed
- Safety filter: Safe, Caution, Risky, Unsafe, Unrated (hold an app for details)
- Undo for disabling and for uninstalling system apps
- Downloads new releases automatically; Android asks you to confirm the install

## Network use

Pluck connects to GitHub only: to check for updates and to download the safety ratings.

## Safety ratings

From the [Universal Android Debloater](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)
list (GPL-3.0), downloaded on your phone and not included here. The ratings are community
advice, not a guarantee. "Safe" is their "Recommended", "Caution" is "Advanced", "Risky" is "Expert".

## Building

Needs `aapt2`, `javac`, `dalvik-exchange`, `zipalign`, `apksigner` and an Android platform jar.
Set `PLUCK_KEYSTORE` and `PLUCK_KEYSTORE_PASSWORD`, then run `bash build.sh`.

## License

MIT. The Shevery connection follows its open-source API (Apache-2.0), including the
`moe.shizuku.api.BinderContainer` wire class.
