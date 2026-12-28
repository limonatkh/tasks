# Smart Life Planner («رحلة اليوم»)

Read before starting any work: `docs/HANDOFF.md`, `docs/DESIGN.md`, `docs/design-board/README.md`.
They hold the decisions, the state, the design tokens and the open questions. This file is only the short version.

## Talking to the user

- Answer in Palestinian Arabic, short, without technical terms. Code, comments and commit messages in English.
- Explain your understanding before large work and wait for approval. Ask only for decisions that can't be undone.
- After every stage: an honest report of what was really tested and what was not.

## Nothing discussed gets lost (the owner's rule, 2026-12-28)

- `docs/IDEAS.md` lists every suggestion and agreed detail (planner and Desktop Board). Write a new one there in the same turn it comes up, details included, before answering.
- When the owner says «طبّق», «نفّذ» or «شو ضايل»: read that file first, show the numbered list of what will be built, then build all of it, not only the last topic.
- After building: go through the list line by line against the code and report done / not done / not tested. Never drop or postpone an item silently.

## Hard rules

- «ما تعدل اشي فتخرب اشي»: the phone app is used every day. Don't change behaviour that works.
- «افتح محاكاة قبل ما تبعتلي اشي»: no APK or build goes to the user before an emulator check.
- New versions install over the old one (same package `com.imad.planner`, signed by `scripts/sign.sh` in CI with key rotation). Never ask the user to uninstall.
- Room DB `planner-v2.db` (version 6): any schema change needs a migration; data must survive updates.
- No secrets in the repo (it is public for now). No passwords, keys or tokens in commits.
- Design: no red for status, one lantern-orange main button per screen, every number from real saved data, no fake rewards, no copied BUFF art. Calm motion (`calmMotion()`) must turn all motion off.
- Arabic RTL everywhere; account names and links stay LTR (bidi isolates).
- Instagram: no Reels/Explore/home feed, only chosen accounts, never save the password.

## Workflow

- Work on a branch; merge to `main` only when the stage works. A push to `main` publishes a release (`build-N`) to the phone.
- CI (`.github/workflows/build.yml`) runs `gradle testReleaseUnitTest :shared:test`, then `assembleRelease`, then signs. There is no Gradle wrapper; CI uses Gradle 8.9 and JDK 17.
- Emulator checks run in CI via `.github/workflows/screens.yml` (inputs: a script from `scripts/`, and `old` = the release installed first). `check11.sh` checks an update from the release given in `old` (0.35 → 0.36 used `old=build-77`).
- This laptop: JDK 17 is installed; the Android SDK has only `cmdline-tools` (no platform-tools, no emulator, no Gradle) as of 2026-11-26, and services.gradle.org is not reachable from the sandbox. Build in CI.

## Folders

- `android/`: the phone app (Gradle name still `:app`, so the APK is still `app-release.apk`). Package `com.imad.planner`.
  - `Data.kt`: Room database, migrations, `AndroidPlatform`, `Repository.get(context)`. `PlatformUi.kt`: fonts, the bottom `Sheet`, `systemCalmMotion()`. `MainActivity.kt`: shell, Today, lock.
  - Tests that need Android-side code: `AlarmEventsTest`, `ExtrasTest`.
- `shared/src/main/kotlin`: plain Kotlin (JVM), no Android: models, `Store` (Room DAO interface), `Repository` (all app rules), `Platform` (what Repository needs from a device), scheduler, prayer times, plans, progress, Quran/Instagram parsing. Tests: `gradle :shared:test`.
- `shared/src/compose/kotlin`: the theme and drawings (`Ui.kt`, `Art.kt`, `SportIcons.kt`, `ProgressUi.kt`), used by both apps.
- Both apps compile `shared/` as their own sources (`srcDir`), not as a library: Kotlin won't smart-cast another module's properties.
- `desktop/`: the Windows app (Compose Desktop 1.7). `DesktopStore` (in-memory Store saved to `%APPDATA%\SmartLifePlanner\data.json` via `Repository.backup()/load()`), `DesktopPlatform`, `PlatformUi.kt` (fonts, side-panel `Sheet`), `Main.kt` (window, rail), `Screens.kt` (Today, week with mouse drag, goals, task panel), `Shots.kt` (draws every screen to PNG without a window).
  - CI: `.github/workflows/desktop.yml` on Windows: `:shared:test`, `:desktop:shots`, `:desktop:packageMsi`; on `main` it publishes a pre-release `desktop-N` with the MSI.
- Any change to an entity changes the database: CI compares Room's schema hash with `main` and fails if it changed without a migration.

## Sync (0.37 / computer 1.1.0)

