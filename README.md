# Notes
Android notes app in the spirit of Apple Notes: folders, pinned notes, search, and Recently Deleted.

## Stack

Kotlin, Jetpack Compose (Material 3), Room. All data is stored on the device in a local SQLite database (`notes.db`); there is no server and no network use.

## Features

- Folders, with an All Notes view. Long-press a folder to rename or delete it; deleting moves its notes to Recently Deleted.
- The first line of a note is its title. Notes save as you type, and a note left empty is discarded.
- Pin, move and delete from a long-press on a note, or from the editor toolbar.
- Search within a folder or across all notes.
- Recently Deleted keeps notes for 30 days.
- Web addresses in a note become links as you type or paste them. Tap one while not editing to open it.
- Type a sum such as `3+4=` and the answer shows after the caret; press space to add it. The sum has to start the line or follow a space.
- Settings has an app-wide option to draw ruled lines under the text in every note.

## Building

No local Android toolchain is required.

- **CI** (`.github/workflows/ci.yml`) runs the unit tests and builds a debug APK on every push to `main` and on every pull request. The APK is uploaded as the `notes-debug-apk` artifact on the run.
- **Release** (`.github/workflows/release.yml`) runs when a tag like `v0.2.0` is pushed. It builds `Notes-0.2.0-android.apk` and publishes a GitHub Release with it. Running it by hand from the Actions tab builds the APK without publishing.

```sh
git tag v0.1.0
git push origin v0.1.0
```

CI also fails if the Room schema in `app/schemas` doesn't match the code. When a database change is intentional, download the `room-schemas` artifact from the failed run and commit it with a migration.

Debug builds are signed with the committed `app/debug.keystore`. Its password is public, so release builds are signed with a private key kept in repository secrets instead.

### Release key

The release workflow fails unless these repository secrets are set:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | The keystore file, base64-encoded |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias, e.g. `notes` |
| `RELEASE_KEY_PASSWORD` | Key password (same as the keystore password for PKCS12) |

To create them once:

```sh
keytool -genkeypair -v -keystore release-key/notes-release.p12 -storetype PKCS12 \
  -alias notes -keyalg RSA -keysize 4096 -validity 10000
base64 -i release-key/notes-release.p12 | gh secret set RELEASE_KEYSTORE_BASE64
gh secret set RELEASE_KEYSTORE_PASSWORD
gh secret set RELEASE_KEY_ALIAS --body notes
gh secret set RELEASE_KEY_PASSWORD
```

Locally the key lives in `release-key/`, which is git-ignored. After cloning, turn on the hook that refuses to commit key files even when staged with `git add -f`:

```sh
git config core.hooksPath .githooks
```

Keep a copy of the key and its password somewhere off this machine too. If it is lost, no future release can update existing installs.
