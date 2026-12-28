# MoPhone

MoPhone connects an iPhone receiver to an Android sender over a paired local Bluetooth link. The Android phone owns the SIM cards; the iPhone shows calls, messages, contacts and the sender's SIM signal levels.

MoPhone installs separately from EZcall. The iPhone app uses `com.mortedza.mophone`; the Android Sender uses `com.mortedza.mophone.sender`. Calls and SMS use the Android phone's default SIM. Internet relay and remote push wake-up are disabled in this release.

## Builds

Download the [MoPhone 0.2.2 iPhone fix](https://github.com/Mortedza/MoPhone/releases/tag/v0.2.2) and the [MoPhone 0.2.0 Android Sender](https://github.com/Mortedza/MoPhone/releases/tag/v0.2.0). Each release provides SHA-256 checksums.

GitHub Actions builds two artifacts on pushes to `main`:

- [Build MoPhone IPA](.github/workflows/ios-ipa.yml): `MoPhone-0.2.2-4-unsigned.ipa`. Sign this IPA with myud before installation. The IPA includes the iPhone app and its extensions. Siri Calling and SMS Code AutoFill require the corresponding capabilities in the signed app and AutoFill extension. The Permissions page opens iPhone Settings for these options without querying the unsigned app's credential provider state.
- [Build MoPhone Android Sender](.github/workflows/android.yml): `MoPhone-Sender-0.2.0-arm64.apk`. The CI build is signed with a temporary debug key and is installable on ARM64 Android. Updating from 0.1.0 may require uninstalling the old app; a persistent private release key is needed for seamless future updates.

Download the artifacts from the relevant run on the repository's [Actions page](https://github.com/Mortedza/MoPhone/actions). Each artifact includes a SHA-256 manifest. Only the iPhone Receiver and Android Sender are built for MoPhone.

## Pairing

Install the Sender on the Android phone and the signed receiver IPA on the iPhone. Open MoPhone on both devices, grant Bluetooth and the permissions needed for the features you want, then scan the Sender's pairing code on the iPhone. Set the default outgoing SIM on Android if that phone has multiple SIM cards. Keep Bluetooth active on both phones for local delivery.

## Source and attribution

Read the [MoPhone privacy note](docs/PRIVACY.md) for the data handled by this version.

MoPhone is based on [EZcall by ehsatn](https://github.com/ehsatn/EZcall). Its MIT license and third-party notices remain in [LICENSE](LICENSE) and [THIRD_PARTY.md](THIRD_PARTY.md). The receiver source is in `ios/`; the Android Sender source is in `android/app/` and `android/shared/`. Other upstream components remain in the repository as source history but are outside the MoPhone 0.2.0 distribution.
