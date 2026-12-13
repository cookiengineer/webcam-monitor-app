# Webcam Monitor App

Small Android app for downloading and viewing the H.264 MP4 recordings that
[gowebcam](https://github.com/cookiengineer/gowebcam) uploads from a Raspberry
Pi to a remote SSH/SFTP storage server.

The app is the counterpart to the Raspberry Pi. It connects to the same storage
server, lists the files in the configured folder, downloads new recordings, plays
them, and lets you share them as raw MP4 or as a ZIP archive so messaging apps
cannot transcode the video.

Made for LineageOS or AOSP without Google Play services. There is no GMS, no
Firebase, no analytics and no ads in this app.

## Screenshots

| Downloading | Webcam Recordings | Settings |
| --- | --- | --- |
| <img src="docs/screenshot-01.png" width="260" alt="Downloading a recording"> | <img src="docs/screenshot-02.png" width="260" alt="Webcam Recordings"> | <img src="docs/screenshot-03.png" width="260" alt="Settings"> |

## Features

- SFTP download from the storage server that receives the webcam uploads.
- Ed25519 SSH key generated on the device. No password has to be stored for normal use.
- Optional one-time password install that appends the generated public key to
  the server's `~/.ssh/authorized_keys`.
- Encrypted password authentication fallback.
- SSH host key pinning with a SHA-256 fingerprint and a warning when the server key changes.
- Lists only complete `*.mp4` files, the `*.mp4.part` that are being uploaded are ignored.
- Foreground download service with progress notification, stop action and a partial wake lock.
- Crash-safe downloads. `<name>.mp4.part` files are renamed only after the file size is verified.
- Optional "Save to Movies" export to the `Movies/Webcam Monitor` folder.
- Only reads the storage server, except for the optional `authorized_keys` install.

## The Raspberry Pi Webcam

The [gowebcam](https://github.com/cookiengineer/gowebcam) service records motion-triggered
H.264 MP4 segments and uploads them with SFTP to a remote server. Example storage settings are:

```ini
[storage]
host       = 1.3.3.7
port       = 22
user       = leet
remote_dir = /home/leet/Webcam_Backup
```

If that is your setup, use the same host, port, user and `/home/leet/Webcam_Backup`
path in the app's Settings. The phone uses its own SSH key. It does not reuse
or replace the Raspebrry Pi's `/etc/webcamd/id_ed25519` key.

## Requirements

- Android 10 / API 29 or newer (LineageOS 17.1+).
- The app targets Android 16 / API 36 and is compiled against API 36.
- Network access to the storage server's SSH port.
- An H.264 decoder for playback. AOSP/LineageOS usually provides one.
- `POST_NOTIFICATIONS` on Android 13+ for the download notification. Downloads
  still work if it is denied, but Android hides the progress notification.

## Building

The build is fully containerised with Podman. No host Android SDK or JDK is
required.

```sh
cd /path/to/webcam-monitor-app;

make image;      # build the builder image (first time only)
make;            # debug + release APKs
make test;       # JVM unit tests, including key generation and an embedded SFTP server
make test-device; # instrumentation tests on a connected API 29+ device
make lint;       # Android lint
make verify;     # manifest/permission/no-GMS checks
make install;    # adb install the release APK
```

Build artefacts are:

- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

The release build falls back to the debug key when no `keystore.properties` exists,
so the APK remains installable. For a real release, create the `keystore.properties`
file yourself:

```properties
storeFile=keystore/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

## Usage

1. Open the app and tap Settings.
2. Enter the storage server hostname or IP, port, username and the backup
   folder, for example `/home/admin/Webcam_Backup`.
3. The app generates an Ed25519 key on first use. Tap "Install key on server"
   and enter the SSH password once, or copy the public key and add it to
   `~/.ssh/authorized_keys` on the server manually.
4. Tap Test connection. On the first connection, compare the shown host key
   fingerprint with the server and tap Trust. Tap Save to confirm Settings.
5. Go back to the recording list and tap the large Sync/Download button.
6. Tap a downloaded recording to play it, or use the share and overflow menus.

### Manual Public Key Installation

On the storage server (not the Raspberry Pi), you can manually install the
public key as the SSH user:

```sh
mkdir -p ~/.ssh;
chmod 700 ~/.ssh;
printf '%s\n' 'ssh-ed25519 AAAA... webcam-monitor@my-android' >> ~/.ssh/authorized_keys;
chmod 600 ~/.ssh/authorized_keys;
```

The exact public key is shown in the app's Settings at the bottom SSH key section.
The comment at the end is only a label and can be changed.

### Host Key Fingerprint

The first connection asks you to trust the server. Compare the SHA-256
fingerprint with the server:

```sh
ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub;
ssh-keygen -lf /etc/ssh/ssh_host_rsa_key.pub;
```

If the fingerprint changes later, the app refuses to connect until you explicitly
choose to forget the old key. This protects against a man-in-the-middle, but it
also means a server reinstall requires trusting the new key.

## Security Notes

- In key mode, the SSH password is never persisted. It is only used in memory
  during the optional one-time `authorized_keys` install.
- If you choose password authentication, the password is encrypted with an
  AES-256-GCM key in the Android Keystore.
- The Ed25519 private key is stored encrypted with the Android Keystore. Only
  the public key and fingerprint are stored in preferences.
- The app declares `INTERNET`, the data-sync foreground service, notifications
  and a wake lock. It does not declare microphone, storage or location
  permissions.
- Remote operations are read-only except for appending the public key to the
  `~/.ssh/authorized_keys` file.

## Why not stream directly?

The Raspberry Pi uploads finalized MP4 segments. Playback is intentionally a
download-first approach so that seeking, sharing and retrying are reliable even
when the network is slow or the app is backgrounded. The recordings are ordinary
MP4 files, so any other SFTP client can access them as well.

The App is just more convenient when you're not at home, hence the reason for
the Webcam with a motion-detector, right?

## License

This project is released under the MIT license.
See [MIT LICENSE](LICENSE_MIT.txt) for details.

The AndroidX/Compose, Media3, JSch and BouncyCastle dependencies keep their own
licenses.
