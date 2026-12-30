# Notenest
Android notes app in the spirit of Apple Notes: folders, pinned notes, search, and Recently Deleted.

## Stack

Kotlin, Jetpack Compose (Material 3), Room. Notes are stored on the device in a local SQLite database (`notes.db`), which is what the app always works from. While signed in with a backend session, normal notes, folders, labels and a few settings also sync through the Notenest server so other phones get them; locked notes never go there, only to the Google Drive backup, encrypted.

Google Drive backup works only while you are signed in with Google in Settings, and uses that same account. It talks to Google directly; the backup never passes through our backend. The backup itself goes to the hidden app-data folder (`drive.appdata` scope), which only this app can read:

- `notes-backup.json.gz`: every folder and label, and every note that isn't locked.
- `locked-backup.json.gz`: the locked notes, copied as stored, still encrypted. **Back up locked notes only** saves just this file, and removes any readable copy of those notes left in Drive from before they were locked.

  Each of the two is uploaded as a new file before the old one is deleted, so no older copy or file version keeps a note readable after it's locked.
- `vault-key.json`: the locked-notes key pair, with the private key encrypted by a 24-character recovery key that Notes shows once and never stores. The public key is bound into that encryption, and a phone taking the pair checks that the two halves match, so a swapped key can't make it lock notes for someone else. If the recovery key may have leaked, **Reset locked-notes key** in Settings makes a new key pair, unlock key and recovery key, encrypts every locked note again under a new note key, replaces the key file and the backup, and other phones ask for the new recovery key. Another phone on the same Google account enters it once to open locked notes, then uses its own PIN.

Each backup also copies every note that isn't locked or deleted to **My Drive → Notes → *folder* → *title*.txt** (`drive.file` scope, which only reaches files the app made), so notes can be read in Drive without the app. This copy only goes one way; restore always reads the hidden backup. `drive-mirror.json` in the hidden folder records which Drive file is which note, so every phone updates the same files. While there are locked notes, a `Locked notes - read me.txt` file in that folder says they are backed up encrypted in the hidden folder; it names and counts none of them.

**Back up now** first merges in what other phones on the same account backed up since this phone last synced, the same way Restore merges, so one phone's backup never drops another's notes. Notes, folders and labels this phone deleted for good stay deleted, and locked notes are only brought in when they are sealed for this phone's key pair. It then compares each file with what Drive has and uploads only what differs. A backup from before locked notes had their own file still restores.

**Automatic Drive backup** in Settings runs the same backup every day, every 3 days or every week (daily by default, or off), through WorkManager, only on Wi-Fi and when the battery isn't low. It uses the Drive access already granted in Settings and never shows anything. When a backup needs the person (the recovery key, or agreeing to Drive access again), automatic backup pauses and Settings says so until a backup from Settings goes through.

Restore reads both files and can **merge** (matched by note, the latest change wins, and when both phones edited a note since they last synced both texts are kept) or **replace** this phone's notes with the backup.

