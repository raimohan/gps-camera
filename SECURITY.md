# Security

Please report security or privacy issues privately to the [maintainer](https://github.com/raimohan) using a private contact option when available. Never post credentials, raw photos, GPS routes or precise personal locations in a public issue. Use a test location and describe the minimum steps needed to reproduce the problem.

For a release APK, check its SHA-256 and certificate fingerprint against the [verification notes](docs/verification.md) using Android Build Tools.

```sh
sha256sum GPS-Camera-1.3.apk
apksigner verify --verbose --print-certs GPS-Camera-1.3.apk
```
