# Contributing to Looma

This guide covers how to report a problem, set up the project, run checks, and open a pull request.

## Report a bug or request a feature

Search the [existing issues](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/issues) first. If nothing matches, open a new issue with the bug report or feature request template.

Include these details in a bug report:

- The Looma version from **Settings** > **About**.
- The device model and Android version.
- The steps that trigger the bug and what you expected instead.
- A screenshot or the output of `adb logcat`, if available.

Do not attach a personal vault. Reduce the problem to one or two sample notes.

## Set up the project

You need JDK 25, Android SDK Platform 37, and Git. Android Studio is optional.

1. Fork the repository and clone your fork.
2. Open a terminal in `android/`. Run every Gradle command from that directory.
3. Build the debug APK:

	```bash
	./gradlew assembleDebug
	```

4. Install the APK on a connected device or emulator:

	```bash
	./gradlew installDebug
	```

On Windows, use `.\gradlew.bat` in place of `./gradlew`.

## Make a change

1. Create a branch from `main`.
2. Keep the change focused on one topic.
3. Before you change UI code, read [`android/DESIGN.md`](android/DESIGN.md). It defines the rules for color, typography, shape, and motion.
4. Put user-visible text in `android/app/src/main/res/values/strings.xml` and add the matching entry to `android/app/src/main/res/values-zh/strings.xml`.
5. Add Material Symbols icons with `android/tools/fetch_material_symbols.py`. Do not draw icons by hand.
6. Run the checks before pushing:

	```bash
	./gradlew :app:assembleDebug
	./gradlew :app:testDebugUnitTest
	./gradlew check
	```

7. If your change touches files on disk, links, or the Room index, run the instrumented tests on an emulator or device:

	```bash
	./gradlew connectedDebugAndroidTest
	```

`./gradlew check` runs Android Lint plus two project verification tasks:

- `verifyTypography` fails the build if a Kotlin file outside `core/ui/theme/` and `core/ui/markdown/` hardcodes a font style.
- `verifyFeatureBoundaries` fails the build if any file violates the `core/` and `feature/` dependency rules.

## Write commit messages

Use [Conventional Commits](https://www.conventionalcommits.org/). Write one line in the imperative mood and name the area in the scope.

```text
feat(search): rank passages with reciprocal rank fusion
fix(note): keep the cursor after a toolbar edit
docs: update architecture and getting started guides
```

## Open a pull request

1. Push your branch and open a pull request against `main`.
2. Fill in the template. State what changed, why, and how you tested it.
3. Attach a screenshot or short recording for any UI change.
4. Wait for CI to pass before requesting review.

## Project rules

- Markdown files are the only content store. Do not put note text in Room or DataStore.
- Treat the vault as user data. Every write goes through `NoteStore` and `VaultWriteCoordinator`.
- Keep `core/markdown/` free of Android and AndroidX dependencies.
- Room schemas stay at version 1 during early development. Uninstall old builds after a schema change.
- Development of the `windows/` client is paused. Pull requests for `windows/` are not reviewed right now.

## License

By contributing, you agree that your contribution is licensed under the [GPL-3.0](LICENSE). Follow the [code of conduct](CODE_OF_CONDUCT.md) in all project spaces.
