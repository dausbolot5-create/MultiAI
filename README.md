# MultiAI

Browser multi-AI dan multi-akun untuk Android (Gemini, ChatGPT, Qwen, DeepSeek, Claude, dan AI lain yang ditambah sendiri). Tiap akun punya sesi dan proxy sendiri.
Inti Rust di `core/`, aplikasi Kotlin di `app/`.

## Build

APK di-build oleh GitHub Actions (`.github/workflows/build.yml`) setiap push.

Sebelum build pertama, buat secret `KEYSTORE_B64` di Settings > Secrets and variables > Actions.
Isinya keystore tanda tangan (alias `musefid`, password lihat `app/build.gradle.kts`) dalam base64:

    base64 -w0 musefid.jks

Simpan cadangan keystore dan jangan commit ke repo. Kalau hilang, update tidak bisa dipasang tanpa uninstall.

## Ambil APK lewat Termux

    id=$(gh run list -L1 --status success --json databaseId -q '.[0].databaseId')
    gh run download $id -n MultiAI-apk -D ~/storage/downloads/multiai-$id

Hasilnya `app-release.apk`.
