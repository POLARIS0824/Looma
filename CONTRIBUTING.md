# Contributing to Looma

Thanks for helping. This guide covers how to report a problem, set up the project, and open a pull request.

## Report a bug or ask for a feature

Search the [existing issues](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/issues) first. If nothing matches, open a new issue with the bug report or feature request template.

A useful bug report includes the following facts:

- The Looma version from **Settings** > **About**.
- The device model and Android version.
- The steps that cause the bug, and what you expected instead.
- A screenshot, or the output of `adb logcat`, if you have one.

Do not attach a personal vault. Reduce the problem to one or two sample notes.

## Set up the project

You need JDK 25, Android SDK Platform 37, and Git. Android Studio is optional.

1. Fork the repository and clone your fork.
2. Open a terminal in `android/`. Run every Gradle command from that folder.
3. Build the debug APK:

	```bash
	./gradlew assembleDebug
	```

4. Install it on a connected device or emulator:

	```bash
	./gradlew installDebug
	```

On Windows, use `.\gradlew.bat` in place of `./gradlew`.

The Firebase model in **Ask** needs `android/app/google-services.json`. That file is not in the repository. Without it, the build still succeeds and every other feature works. To use the Firebase model, create a Firebase project with AI Logic and App Check, then download the file from the Firebase console.

## Make a change

1. Create a branch from `main`.
2. Keep the change focused on one topic.
3. Before you change UI code, read [`android/DESIGN.md`](android/DESIGN.md). It sets the rules for color, type, shape, and motion.
4. Put user-visible text in `res/values/strings.xml` and add the matching entry to `res/values-zh/strings.xml`.
5. Add an icon with `tools/fetch_material_symbols.py`. Do not draw icons by hand.
6. Run the checks that CI runs:

	```bash
	./gradlew :app:assembleDebug
	./gradlew :markdown-core:test :app:testDebugUnitTest
	./gradlew :app:lintDebug
	```

7. If your change touches files on disk, links, or the index, also run the instrumented tests on an emulator:

	```bash
	./gradlew connectedDebugAndroidTest
	```

`./gradlew check` also runs `verifyTypography`. That task fails the build if a `.kt` file outside `ui/theme/` and `ui/markdown/` hard-codes a font style.

## Write commit messages

Use [Conventional Commits](https://www.conventionalcommits.org/). Write one line in the imperative mood and name the area in the scope.

```text
feat(search): rank passages with reciprocal rank fusion
fix(note): keep the cursor after a toolbar edit
docs: add the sync guide
```

## Open a pull request

1. Push your branch and open a pull request against `main`.
2. Fill in the template. Say what changed, why, and how you tested it.
3. Add a screenshot or a short recording for a UI change.
4. Wait for CI to pass. A maintainer reviews the pull request after that.

## Project rules

- Markdown files are the only content store. Do not put note text in Room or DataStore.
- Treat the vault as user data. Every write goes through `NoteRepository` and `VaultWriteCoordinator`.
- Keep `markdown-core` free of Android dependencies.
- The Room schema stays at version 1 during early development. Uninstall old builds after a schema change.
- The `windows/` client is paused. Pull requests for it are not reviewed right now.

## License

By contributing, you agree that your contribution is licensed under the [GPL-3.0](LICENSE). Follow the [code of conduct](CODE_OF_CONDUCT.md) in all project spaces.
