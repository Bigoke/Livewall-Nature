# Windvale

Interactive live landscape wallpaper for Android.
Designed and developed by **Houtenhuiz Development Studio**, Bloemfontein, South Africa.
info@houtenhuiz.co.za · +27 72 872 8080

## Build

Push this folder to a GitHub repository. The workflow in `.github/workflows/build.yml`
builds a signed release APK on every push to `main` and publishes it under Releases.

Local build (Android Studio or command line with the Android SDK installed):

    gradle :app:assembleRelease

## Signing

APKs are signed with a Houtenhuiz Development Studio certificate
(CN=Houtenhuiz Development Studio, O=Houtenhuiz Development Studio, L=Bloemfontein, C=ZA).
The key is never committed to this public repository. Add two repository secrets
(Settings > Secrets and variables > Actions): `HOUTENHUIZ_KEYSTORE_BASE64` (the keystore,
base64-encoded) and `HOUTENHUIZ_STORE_PASSWORD`. Without them CI signs each build with a
one-off studio key, so a new build must be installed after uninstalling the previous one.

## Studio logo

`app/src/main/res/drawable/studio_logo.xml` holds a vector version of the H/X mark.
Replace its paths with the master artwork if you have it as SVG.

Weather data: Open-Meteo.com (CC BY 4.0).
