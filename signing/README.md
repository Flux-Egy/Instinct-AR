# Signing

The stable build the user installs is signed with a key that exists only as GitHub Actions
secrets. Nothing secret is in this repository.

## Where the key lives

Four repository secrets, set on the GitHub repository:

| Secret | What it holds |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore file, base64 encoded |
| `KEYSTORE_PASSWORD` | the keystore password |
| `KEY_ALIAS` | the key alias inside the keystore |
| `KEY_PASSWORD` | that key's password |

The workflow decodes `KEYSTORE_BASE64` to a file inside the runner's temporary directory, signs the
release build, and deletes the file in a step that runs even when the build fails. The keystore is
never committed, never printed, and never uploaded as an artifact.

## The key that was committed is burned

An earlier keystore, `instinct-ar-release.jks`, and its password were committed to this public
repository. Both are gone from the tree now, but they were readable, so that key is compromised: any
copy of it can sign an APK that Android would accept as an update over a build signed with it.

- It must never be used again, here or on any other application.
- The APK signed with it must not be distributed again.
- The builds signed with the new key cannot install over a build signed with the old one, because
  Android refuses an update with a different signature. One uninstall is the price of the rotation.

## Verify a build

```
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

The fingerprint printed there is the one to compare against the one reported with each release.
