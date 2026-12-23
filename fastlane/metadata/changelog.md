### ✌️ kitshn 2.2.0

Hey!

Once again I found some time to work on kitshn.

This release fixes an issue caused by changes in Tandoor and some major issues which were long overdue.

I also started working on improving kitshn's architecture, which is badly needed.
I started working on kitshn while I was in high school, and you'll notice that when you take a look at the code.

I also added a new test suite which should hopefully catch breaking API changes way sooner, even before they are released in Tandoor stable.

As some of you may have noticed, I didn't have much time to work on my personal projects in the last few months, and kitshn suffered a bit under that.
I hope that I can find more time to take care of kitshn and my other projects in the next year.

Until then, I wish happy holidays and a happy new year to whoever reads this! :) 🎄🥂

---

#### ✨ New
- Errors now show up in one consistent place, with Tandoor's own explanation up front and the technical details tucked away. You can select and copy all of it
- Shop later / shop now: postpone shopping list entries and they come back on their own once the delay is over (uses your Tandoor default delay, works offline) (#449)

#### 🐛 Fixed
- kitshn no longer crashes on launch when syncing runs into conflicting local data. It rebuilds its local database instead (#470, #473)
- Going offline or hitting a server error no longer crashes the app on several screens
- Error messages from Tandoor are shown in full, including problems with specific fields and plain-text errors (#468 — thanks to @diegokhorinis)
- Adding a meal plan's recipe to the shopping list works again (#478)
- Creating a new recipe after saving one no longer overwrites or deletes the recipe you just saved (#478)
- Shopping list entries deleted on the server no longer block syncing. Adding new items doesn't hang anymore (#456, #478)
- Recipes shared from servers on a non-default port open correctly
- Unit and food dropdowns no longer reopen or steal focus after you leave the field, show at most 3 suggestions, and close when the picked entry matches what you typed (#432, #435, #444, #471 — thanks to @shy-tangerine)
- Social media import no longer waits forever, shows the real error instead of "null", and lets you check and edit the recipe name before saving (#469 — thanks to @diegokhorinis)
- Tapping anywhere on a row or chip in ingredient dialogs and meal plan cards now works
- The predictive back gesture uses the right animations
- Tandoor versions kitshn hasn't checked yet show as "Compatibility unknown" instead of "Partially compatible"
- iOS: mTLS client certificates work, including on servers with an untrusted certificate (#441)
- iOS: meal plan day labels are no longer off by one west of UTC (#398, #423)
- Android: release builds no longer show the debug settings or log request details

#### 🔧 Under the hood
Library list generated at build time, plus Kotlin, AGP, Gradle and Compose updates.

---

<details><summary>Full commit list</summary>

```
- fix(aboutlibraries): exclude jogamp libraries for reproducible F-Droid builds
- fix(shopping): drop entries deleted on the server instead of retrying forever
- fix(recipe): don't reuse a saved recipe as the next new recipe
- fix(android): log at Info level in release builds
- refactor: remove dead id-stripping in ingredient allocation
- fix(android): stop treating release builds as debug builds
- build: enable parallel IDE sync
- chore: ignore nightly and flatpak build output and generated fastlane README
- chore: stop tracking machine-specific IDE files
- fix(ios): treat 403 responses over mTLS as 403 again
- fix(ios): offer the mTLS dialog for servers with an untrusted certificate
- fix(ios): make mTLS client certificates work
- feat(ui): make Tandoor's error explanation selectable
- fix(api): show Tandoor's msg, nested field paths and plain-text errors
- feat(ui): make error details selectable
- feat(ui): central error and message handling
- refactor: dissolve the model package
- refactor: split Utils.kt into a util package
- perf(favorites): remember the favorites recipe book instead of searching all books
- refactor: turn FavoritesViewModel into FavoritesRepo
- refactor: turn SettingsViewModel into SettingsRepo in a settings package
- refactor(shopping): move list actions into ShoppingViewModel
- fix: don't crash when Tandoor requests fail outside a request state
- refactor(api): replace TandoorRequestsError with typed TandoorApiException
- refactor(api): centralize auth, timeouts, logging and errors in Ktor plugins
- feat(shopping): shop later / shop now for shopping list entries
- refactor: replace deprecated kotlinx.datetime.Instant with kotlin.time.Instant
- fix(db): rebuild local database instead of crashing on sync errors
- fix(nav): use route pop transitions for predictive back gestures
- fix(input): limit unit dropdown to 3 entries like the food dropdown
- fix(input): don't reopen unit/food dropdowns after the field lost focus
- fix(ui): settings items too tall after Material 3 1.13 upgrade
- fix(links): keep the port in shared recipe links, unify link handling
- fix(ui): make whole row/chip clickable in ingredient dialogs and meal plan cards
- test: add Taste, Tandoor compatibility tests against real servers
- fix(version): treat unknown Tandoor minor versions as "Unknown"
- ci: add CI workflow, Dependabot and unit tests
- chore(aboutlibraries): generate library list at build time
- chore(libs): bump Kotlin, AGP, Gradle and Compose
- fix(ios): meal plan day labels off by one west of UTC (resolved #398, #423)
- fix(mealplan): add to shopping list not working in meal plan dialog
- fix(input): close unit dropdown when the picked entry matches the typed text
- style: name social import timeout
- fix(import): show social import error instead of null
- fix(import): refresh editable name for each preview
- fix(import): require and edit recipe name before saving
- fix(import): stop social media import from waiting forever
- fix(ios): adopt UIScene life cycle for iOS 27 (resolved #462, #452)
```

</details>

**Full Changelog**: https://github.com/kitshn-app/kitshn/compare/v2.1.6...v2.2.0
