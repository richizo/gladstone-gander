# Contributing to Gladstone Gander

Gladstone Gander is an Android app, written in Kotlin, that reads purchase notifications, and a
server in `server/`, written in TypeScript, that applies the bookkeeping rules.
Use [GitHub Issues](https://github.com/richizo/gladstone-gander/issues) for bugs and feature
requests. Report security issues through the private channel in [SECURITY.md](SECURITY.md).

For a bug report, include the commit, the phone model and the Android version, and the steps
to reproduce it.

## Never share real data

Notification text is financial data. In issues, pull requests, tests and screenshots, use
made-up names, amounts and numbers. Masked exports are not enough: names and addresses are
not masked.

## Changes

1. Start from `main` and work on a branch. If you do not have write access, fork the repository.
2. Install JDK 17 or newer and the Android SDK (platform 37), as described in the
   [README](README.md#instalação).
3. Add a test for the behavior you change, then run the same checks as CI:

   ```sh
   cd android
   ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
   ```

   For the server, with [Bun](https://bun.sh):

   ```sh
   cd server
   bun install --frozen-lockfile
   bun test
   bun run typecheck
   ```

4. Open a pull request against `main`. The branch must be up to date with `main`, the CI and
   CodeQL checks must pass, and the history
   is kept linear.

## Test policy

New functionality must come with automated tests, and a bug fix with a test that fails
without it. Code that depends on the Android framework and cannot be tested yet must say so
in the pull request.

## Dependencies

The dependencies that ship in the APK are locked. After changing one, update the lockfile and
commit it:

```sh
cd android
./gradlew :app:dependencies --write-locks
rm -f settings-gradle.lockfile
```

Check that CodeQL supports the new version before upgrading Kotlin.

## Scope

The app must not send notification text anywhere. The server accepts only the fields already read
from a notice, never its text, and strips tax IDs that come inside a name. The internet permission serves the
in-app update, which talks to GitHub and sends nothing about the user's notifications, and the optional sending of
the read fields to a server the user configures, which is off until an address is set. Changes that weaken the filtering of codes, passwords or messages will not be
accepted.

Contributions are licensed under the [MIT License](LICENSE).
