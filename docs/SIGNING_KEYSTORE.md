# CapsOn — Android Signing Keystore Guide

CapsOn uses a dedicated **PKCS#12** signing keystore (`capson-release.p12`) stored solely in **GitHub Actions Secrets** so that every APK built from Milestone 1 through Milestone 7 shares the exact same signing identity and upgrades cleanly in-place on your device without uninstalling or losing app data.

## Public Signing Identity
- **Application ID**: `com.capson.app`
- **Keystore Type**: `PKCS12`
- **Key Alias**: `capson`
- **Certificate SHA-256 Fingerprint**:
  `A9:43:F3:4F:7C:45:88:D8:43:A6:4A:B2:B6:A2:B0:65:29:34:26:24:2E:0D:06:1B:7A:64:D7:E9:99:A1:3A:98`

*(The SHA-256 fingerprint is public verification metadata—you can inspect any downloaded APK against it using `apksigner verify --print-certs`.)*

## GitHub Actions Secrets Required
The repository `.github/workflows/build.yml` reads these four secrets from **Repository Settings → Secrets and variables → Actions**:
1. `ANDROID_KEYSTORE_BASE64`: Base64-encoded contents of the `.p12` keystore file.
2. `ANDROID_KEYSTORE_PASSWORD`: Password protecting the keystore file.
3. `ANDROID_KEY_ALIAS`: Alias of the signing key (`capson`).
4. `ANDROID_KEY_PASSWORD`: Password protecting the private key entry.

## Local Backup Procedure
GitHub Actions Secrets are **write-only**—once uploaded, GitHub does not allow downloading secrets back out.

On the machine where Milestone 1 was initialized, a gitignored local copy was saved in:
- `.signing/capson-release.p12`
- `.signing/BACKUP_KEEP_SAFE.txt`

**Recommended steps right away:**
1. Copy both `.signing/capson-release.p12` and the credentials from `.signing/BACKUP_KEEP_SAFE.txt` into an encrypted password manager or offline backup drive.
2. Keep `.signing/` out of version control (it is already listed in `.gitignore`). Optionally delete `.signing/` from the working directory after verifying your offsite backup.

## Recovery / Re-uploading Secrets Procedure
If you ever need to restore or migrate the signing secrets to a fork or fresh GitHub repository:

```powershell
# Encode the backed-up PKCS#12 keystore to base64
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("path\to\capson-release.p12"))

# Upload secrets via GitHub CLI (never paste secrets into committed files)
$b64 | gh secret set ANDROID_KEYSTORE_BASE64 --repo Rudra-P11/caps-on
gh secret set ANDROID_KEY_ALIAS --body "capson" --repo Rudra-P11/caps-on
gh secret set ANDROID_KEYSTORE_PASSWORD --repo Rudra-P11/caps-on
gh secret set ANDROID_KEY_PASSWORD --repo Rudra-P11/caps-on
```

## Rotating Keys (Warning)
If the original `.p12` keystore is ever lost and replaced with a new key, Android will refuse to install new APKs over existing installations (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Users would need to uninstall the app first before installing an APK signed by a new key.
