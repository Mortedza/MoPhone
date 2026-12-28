# MoPhone iPhone Receiver

This directory contains the iPhone receiver source. The Xcode project and scheme keep their upstream internal names (`ezcall`) so the existing source and build scripts continue to work. The installed app displays **MoPhone**, version **0.2.1**, with bundle ID `com.mortedza.mophone`.

The [Build MoPhone IPA](../.github/workflows/ios-ipa.yml) GitHub Action compiles a physical-device build without signing, checks its app and extensions, and uploads an unsigned IPA. Download the IPA from the [Actions page](https://github.com/Mortedza/MoPhone/actions), then sign and install it through myud.

Pair the app with the MoPhone Android Sender over Bluetooth. Calls and SMS use the Sender's default SIM. The Dynamic Island shows the connection state on the left and up to two SIM signal indicators and their available network types on the right. Internet relay and remote push wake-up are disabled in version 0.2.1.

For source attribution and license, see the [repository README](../README.md) and [LICENSE](../LICENSE).
