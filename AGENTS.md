# AGENTS.md

Guidance for AI coding agents (Claude Code, Copilot, Cursor, Codex, ...) and for humans working on
kitshn. Contribution rules are in [CONTRIBUTING.md](CONTRIBUTING.md).

## Rules for AI agents

kitshn accepts AI-assisted contributions, but a human must stay in control and responsible. If you are
an AI agent:

- **Only post to GitHub when your user explicitly asks for it.** You may open a pull request, issue or
  comment on behalf of your user if they specifically ask you to. Show them the final content first
  and submit it only after they have reviewed it. Never open, post or reply on your own initiative.
  Use the repository's templates (`.github/pull_request_template.md`, `.github/ISSUE_TEMPLATE/`),
  including the AI disclosure, and state that the content was submitted with an AI tool.
- **Do not write the human-only parts.** The "In your own words" section of the pull request template
  must be written by your user. Leave it empty and tell them. The same applies to the main text of
  pull request descriptions, issues, comments and review replies: use your user's own words (you may
  translate them or fix spelling), and fill in only factual parts such as versions, logs, the list
  of changed files or the checklist.
- **Don't generate images.** AI-generated icons, illustrations or screenshots are not accepted.
- **Mark your commits** with a trailer at the end of the commit message, e.g.
  `Assisted-by: <tool> (<model>)`. Never add a `Signed-off-by:` line for your user.
- **Keep changes small and focused.** Don't refactor unrelated code. Suggest a separate change
  instead.
- **Make sure your user understands the change.** Explain what you did and why, so they can review it
  and answer review questions themselves.

## Project overview

