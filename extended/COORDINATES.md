# Coordinates

What this fork publishes, under which coordinates, and at which version. Nothing has been
published to a public repository yet; the table is what a build of `extended` produces.
`compose/publish-local.sh` publishes what an application draws with to the local Maven
repository, and `compose/check-local.py` checks what it left there.

## Groups

Everything this fork publishes goes out under `org.thisisthepy.compose`, never under a
JetBrains group. An artifact under `org.jetbrains.compose` that JetBrains did not build is one
a consumer cannot tell from the real thing, and whichever of the two has the higher version
silently replaces the other.

| JetBrains group | This fork |
|---|---|
| `org.jetbrains.compose.<group>` | `org.thisisthepy.compose.<group>` |
| `org.jetbrains.androidx.<library>` | `org.thisisthepy.compose.androidx.<library>` |

The libraries JetBrains publishes as `org.jetbrains.androidx.*` keep `androidx` in their
group so that the mapping is mechanical in both directions, and so that `navigation` or
`navigation3` can never collide with a Compose group of the same name.

Lifecycle, SavedState, NavigationEvent, WindowManager and the internal annotation and
collection libraries are not published here (nor by JetBrains since 1.13, #3357 and #3151):
Google's `androidx.*` artifacts of them cover every target this fork ships, Linux and MinGW
included, and the fork's modules depend on those.

Artifact names do not change. The groups are set in one place,
`JetBrainsPublication.mavenGroupFor` in `buildSrc-fork` (the build's fork mode), and
everything else follows from it: publications, POMs, Gradle module metadata and klib unique
names. Each published module's `build-fork.gradle` names, in `redirect(...)`, the androidx
group its Android variant points at.
`buildSrc-tests/.../JetBrainsPublicationTest.kt` checks the groups and the redirects.

## Versions

Everything this fork ships is on one version line, so a consumer pins one set: every library
line in `gradle.properties`, the window modules, skiko-awt and the Gradle plugin of
thisisthepy/compose-multiplatform-extended all publish as `<Compose Multiplatform version>-ext.<N>`,
today `1.13.0-ext.2`.

- `N` counts this fork's releases on that Compose, from 1. A release raises it everywhere in
  one commit, and the merge that brings it into `extended` is tagged. The tag alone uploads nothing.
- `1.13.0-rc01-ext.3` was published to local repositories only. Maven Central goes from
  `1.13.0-rc01-ext.2` to `1.13.0-ext.1`.
- A local build that is not a release passes `-Pextended.publication.dev=true` and publishes
  `-ext.<N>-dev`, so it can never shadow the release of the same number in a local repository.
- A version without the suffix is refused when the build is configured.
- The upstream version each line's sources are is kept in `gradle.properties`
  (`extended.upstream.version.<LINE>`) and written into every published POM's description
  ("Upstream version: 1.13.0 (COMPOSE_MATERIAL3 line)."). It is what JetBrains published
  the same sources as in Compose Multiplatform 1.13.0, Compose and Material 3; for Material 3
  Adaptive, Navigation and Navigation 3, which JetBrains releases on their own, it is the
  androidx version they are copied from. The build reads a line's version with that upstream meaning, so
  Material 3 is still an alpha to every check that asks.

`extended/publish-local-all.sh` publishes all of it to the local Maven repository at that
version, the plugin included. It does so only from the commit tagged `v<version>`, because any other
build would replace the release in the local repository, or be taken for it, under the same number:
such a build is published with `--dev`. The "Extended publish local" workflow passes `--dev` by
itself then. `extended/released-version.sh <version>` says which case it is, from the tags of the
fork's own repository.

The plugin is built from the commit `PLUGIN_REVISION` names in that script. A run that publishes it
fails when that commit is not the head of the plugin repository's `extended`, unless a reason is
written: `PLUGIN_BEHIND_REASON` in the script, or for one run `PLUGIN_BEHIND` in the environment
(`plugin_behind` in the workflows). `1.13.0-rc01-ext.3` went out with a plugin 176 commits old
because nothing checked.

`1.11.1-ext.1` and `1.11.1-ext.2` cannot be used from Gradle or Amper through a library's
root (`org.thisisthepy.compose.runtime:runtime` and the like). Their POMs on Maven Central
lack the `<!-- do_not_remove: published-with-gradle-metadata -->` comment, which is what
tells Gradle that a `.module` file sits beside the POM. Without it Gradle reads the POM
alone, a Kotlin Multiplatform root's POM names no target, and the root resolves as an empty
module: the build fails later, on classes it cannot find. The tool that builds the Central
bundle rewrote each POM and dropped its comments. From `1.11.1-ext.3` it keeps them, and
`extended/publish/central_bundle.py` refuses a bundle in which a POM beside a `.module`
lacks the comment. A version on Central cannot be replaced, so those two stay as they are:
use `1.11.1-ext.3` or later.

## Every artifact

Each row is a module's root coordinate. Its targets are published beside it as
`<artifact>-<target>` in the same group and version (`ui-desktop`, `ui-macosarm64`,
`ui-iosarm64`, `ui-js`, `ui-wasm-js`, `ui-linuxx64` and so on), and `desktop` also as
`desktop-jvm-<os>-<arch>` for the six desktop systems. Android variants are not published
by this fork: the root metadata points them at the androidx artifact.

Which targets a module has is what upstream publishes it for, `supportedPlatforms` in
`buildSrc/.../JetBrainsPublication.kt` (the Skiko platforms by default: desktop, macosArm64,
iosArm64, iosSimulatorArm64, js and wasmJs; every platform, tvOS, watchOS, Linux and mingwX64
included, for the runtime and the like). The fork's Compose has no
`iosX64` or `macosX64` target, and so no such artifact. Beyond that list the fork builds
linuxX64 and linuxArm64 for the modules it always has. `extended/publish/check_targets.py`
reads the catalogue and this table and fails the publish workflow when the bundle lacks a root,
a target's component, the root's variant for it, or a row of this table.

A release on Maven Central leaves out no target upstream publishes, and
`extended/publish/check_skip_targets.py` fails the publish workflow on one. Until
1.13.0-rc01-ext.2 the releases had no tvOS or watchOS; they go in from 1.13.0-ext.1. See
"Releases on Maven Central" in README.md.

| Line | JetBrains, Compose Multiplatform 1.13.0 | This fork |
|---|---|---|
| `COMPOSE` | `org.jetbrains.compose.animation:animation:1.13.0` | `org.thisisthepy.compose.animation:animation:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.animation:animation-core:1.13.0` | `org.thisisthepy.compose.animation:animation-core:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.animation:animation-graphics:1.13.0` | `org.thisisthepy.compose.animation:animation-graphics:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.foundation:foundation:1.13.0` | `org.thisisthepy.compose.foundation:foundation:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.foundation:foundation-layout:1.13.0` | `org.thisisthepy.compose.foundation:foundation-layout:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.material:material:1.13.0` | `org.thisisthepy.compose.material:material:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.material:material-icons-core:1.13.0` | `org.thisisthepy.compose.material:material-icons-core:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.material:material-navigation:1.13.0` | `org.thisisthepy.compose.material:material-navigation:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.material:material-ripple:1.13.0` | `org.thisisthepy.compose.material:material-ripple:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.runtime:runtime:1.13.0` | `org.thisisthepy.compose.runtime:runtime:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.runtime:runtime-saveable:1.13.0` | `org.thisisthepy.compose.runtime:runtime-saveable:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui:1.13.0` | `org.thisisthepy.compose.ui:ui:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-skiko:1.13.0` | `org.thisisthepy.compose.ui:ui-skiko:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-geometry:1.13.0` | `org.thisisthepy.compose.ui:ui-geometry:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-backhandler:1.13.0` | `org.thisisthepy.compose.ui:ui-backhandler:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-graphics:1.13.0` | `org.thisisthepy.compose.ui:ui-graphics:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-test:1.13.0` | `org.thisisthepy.compose.ui:ui-test:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-test-junit4:1.13.0` | `org.thisisthepy.compose.ui:ui-test-junit4:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-text:1.13.0` | `org.thisisthepy.compose.ui:ui-text:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-tooling:1.13.0` | `org.thisisthepy.compose.ui:ui-tooling:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-tooling-data:1.13.0` | `org.thisisthepy.compose.ui:ui-tooling-data:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-tooling-preview:1.13.0` | `org.thisisthepy.compose.ui:ui-tooling-preview:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-uikit:1.13.0` | `org.thisisthepy.compose.ui:ui-uikit:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-unit:1.13.0` | `org.thisisthepy.compose.ui:ui-unit:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.ui:ui-util:1.13.0` | `org.thisisthepy.compose.ui:ui-util:1.13.0-ext.2` |
| `COMPOSE` | `org.jetbrains.compose.desktop:desktop:1.13.0` | `org.thisisthepy.compose.desktop:desktop:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3` | `org.jetbrains.compose.material3:material3:1.13.0` | `org.thisisthepy.compose.material3:material3:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3` | `org.jetbrains.compose.material3:material3-ripple:1.13.0` | `org.thisisthepy.compose.material3:material3-ripple:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3` | `org.jetbrains.compose.material3:material3-window-size-class:1.13.0` | `org.thisisthepy.compose.material3:material3-window-size-class:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3` | `org.jetbrains.compose.material3:material3-adaptive-navigation-suite:1.13.0` | `org.thisisthepy.compose.material3:material3-adaptive-navigation-suite:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3_ADAPTIVE` | `org.jetbrains.compose.material3.adaptive:adaptive:1.3.0-beta02` | `org.thisisthepy.compose.material3.adaptive:adaptive:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3_ADAPTIVE` | `org.jetbrains.compose.material3.adaptive:adaptive-layout:1.3.0-beta02` | `org.thisisthepy.compose.material3.adaptive:adaptive-layout:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3_ADAPTIVE` | `org.jetbrains.compose.material3.adaptive:adaptive-navigation:1.3.0-beta02` | `org.thisisthepy.compose.material3.adaptive:adaptive-navigation:1.13.0-ext.2` |
| `COMPOSE_MATERIAL3_ADAPTIVE` | `org.jetbrains.compose.material3.adaptive:adaptive-navigation3:1.3.0-beta02` | `org.thisisthepy.compose.material3.adaptive:adaptive-navigation3:1.13.0-ext.2` |
| `NAVIGATION` | `org.jetbrains.androidx.navigation:navigation-compose:2.10.0-alpha05` | `org.thisisthepy.compose.androidx.navigation:navigation-compose:1.13.0-ext.2` |
| `NAVIGATION` | `org.jetbrains.androidx.navigation:navigation-common:2.10.0-alpha05` | `org.thisisthepy.compose.androidx.navigation:navigation-common:1.13.0-ext.2` |
| `NAVIGATION` | `org.jetbrains.androidx.navigation:navigation-runtime:2.10.0-alpha05` | `org.thisisthepy.compose.androidx.navigation:navigation-runtime:1.13.0-ext.2` |
| `NAVIGATION_3` | `org.jetbrains.androidx.navigation3:navigation3-ui:1.2.0-alpha04` | `org.thisisthepy.compose.androidx.navigation3:navigation3-ui:1.13.0-ext.2` |

## The design systems

`extended/design-systems` is a standalone Amper project of this fork's own, published on the
same version line under one group of its own, `org.thisisthepy.compose.designsystem`, with
each module's directory named as its artifact.

- **One group, not one per system.** `org.thisisthepy.compose.material3` is already the fork's
  Material 3, so a group per system would collide there, and a group named after each of the
  others would take a name a later Compose library of the same name could want.
- **`designsystem-` in every artifact.** A jar's file name is `<artifact>-<target>-<version>`,
  and the version line is shared, so a bare `material3` would write
  `material3-jvm-1.13.0-ext.N.jar` next to the fork's own Material 3 jar in a desktop
  application's library directory; and Amper names a module's klibs after it, so the shared
  source sets' metadata would be `material3_commonMain`, the unique_name of the fork's own
  Material 3 klib, and a consumer's shared source set keeps only one of two klibs that share a
  unique_name. The Kotlin/Native klibs take the full coordinates as their unique_name.
- **Built against this fork's Compose** (`org.thisisthepy.compose.runtime`, `foundation`, `ui`,
  `material3`) at the same version, for every target. On Android those roots send the
  consumer to androidx (`androidx.compose.*`), so an Android application gets androidx's
  Compose and nothing else. JetBrains' `org.jetbrains.compose.*` is never named: next to the
  fork's it would be the same classes twice under two groups, and klib unique names the fork's
  klibs do not answer to (see "What it costs").

Every module is published for `jvm`, `android`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`,
`linuxX64`, `linuxArm64`, `mingwX64` and `wasmJs`, Amper's way: the root `<artifact>` and one component per target,
`<artifact>-jvm`, `-android` (an aar), `-iosarm64`, `-iossimulatorarm64`, `-macosarm64`,
`-linuxx64`, `-linuxarm64`, `-mingwx64` and `-wasmjs`. A consumer names the root. `extended/publish/check_targets.py
--amper-project extended/design-systems` reads the platforms from each module.yaml and fails
the publish workflow when one of them is missing from the bundle.

| Module | What it is | This fork |
|---|---|---|
| `designsystem/` | core: the contract every system speaks (colour roles, styles, `DesignSystem`) | `org.thisisthepy.compose.designsystem:designsystem:1.13.0-ext.2` |
| `designsystem-liquid-glass/` | the Liquid Glass material | `org.thisisthepy.compose.designsystem:designsystem-liquid-glass:1.13.0-ext.2` |
| `designsystem-material3/` | Material 3, delegating to the fork's `material3` | `org.thisisthepy.compose.designsystem:designsystem-material3:1.13.0-ext.2` |
| `designsystem-cupertino/` | Cupertino (iOS) | `org.thisisthepy.compose.designsystem:designsystem-cupertino:1.13.0-ext.2` |
| `designsystem-fluent/` | Fluent 2 | `org.thisisthepy.compose.designsystem:designsystem-fluent:1.13.0-ext.2` |
| `designsystem-gnome/` | GNOME 50 (Adwaita) | `org.thisisthepy.compose.designsystem:designsystem-gnome:1.13.0-ext.2` |
| `designsystem-breeze/` | KDE Breeze | `org.thisisthepy.compose.designsystem:designsystem-breeze:1.13.0-ext.2` |
| `designsystem-deepin/` | Deepin (DDE) | `org.thisisthepy.compose.designsystem:designsystem-deepin:1.13.0-ext.2` |
| `designsystem-adaptive/` | the layer above them: picks a system for the platform | `org.thisisthepy.compose.designsystem:designsystem-adaptive:1.13.0-ext.2` |

## What is not renamed, and why

- **skiko's klibs.** Every target but the desktop and `mingwX64` uses JetBrains' own
  `org.jetbrains.skiko:skiko-<target>:0.156.1`. What this fork publishes is the module Compose
  asks for, `org.thisisthepy.compose.skiko:skiko:1.13.0-ext.2`: JetBrains' root with the
  desktop variants pointing at this fork's `skiko-awt`, and `mingwX64` variants, which JetBrains'
  lacks, pointing at this fork's `skiko-mingwx64`
  (`extended/skiko/publish-skiko-root.py`). `extended/skiko/repoint-skiko.py` changes every
  module of this fork from JetBrains' root to this one, in the local repository and in the
  Central bundle. One module for every target is what lets a source set shared by the desktop
  and a native target use `org.jetbrains.skia` with no skiko dependency of its own;
  `extended/publish/central_bundle.py validate` refuses a module still on JetBrains' root.
- **skiko-awt** is the patched jar (the AWT switch),
  `org.thisisthepy.compose.skiko:skiko-awt:1.13.0-ext.2`, from
  `extended/skiko/build-skiko-awt.sh`. Each variant of its Gradle module metadata declares one
  capability, its own coordinate, because Amper accepts no other, and `validate` refuses a
  second. Its natives are JetBrains' `skiko-awt-runtime-*` jars at `0.156.1`, and its packages
  are skiko's own.
- **Stubs this fork depends on from JetBrains.** Some modules depend on JetBrains artifacts
  at fixed versions that carry no classes and only point at androidx (the runtime and the
  like).
  They cannot duplicate anything, and the klib resolver needs some of them by name, so they
  are left as they are.
- **material-navigation** still depends on JetBrains'
  `org.jetbrains.androidx.navigation:navigation-compose:2.9.2`, and through it on JetBrains'
  Compose UI 1.8.2: a second copy of Compose UI for anyone using it with this fork. Pointing it
  at this fork's navigation-compose makes a stable library depend on an alpha one, which the
  dependency stability check refuses. Still to be decided.

## What it costs

Third-party Compose libraries are built against `org.jetbrains.compose`. Next to this fork
they bring JetBrains' Compose in a second time, which Gradle cannot resolve away because the
groups differ, and their klibs name JetBrains' klib unique names, which this fork's klibs do
not answer to. Anything used with this fork has to be built against it.
