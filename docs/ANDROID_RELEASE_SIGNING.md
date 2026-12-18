# MyAI Next Android release signing

## Signing identity created for this project

- Application ID: `com.aistudio.myai.npuxqk.next`
- Keystore alias: `myai-next-release`
- Key algorithm: RSA 4096-bit, SHA256withRSA
- Validity: 30 years from creation
- Certificate SHA-256 fingerprint: `D4:0E:B0:74:E5:09:1D:E8:19:E9:AA:0F:58:79:9D:A8:E3:E4:A5:48:B8:EB:CA:69:7D:0A:6B:D5:F9:DC:DB:10`

The private keystore is intentionally not stored in this repository. Keep the JKS and its passwords in a secure password manager and make at least two protected backups.

## GitHub Actions setup

Open the repository settings, then **Secrets and variables > Actions**, and add these repository secrets using the exact names:

1. `MYAI_NEXT_KEYSTORE_BASE64` — the single-line Base64 text from `keystore-base64.txt` (or the same value in `GITHUB_SECRETS.txt`).
2. `MYAI_NEXT_STORE_PASSWORD` — keystore password.
3. `MYAI_NEXT_KEY_PASSWORD` — private-key password.
4. `MYAI_NEXT_KEY_ALIAS` — `myai-next-release`.

Do not paste the JKS, Base64 data, or passwords into source files, Issues, pull requests, or chat messages. Do not commit them to Git.

The workflow now enables the signed Release steps only when all four secrets are present. Before Gradle runs, it checks that the keystore opens and that the configured alias exists.

## Upgrade compatibility warning

Android normally allows an installed app to be updated only when the new APK is signed by the same signing identity (or a valid supported proof-of-rotation lineage). This key is deliberately new and is not the old debug key.

- Future releases signed with this same new key can update installations first installed with this key, provided the `applicationId` stays unchanged and `versionCode` increases.
- An APK signed with this new key will **not** update an already-installed copy signed with a different old certificate. Such devices need a supported signing-key rotation path, or an uninstall/reinstall (which can erase local app data).
- Before distributing the first signed release as an update to existing users, compare the installed APK's certificate fingerprint with the fingerprint above. Do not assume the debug key and release key are interchangeable.

The app currently has `versionCode = 1`. Increase it for every subsequent release.

## Local release build

For a local release build, keep the keystore outside Git and set these environment variables before Gradle:

- `KEYSTORE_PATH`
- `STORE_PASSWORD`
- `KEY_PASSWORD`
- `KEY_ALIAS`

The GitHub Actions workflow supplies these values from the repository secrets and a temporary runner path.
