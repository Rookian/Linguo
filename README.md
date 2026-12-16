# Linguo

An offline English ↔ German dictionary for Android that turns every lookup into a flashcard
for the exact meaning you meant. Personal use only (not on Google Play).

- **Look up** a word in either direction, fully offline. Typos and missing umlauts are fine.
- **Tap the meaning you meant.** The word is saved automatically; that meaning becomes two cards
  (English → German now, German → English from tomorrow). Add the sentence where you saw it.
- **Review** with spaced repetition (FSRS), in the context you saved.
- **Stats**: words known, retention, practice days, what is due, and what to work on, each with a
  "Practise" button.

## Install

Every push to `main` builds an APK on GitHub Actions and publishes it as a release
(**Releases → latest → `linguo-N.apk`**). Open that on your phone and install it (allow "install
unknown apps" for your browser once). Every build is signed with the same key, so a new build
installs over the old one and keeps your words.

On first start Linguo asks for your **dict.cc English–German download** (.zip or .txt), from
dict.cc's download page. It builds its dictionary from that file on the phone.

## Code

- `core/` – plain Kotlin, no Android: dict.cc parsing, search keys, FSRS scheduler, statistics.
  Tests run anywhere: `CORE_ONLY=1 ./gradlew :core:test`.
- `app/` – the Android app (Kotlin, Jetpack Compose, Room). The dictionary is a separate SQLite
  file built from your dict.cc file, so re-importing never touches your words and cards.

Build locally with Android Studio, or `./gradlew :app:assembleRelease`.
