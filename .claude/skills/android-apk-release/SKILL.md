---
name: android-apk-release
description: Ship an update of this Android app through GitHub: version bump, checks, pull request, merge, CI build, verify and send the signed APK.
---

# Ship an app update (GitHub to signed APK)

## Before committing
1. Bump the version where this repo keeps it (see CLAUDE.md) and add short release notes in plain words.
2. Run the repo's checks and the full test suite. Re-run alone any suite that fails only under load before calling it a real failure.
3. Privacy scan: search the staged diff for personal data (names, phone, account or card numbers, balances, emails). Tests use made-up data only.
4. If native code changed, compile it before pushing.

## Release
1. Work on a new branch; never commit straight to main.
2. Open the pull request with `gh api repos/OWNER/REPO/pulls`, then squash-merge with `gh api -X PUT repos/OWNER/REPO/pulls/N/merge -f merge_method=squash`.
3. Poll `actions/runs?head_sha=<merge sha>` until the build finishes. If it fails, read the log, fix and repeat.
4. Download the release APK with `gh api -H "Accept: application/octet-stream" repos/OWNER/REPO/releases/assets/ID`.
5. Verify before sending: `keytool -printcert -jarfile` shows the usual signing certificate, the app has the new version, and new native parts are in the APK.
6. Send the APK and a short note: what changed, how to use it, what couldn't be tested on a real phone.
