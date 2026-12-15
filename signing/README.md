# Signing

`instinct-ar-release.jks` signs the stable build the user installs on his own phone.

- Alias `instinct-ar`, store and key password `instinct-ar-sideload`, valid 10,000 days.
- It is committed on purpose. Android refuses to install an update whose signature differs, so the
  same key has to sign every build the user receives. A key kept only on a build machine would mean
  asking him to uninstall before every update.
- It signs this side-loaded app and nothing else. It is not a Play key and must never be reused for
  another application.

Verify a build:

```
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```