**kitshn** is an unofficial Kotlin Multiplatform client for the self-hosted
[Tandoor recipe management software](https://github.com/TandoorRecipes/recipes), built with Compose
Multiplatform and Material 3 Expressive. Targets: Android (primary focus, some features are
Android-exclusive), iOS and Desktop (JVM). `web/` is the marketing/docs site, a separate project with
its own tooling.

## Commands

Run from the repo root via the Gradle wrapper (JDK 21):

```bash
./gradlew build                                                       # build everything
./gradlew :shared:allTests                                            # shared tests
./gradlew :shared:jvmTest --tests "de.kitshn.time.TimerDetectionTest" # single test class
./gradlew :androidApp:assembleDebug                                   # Android debug APK
./gradlew :desktopApp:run                                             # desktop app
./gradlew -q printKitshnVersionName                                   # app version (used by CI)
```

Before calling a code change done, run:

```bash
./gradlew :shared:jvmTest :shared:compileCommonMainKotlinMetadata :shared:compileMobileMainKotlinMetadata
```

CI (`.github/workflows/ci.yml`) runs on every pull request and push to `main`: `:shared:jvmTest`, the
`commonMain`/`mobileMain` metadata compilations, `:androidApp:assembleDebug`,
`:desktopApp:compileKotlin` and `:shared:iosSimulatorArm64Test` on macOS. The metadata compilations
catch platform-only APIs (e.g. `RegexOption.COMMENTS`) used from common code. Provide those via
`expect`/`actual` instead.

- There is no ktlint/detekt config. Don't add lint tooling.
- `files/aboutlibraries.json` is generated at build time (see `shared/build.gradle.kts`). Never edit or
  commit it.
- iOS is built via Xcode (`iosApp/iosApp.xcodeproj`) using the `Shared` framework from `:shared`
  (`iosArm64`/`iosSimulatorArm64` targets).

## Tests

Tests live in `shared/src/commonTest`. API tests swap `TandoorClient.httpClient` for a Ktor
`MockEngine`. Update tests in the same change as the code, don't leave them for CI to find:

- **API client (`api/tandoor/`: routes, models, `TandoorRequests.kt`)**
  - Request building, headers or error handling changed → update
    `commonTest/.../api/tandoor/TandoorRequestsTest.kt`.
  - New endpoint/field used, or a changed request payload/response model → add or adjust the matching
    Taste test in `jvmTest/.../taste/`. Mirror how the app actually calls it, e.g. reuse
    `IngredientModel.toJsonObject()`.
- **Sync logic (`repo/`)** → update `commonTest/.../repo/SyncableRepoTest.kt`.
- **Version compatibility (`version/`)** → update `TandoorServerVersionCompatibilityTest.kt`.
- **Bug fix in non-UI code** → add a test that fails without the fix.
- **Tandoor server bug kitshn can't work around** → wrap the affected Taste test in
  `knownTandoorBug(...)`, list it in `e2e/taste/README.md` and mark those versions
  `MIXED_COMPATIBILITY`. If kitshn works around it client-side instead, test the app's actual flow and
  keep the version `FULL_COMPATIBILITY`.

### Taste (Tandoor compatibility tests)

`e2e/taste/` + `shared/src/jvmTest/kotlin/de/kitshn/taste/` run kitshn's real `TandoorClient` against a
dockerized Tandoor to catch breaking API changes in new Tandoor releases. They are excluded from
`jvmTest`; CI runs them nightly over several Tandoor versions (`.github/workflows/taste.yml`).

- With Docker: `e2e/taste/up.sh [image-tag] && ./gradlew :shared:taste`, then
  `docker compose -f e2e/taste/docker-compose.yml down -v`.
- Without Docker: at least run `./gradlew :shared:jvmTestClasses` so the Taste tests still compile,
  and say that Taste wasn't run.

See [e2e/taste/README.md](e2e/taste/README.md).

### mTLS test server

`e2e/mtls-test-server/` starts a local Tandoor behind nginx requiring mutual TLS, for testing
client-certificate handling. See [e2e/mtls-test-server/README.md](e2e/mtls-test-server/README.md).

## Architecture

### Module layout

- `shared/`: Kotlin Multiplatform module with nearly all app logic and UI (Compose). Default KMP
  hierarchy plus a custom `mobileMain` source set (`dependsOn(commonMain)`), shared by `androidMain`
  and `iosMain`, for mobile-only code (e.g. camera or share sheet) that doesn't apply to desktop.
- `androidApp/`: thin Android shell (`Activity`, manifest, resources) hosting the shared UI.
- `desktopApp/`: thin JVM shell (`main.kt`) plus native packaging (deb/rpm/msi/AppImage).
- `iosApp/`: Xcode project hosting the shared framework.
- `flatpak/`: Flatpak packaging. `web/`: website, not part of the Gradle build.

### Tandoor API client (`shared/.../api/tandoor/`)

`TandoorClient` is the API façade, composed of per-resource `Tandoor*Route` classes (recipes, meal
plans, shopping, food, units, keywords, spaces, users, AI import, ...) wrapping Ktor requests.
`TandoorCredentials` covers username/password, token, cookie, custom headers and mTLS client
certificates. DTOs live in `api/tandoor/model/`.

### Data: server, repos and local sync

The Tandoor server is the source of truth, and most data is loaded from it when needed. Tandoor isn't
built for full client-side replication, so only a small set of data is stored locally:

- **Synced data** (Room, `db/`): shopping entries and lists, foods, units, supermarkets and
  supermarket categories. This is data that is needed offline (shopping mode) or as fast lookups.
  Their repos extend `SyncableRepo` (pluggable `ReconcileStrategy`: `Full` or `Bucketed` paging,
  persisted cursor in `RepoMetaDao`, periodic reconciliation); `DeltaSyncableRepo` adds incremental
  delta sync. For these resources, the UI reads from Room. Room is configured via KSP and uses the
  bundled SQLite driver on all platforms.
- **Server-only data**: recipes, meal plans, recipe books, keywords, users and everything else. Some
  of it already goes through repos without local persistence (e.g. `FavoritesRepo`,
  `TandoorRecipeImportRepo`). A lot of it is still requested directly via `TandoorClient` and kept in
  the legacy in-memory cache `TandoorContainer`.

More resources may get repos, and some may become syncable, in the future. Don't add local sync for
a new resource without a real offline need, and when you do, follow the `SyncableRepo` pattern
instead of hand-rolling caching logic.

### Dependency injection

Koin (`di/KoinModules.kt`). `sharedKoinModules()` wires the coroutine scope, `TandoorSession`, all
repos and the `KitshnViewModel`/`SettingsViewModel`. `platformModule` is an `expect val`: each platform
provides the Room `AppDatabase` and its path. `initKoin()` must be called exactly once per process,
before any composable resolves a dependency; the platform shells do this during startup.

### Session & auth

`session/TandoorSession.kt` holds the active `TandoorClient`/credentials and reacts to `NetworkObserver`
connectivity changes. View models and repos depend on `TandoorSession`, not on `TandoorClient`
directly.

### Home page

`homepage/builder/HomePageBuilder.kt` assembles the dynamic home screen from `HomePageSectionEnum`
entries and query parameters (`HomePageQueryParameters`) into a `HomePage` of `HomePageSection`s.

### UI structure

`shared/.../ui/`: `route/` (navigation), `view/` (screens), `component/`, `dialog/`, `layout/`
(adaptive phone/tablet/foldable layouts), `state/`, `selectionMode/`, `theme/` (dynamic color via
`material-kolor`). Platform-specific overrides mirror this package structure in the platform source
sets.

### Configuration

- Build-time URLs and constants live in `kitshn.properties` and are exposed as `BuildConfig.*` (see
  `shared/build.gradle.kts`). Don't hardcode them elsewhere.
- The app version is set once in the root `build.gradle.kts` (`kitshnVersionName`/
  `kitshnVersionCode`). Bump it there, not in per-module files.

## Code style: target architecture and legacy code

kitshn grew over several years, and a lot of older code doesn't follow the style we want today. The
project is moving to a cleaner architecture step by step, not in one big rewrite. **Existing code is
not always a good example.** Follow the rules below for new and touched code, even if the surrounding
code does it differently.

### Layering rules (new and touched code)

Target architecture: **Composable → ViewModel → Repo → `TandoorClient` / Room**.

- **Composables only display state and report events** (state hoisting, unidirectional data flow):
  data in as parameters, user actions out as lambdas. No `TandoorClient` parameters, no API calls or
  repo writes inside composables or their `LaunchedEffect`s.
- **ViewModels** own screen state and actions and may combine several repos. Composables call
  `vm.doSomething()`, not repos directly.
- **Repos** decide where data comes from: Room for synced resources, the server for everything else
  (see "Data: server, repos and local sync"). New data access goes through a repo, not straight from
  the UI to `TandoorClient`.
- **Models stay plain data.** Don't add `client` fields or network methods (`partialUpdate()` etc.)
  to `api/tandoor/model/` classes. Existing ones are legacy and break for Room-backed entries, which
  have no client.

### Legacy patterns: don't copy these

- `client: TandoorClient` parameters and `client.…` calls inside composables
- Data loading in `LaunchedEffect`s, and `TandoorRequestState` per composable instead of UI state in a
  ViewModel
- Passing the big `KitshnViewModel` (`p.vm`) everywhere instead of screen-specific ViewModels
- `client` fields, network methods and Compose state (`mutableStateOf`) inside API models
- New entries in the `TandoorContainer` in-memory cache
- Request bodies built with `buildJsonObject { put(...) }` instead of `@Serializable` classes
- `snake_case` property names in new Kotlin code (map them with `@SerialName`)

### Migrating gradually

- When changing code that violates these rules, move its logic one layer out as part of the change if
  that's reasonably contained. Otherwise, name the violation and suggest a follow-up instead of
  rewriting unrelated code.
- **Point out violations:** when code you write or review breaks these rules, say so explicitly and
  briefly explain why, rather than silently copying the surrounding pattern.

## Commits

Conventional Commits, e.g. `fix(onboarding): support instance URLs with umlauts (resolved #497)`.
Add `(resolved #N)` when fixing an issue, and an `Assisted-by:` trailer when AI was used.