- Google sign-in on Android needs the signing key's **SHA-1** in Firebase (SHA-256 alone gives "No credentials available" / error 28444 "not registered to use OAuth2.0"). Current key: SHA-1 `02:CD:1E:BC:F7:F6:B1:EC:6C:FE:D2:AB:5C:A5:00:B9:34:87:67:E1`, SHA-256 `eaf78fdc…ce99` (both added; read them with `apksigner verify --print-certs`, not keytool, which shows the old v1 signer). Google says a new fingerprint takes 5 minutes to a few hours.
- 0.38 removed the password lock (user's request, 2026-12-01).
- Firebase project `time-manager0`: Google sign-in (phone), Anonymous sign-in (computer as a device), Firestore `me-west1`, rules in `firestore.rules` (published by the user 2026-11-27).
- Cloud data: `users/<owner uid>/rows/<urlencoded "table|id">` = {table, id, data (row JSON or null = deleted), at, device}; `users/<owner>.devices` = paired computers; `pair/<code>` = pairing notes.
- Shared: `Rows.kt` (every field of every table), `Sync.kt` (`TrackingStore`, `Pending`, `SyncEngine`, last change wins, device-only settings in `Rows.localMeta`). Tests: `SyncTest`.
- 0.42 / computer 1.5.1 sync rules: pull first, then push; the network runs outside the Repository lock (a batch commit used to hold it, freezing every button offline); `CloudRow.changed` = when the person changed the row, 0 = the app did it by itself (`Repository.automatic`), which never beats the other device; the day's sessions have fixed ids `day:<rule>:<day>:<phase>`; `afterSync` drops old doubles. The computer syncs before it plans its day.
- Phone: `PhoneSync.kt` (Credential Manager + Firebase Auth, `FirestoreCloud`, loop every 30 s while visible), Settings → التزامن مع الكمبيوتر. Prefs file `sync` (not in backup).
- Computer: `DesktopSync.kt` (REST: anonymous sign-up, Firestore commit/runQuery, pairing code), `DesktopSyncUi.kt`, prefs `%APPDATA%\SmartLifePlanner\sync.json`. Pairing replaces the computer's data with the account's.
- `android/google-services.json` is not in git; CI writes it from the `GOOGLE_SERVICES_JSON` secret (set by the user). The computer gets `firebase.properties` from it at build time.
- Not tested yet (needs the user's real devices): Google sign-in on the phone, pairing, real round trips. Emulator and CI cannot sign in.

## Prayer times and notifications (0.39 / 0.40, computer 1.4.0)

- `PrayerOnline.kt` (shared): api.aladhan.com month calendar for Gaza, method 5, Shafi'i asr, tz Asia/Gaza. The first time it learns the average per-prayer difference from the user's saved sheet (`prayerCalib`, over 30 min ignored). `Repository.updatePrayersOnline()` runs at start-up when the table covers < 10 days (at most every 6 h, `prayersTried` is device-only), or now from the prayer screen; switch `prayersAuto`. Sheet days are never replaced.
- `NotifyUi.kt`: Settings → الإشعارات والأصوات. `notifyAll` silences everything, `planNotes` the planning prompts. Adhan (kind `adhan`) has its own channel and sound, plays once, 5 min limit; the reminder before prayer has its own channel. Sounds are device prefs (`alarms` prefs: `adhanSound`, `adhanFajr`, `prayerSound`). 0.43: Makkah adhans (`Adhans.kt`), fetched once from archive.org, checked by SHA-256 and saved in the phone's Alarms folder; fajr has its own; the alarm tone rings until they arrive. The 0.40 recordings were removed (one was a lesson, not an adhan). Never add a sound without the user hearing it first. See `docs/SOUNDS.md`.
- Emulator routes `--es open adhan` and `adhan:fajr` fetch and ring a test adhan.

## Check-in, widget, backup (0.44, computer 1.5.2)

- «شو خلّصت اليوم؟» (`CheckIn.kt`, route `checkin` or `checkin:<ids>`): notification an hour before sleep when tasks are open (`eveningNote`), the period-end note (one task left = done at once, more = the list), Today and the night panel. `Repository.finishMany` marks only open tasks, with one undo.
- Widget rows have «✓ خلصت» (`ActionReceiver.DONE`, a second tap within 1.5 s is ignored).
- `DayTalk.kt`: what «نور» and the widget say comes from recorded tasks only.
- The week is Friday to Thursday everywhere (`Targets.weekStart`).
- `AutoBackup.kt`: weekly file in Downloads/SmartLifePlanner, keeps 4. `AdhanJob.kt`: fetches a missing adhan when internet is back. Prayer times retry after 30 min when the fetch failed.

## Typed tasks (0.45, computer 1.6.0)

- `QuickAdd.kt` (shared, `QuickAddTest`): day, period, clock time and length from the name of a new task («بكرا العصر اتصل بأحمد 20 دقيقة»). What was understood is shown (`QuickAddNote`) and can be turned off; words after «سورة», «صلاة», «تمرين»... stay in the name. Emulator routes `add` and `add:<text>`. Repeating tasks and the board's inbox don't use it.

## Phone wallpaper (0.46)

- `Wall.kt` + `WallUi.kt` + `WallPlan.kt` (shared, `WallPlanTest`): today's tasks drawn on the lock and/or home wallpaper. Off by default; prefs file `wall` (this phone only). Set only while the app is not on screen (`Wall.request`, `Wall.settle` in receivers and jobs) and only when the drawn content changed.
- Android does not let an app read the current wallpaper, so the user is told before the first change. A screen whose wallpaper id is no longer ours was changed by the user: it is switched off, never covered.
- `SyncJob`: hourly sync, only while the wallpaper is on and a Google account is linked. Settings route: `settings:wall`.

## Desktop Board link (computer 1.5.0, board 0.3.0)

- The Desktop Board (separate project C:\projects\DesktopBoard, no git) talks to the computer app through `%USERPROFILE%\.desktop-board\planner-link`, no cloud.
- `desktop/.../BoardLink.kt`: every 5 s `importInbox` reads `inbox/*.json` ({id, day: tomorrow|today|yyyy-mm-dd, titles}) and adds tasks with id `board:<file>:<n>` (30 min, never twice), then deletes the file; a bad file becomes `.bad`. `export` writes `today.json` (today + tomorrow) only when it changed.
- `Shots.kt` `boardLinkCheck` tests this in CI (user.home points at the temp folder).

## Next work

- The user tries sign-in and pairing; fix what shows up.
- Computer: more of the phone's editors (rules/routine, goals, plans), Quran/Instagram stay phone-only.
