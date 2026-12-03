# Moving the base from v1.13.0-rc01 to v1.13.0 (#350)

## Findings (2026-12-04)

- **The tag exists.** `JetBrains/compose-multiplatform-core` has the tag `v1.13.0` (annotated
  `6bc0ecd7`, commit `81dc2711`). `v1.13.0-rc01` is `f39822e6` and is already an ancestor of
  `extended` (#349). `v1.13.0+dev5276` is the same commit as `v1.13.0`. Merge the tag, not the
  +dev name.
- **Size.** 9 commits, 25 files, +443 / -2394:
  - Merge androidx.compose 1.13.0 (#3643) and androidx.compose.material3 1.5.0 (#3642).
  - Material 3: `ComponentStyles` and `ComponentProperties` are removed (common, android, skiko,
    commonStubs). `Checkbox`, `RadioButton`, `SearchBar`, `ShortNavigationBar`,
    `WideNavigationRail`, `NavigationItem`, `ScrollField`, `TimePicker` and `MaterialTheme`
    are trimmed to match, and `material3-ripple` `Ripple.kt` changes. This removes public API,
    so the material3 API dumps have to follow, along with any fork code or design system that
    used `ComponentStyles`.
  - `ui-text` `ParagraphIntrisics.nonAndroid.kt`: `@Deprecated` aligned with commonMain (#3664).
  - `redirectversions.toml`: `androidx.compose` goes from 1.13.0-rc01 to 1.13.0, and
    `androidx.compose.material3` from 1.5.0-rc01 to 1.5.0.
  - No Kotlin or skiko version change (`gradle/libs.versions.toml` is untouched). Kotlin 2.4.20
    and skiko 0.156.1 stay. The PR says so for the consumers.
- **Conflicts.** `extended` changes none of the 25 files relative to `v1.13.0-rc01`.
  `git diff --name-only v1.13.0-rc01 ext/extended` shares no path with the upstream list, so
  the merge should have no textual conflicts. The risk is semantic: fork code, design systems
  (`extended/design-systems`) or API dumps that use the removed Material 3 `ComponentStyles`
  API. Check with `git grep ComponentStyles -- extended` before merging.

## Version strings that change

`1.13.0-rc01` appears in 36 files on `extended`. These change to the `-ext.1` coordinates and
the new upstream version lines:

- `gradle.properties`: `jetbrains.publication.version.{COMPOSE,COMPOSE_MATERIAL3,
  COMPOSE_MATERIAL3_ADAPTIVE,NAVIGATION,NAVIGATION_3}` become `1.13.0-ext.1`;
  `extended.upstream.version.{COMPOSE,COMPOSE_MATERIAL3}` become `1.13.0`; update the comment
  above them too.
- `redirectversions.toml`: the merge brings this change.
- `extended/COORDINATES.md` (table and text), `extended/README.md`, `extended/README_ko.md`,
  `extended/CHANGELOG.md`, `extended/CHANGELOG_ko.md` (a new entry; the rc entry stays as
  history).
- Build and publish scripts: `extended/publish-local-all.sh`, `extended/compose/publish-local.sh`,
  `extended/compose/consumer-check/build.gradle.kts`,
  `extended/compose/consumer-check/mingw-program/{build,settings}.gradle.kts`,
  `extended/skiko/build-skiko-awt.sh`, `extended/window/scripts/publish-native-linux.sh`,
  `extended/tests/dev-version.test.sh`.
- Module files: `extended/window/{common,scene,windows-shared}/module.yaml`,
  `extended/window/native/{linux,linux-scene,macos}/module.yaml`,
  `extended/window/graalvm/graalvm-{linux,macos,windows}/module.yaml`,
  `extended/design-systems/libs.versions.toml`,
  `extended/design-systems/publish.module-template.yaml`.
- CI: `.github/workflows/extended-skiko-awt-jar.yml`, `extended-window-publish.yml`.
- Probably history, so likely left as they are (they name the rc as the point where something
  changed): `.github/workflows/compose-tests.yml`, `extended-public-api.yml`,
  `AwtFreeTextDirectionTest.desktop.kt`, `extended/window/scene/src/.../ComposeWindow.kt`,
  `SceneContext.kt`, `test/.../SceneFrame.kt`, `native/macos/test/HeldButtonsTest.kt`,
  `designsystem-liquid-glass/.../ConcentricOutlineTest.kt`. Check each one: change the string
  only where it is a coordinate, not a reference to when something changed.

After the edit, `git grep 1.13.0-rc01-ext` must match only the CHANGELOG history.

## Steps

1. Wait until #349 is merged (done: rc01 is in `extended`).
2. `git fetch origin tag v1.13.0`, branch `base/1.13.0` off `ext/extended`, then
   `git merge --no-ff v1.13.0` (no conflicts expected).
3. Run `git grep ComponentStyles -- extended compose` and fix any fork use of the removed API.
4. Change the version strings above until `git grep 1.13.0-rc01-ext` is clean.
5. Update the API dumps for material3 and material3-ripple. Upstream's dumps come with the
   merge; confirm that any extra dumps the fork has still match, and check material-icons-core's
   dump.
6. Push to `dev-ci` and tell thisisthepy's leader that the full suite has started.
7. Before publishing: the consumer check passes (K/N linuxX64, mingwX64 and macosArm64 link);
   material-icons-core compiles with a matching API dump; PMP #191 checks
   `1.13.0-ext.1-dev` from publish-local through pmp-binder.
8. Open the PR into `extended`. It lists that Kotlin and skiko did not change and that Material 3
   `ComponentStyles` was removed. Publish `1.13.0-ext.1` and notify PMP #191 and
   pythonx-compose. The rc versions are not republished and get no compatibility layer.
