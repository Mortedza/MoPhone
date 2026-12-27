# Sharing tools and call audio verification

## Local checks

Run the Android Sender and Receiver debug unit tests and lint. The socket tests cover both directions with 1 byte, a full 16 KiB chunk, a partial last chunk and the 8 MiB limit. Additional checks exercise display names, invalid sizes, notification eligibility and audible greeting generation. The playback checks include steady speech, quiet drift recovery, jitter, paired frames, packet loss and route changes.

Run the iOS call routing and audio jitter checks. A full app build and tests of Apple framework behavior require Xcode and Apple devices.

## Pending physical checks

Use test pairings and a consenting test caller. Keep the existing physical call baseline until these checks have been recorded.

- Compare the same spoken sample over Bluetooth with one and two frames per packet. Record end-to-end delay, short gaps, quiet trims, underruns and audio dropouts for the earpiece, speaker and headset. Include a sustained call and a short radio interruption. Repeat on Wi-Fi to check the existing PCM behavior.
- Start with all sharing options off. Enable the Android notification listener, choose one app and one paired phone, then enable receipt. Check that the other phone receives nothing. Verify that private test content stays local when receipt is disabled. Test a supported quick reply, replacement of the original notification, expiration and revocation. Verify that an unrelated app cannot receive the reply.
- Send a known file each way over local Wi-Fi with Android and iPhone Receivers. Compare the saved bytes. Reject another offer, then interrupt transfers by leaving the screen, disconnecting and starting a call. Verify there is no partial import. Check both languages, large text, screen reader labels and right-to-left layout.
- On iPhone, test biometric success, cancellation, passcode fallback, app switching with a sheet open and a system call during lock. Check the app switcher snapshot, mirrored notification redaction, widget and AutoFill behavior separately.
- On an Android 14 or newer Sender with a verified isolated route, confirm manual answering cancels the 25-second timer. Verify an audible recording notice and tone at the far end. Confirm only subsequent caller audio is saved in Recordings and that the handset microphone stays isolated. Test early hang-up, timeout, a second call, a failed uplink check, and disabled voicemail. Verify the per-device Recordings grant before any download. Check exclusions for emergency, conference and video calls using simulated Telecom states only.