Another network use is the optional Google sign-in in Settings, which talks to the backend in [notes-backend](https://github.com/Aungheinminn/notes-backend). Signing in turns on Google Drive backup, and creates a server session only if the server has the account already; otherwise the server stores nothing. It gets the account when the person taps **Request access** under Sync between phones, and notes sync once that is approved (below). Of the account, the server keeps only the Google account's ID (`sub`) and email, which it reads from Google's signed ID token, next to the synced normal notes; the phone keeps the session token plus the name, email and photo address to show in Settings, in a preferences file that is left out of backups and device transfer. Signing out stops any running backup or sync and clears the last backup times, keeping only the random IDs and change times of the notes this phone had shared with Drive, so it doesn't later take its own old copies for another phone's edits; notes and locked-notes keys stay on the phone. Signed out, everything except Google Drive backup and sync works.

Release builds also check this repository's GitHub releases for a newer version; see [Updates](#updates).

### Server sync

Each account has to be approved on the server first; the [notes-backend README](https://github.com/Aungheinminn/notes-backend#who-can-sync) says how. The app finds out when it is opened, and Settings then shows a **Sync notes** switch, which is on at first and only affects that phone. An account that is blocked later stops syncing but stays signed in.

While approved and switched on, with a live session (the build has `notesApiBaseUrl`), the phone syncs with `POST /api/sync` on the backend:

- **What goes:** normal notes (including Recently Deleted), folders, labels, and the settings that follow the account: theme, language, sort, group by date, ruled lines, note colors and note text size. The Sync notes switch, the automatic backup interval and the collapsed Pinned section stay on the phone.
- **What never goes:** locked notes, their keys, or anything about the vault. Locking a note the server has deletes it there; unlocking sends it again as a normal note.
- **How:** each sync first pulls what changed since the last one and merges it the same way a Drive restore merges (the latest change wins, and when both phones edited a note's text both texts are kept, and a pin, color, budget or folder change on one phone joins a text edit on the other), then sends this phone's changes in batches of about 2 MB: settings, folders, labels and deletions first, then priority notes, then every other note. The groups never share a batch, and the server saves each batch on its own, so if it runs out of space part way the priority notes are already in. Notes, folders and labels deleted for good send a deletion so other phones drop them too.
- **When:** on opening the app (a small "Syncing…" line at the top of the folders and notes lists, which stay usable; "✓ Synced" for a moment after, or "Couldn't sync" with Retry), on pulling a list down, and silently on leaving the app. There is no periodic sync. A failed sync is retried at most twice (after about 2 and 5 seconds), and only for network errors, timeouts and server errors; Retry makes one more attempt, and the sync on leaving the app makes only one. One sync runs at a time.
- Settings → Account shows when the phone last synced, or that changes are waiting to sync.
- What the phone knows the server has is kept through signing out, under that server account, so signing back into the same account sends what was deleted meanwhile; signing into a different account starts sync afresh.
- **Delete account**, at the bottom of Settings, calls `DELETE /api/me`, which removes the account and everything synced under it from the server; the phone then signs out and drops its sync state, while its notes and the Google Drive backup stay.

### Budget with Kashy

A note can have a budget, in kyat, set with the wallet button in the editor's toolbar. It is a field on the note (`budget`, in hundredths, 0 for none) that syncs and is backed up like the note's color. Setting it also writes a line such as `Budget: 300,000` under the title, but nothing is ever read back from the text.

What is spent is saved only in [Kashy](https://github.com/Aungheinminn/Kashy), our money app, as ordinary expenses carrying the note's random ID and title. Notenest reads and writes them through Kashy's content provider (`com.aungheinmin.kashy.expenses`), which needs no network and never opens Kashy:

- Each side checks the other's signing certificate. Notenest accepts Kashy's release certificate, and the public debug one only in debug builds or below Android 9, where Kashy's rotated key can't be seen. A Kashy that is missing or too old for this makes the note offer **Get Kashy** instead.
- Payments are read when the note is opened, on coming back to the app, and when Kashy says its entries changed. Nothing polls.
- A note's new title is sent when leaving it. Locking a note takes its name off its payments, and unlocking puts it back. If Kashy can't be reached then, the note's ID is kept and it is tried again each time the app is opened.
- Locked and deleted notes show no budget. Deleting a note, or taking off its budget, leaves its payments in Kashy.

### Updates

Each release carries a `latest.json` with its version, version code, APK address and SHA-256, written by the release workflow. The app reads the newest one from `releases/latest/download/latest.json` whenever it is opened, or from **Settings → About → Check for updates**. When its version code is higher than the app's own, **Update to …** appears at the top of the folders list and in Settings → About. Nothing downloads until **Update now**.

The APK then goes straight into an Android install session, which installs it only if it matches the SHA-256 and is signed with the same key as the installed app. The first time, Android asks the person to let Notenest install apps; it may also ask to confirm the update, though Android 12 and newer can often skip that. The app closes while it is replaced and has to be opened again by hand. Notes stay.

Releases before this feature have to be updated by hand once, and pre-releases are never offered. Debug builds don't check, since they are signed with another key. A Google Play version would have to leave this out, including the `REQUEST_INSTALL_PACKAGES` permission.

## Features

- Folders, with an All Notes view. Long-press a folder to rename or delete it; deleting moves its notes to Recently Deleted.
- The first line of a note is its title. Notes save as you type, and a note left empty is discarded.
- Pin, move and delete from a long-press on a note, or from the editor toolbar.
- Priority sync: while sync is on, long-press a note to add it to the Priority sync list, or remove it. Notes in it reach the server before the others, and the list is the same on every phone on the account. A locked note leaves the list until it is unlocked.
- Budget: the wallet button puts a budget on a note, such as a trip, and a bar shows what is left. Each checklist item gets an Add button, or shows what was paid for it. Expenses are saved in Kashy, which has to be installed.
- Search within a folder or across all notes.
- Find in note: the magnifier at the bottom right of an open note lights up every match and steps through them. The keyboard's search key, or touching the note, puts the keyboard away and keeps the search; editing hides the bar until it's done; only the ✕ or leaving the note ends it.
- Share text or a link from another app to Notenest and it becomes a note in the Notes folder, open for editing.
- Long-press the app icon for New Note, or add the New Note button to Quick Settings.
- Recently Deleted keeps notes for 30 days.
- Web addresses in a note become links as you type or paste them. Tap one while not editing to open it.
- Type a sum such as `3+4=` and the answer shows after the caret; press space to add it. The sum has to start the line or follow a space.
- Settings has an app-wide option to draw ruled lines under the text in every note.
- Text in the note editor can be small, medium or large, picked in Settings for all notes.
- English and Burmese. Language follows the phone unless picked in Settings. Noto Sans Myanmar is bundled so Burmese shows correctly on phones whose system Myanmar font is broken.
- Optional Sign in with Google in Settings.
- Back up to and restore from Google Drive in Settings while signed in, including locked notes, which stay encrypted.

## Building

No local Android toolchain is required.

- **CI** (`.github/workflows/ci.yml`) runs the unit tests and builds a debug APK on every push to `main` and on every pull request. The APK is uploaded as the `notes-debug-apk` artifact on the run.
- **Release** (`.github/workflows/release.yml`) runs when a tag like `v0.2.0` is pushed. It builds `Notenest-0.2.0-android.apk` and publishes a GitHub Release with it and the `latest.json` that installed apps read. Running it by hand from the Actions tab builds the APK without publishing.

```sh
git tag v0.1.0
git push origin v0.1.0
```

CI also fails if the Room schema in `app/schemas` doesn't match the code. When a database change is intentional, download the `room-schemas` artifact from the failed run and commit it with a migration.

Debug builds are signed with the committed `app/debug.keystore`. Its password is public, so release builds are signed with a private key kept in repository secrets instead.

### Google sign-in setup

Sign-in is optional. A build without this configuration works normally, and tapping **Sign in with Google** says sign-in isn't set up. Google Drive backup needs sign-in, so its rows stay disabled in such a build.

1. In a Google Cloud project, create OAuth clients under **APIs & Services → Credentials**:
   - A **Web application** client. Its client ID is the *Web client ID*; the app sends it to Google, and the backend checks that ID tokens were issued for it.
   - An **Android** client with package `com.aungheinmin.notes` and the SHA-1 of the debug keystore (`keytool -list -v -keystore app/debug.keystore -storepass android`).
   - A second **Android** client with the same package and the SHA-1 of the release key (`keytool -list -v -keystore release-key/notes-release.p12`).
   - Turn on the **Google Drive API** in the same project, so Drive backup can get access.
2. Optionally, deploy [notes-backend](https://github.com/Aungheinminn/notes-backend) (its README has the steps) and note its base URL, e.g. `https://notes-xxx.vercel.app`. Without it, signing in only remembers the Google account on the phone, which is enough for Google Drive backup.
3. Give the values to the build, as Gradle properties or environment variables:

| Gradle property | Environment variable | Value |
|---|---|---|
| `notesWebClientId` | `NOTES_WEB_CLIENT_ID` | The Web client ID (`….apps.googleusercontent.com`) |
| `notesApiBaseUrl` | `NOTES_API_BASE_URL` | The backend base URL (optional) |

Locally, put them in `~/.gradle/gradle.properties` or pass `-PnotesWebClientId=… -PnotesApiBaseUrl=…`. In GitHub Actions, CI and Release read repository variables (or secrets) with the environment variable names:

```sh
gh variable set NOTES_WEB_CLIENT_ID --body "….apps.googleusercontent.com"
gh variable set NOTES_API_BASE_URL --body "https://notes-xxx.vercel.app"
```

### Google Drive setup

Drive backup needs the sign-in setup above, because it only works while signed in. It has no build settings of its own: Google recognises the app by its package and signing SHA-1, so it uses the same Android OAuth clients.

1. In the same Google Cloud project, open **APIs & Services → Library**, find **Google Drive API** and enable it.
2. In **Google Auth Platform → Data access**, add the scopes `https://www.googleapis.com/auth/drive.appdata` and `https://www.googleapis.com/auth/drive.file`. Both are non-sensitive, so they need no security review.
3. While **Audience** is set to *Testing*, only the Google accounts listed under **Test users** can give Drive access, and Google may ask again after about a week. To open it to everyone, fill in **Branding** (including a privacy policy link), verify it, and publish the app.
4. If the app is ever installed from Google Play, add another Android client with the SHA-1 from Play's app signing page.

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
