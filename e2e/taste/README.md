# Taste — Tandoor compatibility tests

Taste runs kitshn's real API client against real Tandoor servers to find out
whether a Tandoor release breaks kitshn, ideally before users update.

Every test signs in the same way onboarding does, then drives kitshn's
`TandoorClient` routes and models for one area of the app. Request payloads are
built with the app's own code where possible (e.g. the step editor's
`IngredientModel`). When Tandoor renames, removes or retypes a field kitshn relies
on, the failing test names the exact model and field, e.g.

```
MissingFieldException: Field 'id' is required for type 'TandoorUser' … at path: $.created_by
```

Fields Tandoor *adds* never cause failures (kitshn parses with `ignoreUnknownKeys`).

## What is covered

| Test class | Area |
| --- | --- |
| `ConnectionTaste` | Reachability, allauth sign-in, wrong password, server version (and that the compatibility check can classify it), user, space, preferences, space switching, AI provider list |
| `RecipeTaste` | Create/edit/delete recipes, steps + ingredients, adding/deleting steps, search & food filter, share link, cook log, adding ingredients to shopping |
| `RecipeEditingTaste` | Editing an existing step (`updateRaw`), ingredient allocation between steps, combining steps, image upload + loading |
| `RecipeSearchTaste` | Keyword (incl. exclusion), book, rating and custom filters, all sort orders, opening a public share link without an account |
| `PantryTaste` | Foods, units, keywords, supermarkets & categories; food paging as used by bucketed reconcile |
| `ShoppingTaste` | Add entries (new/existing food), bulk check/uncheck, amount/unit edits, delete, shopping lists |
| `PlanningTaste` | Meal types, meal plans (date ranges, adding to shopping on create and edit), recipe books, entries and full listings |

The tests live in `shared/src/jvmTest/kotlin/de/kitshn/taste/` and are excluded
from the normal `jvmTest` run.

**Not covered**, on purpose:

- AI import (`/ai-import/`): needs a real AI provider key; costs money and answers are not deterministic.
- Recipe import from URL (`/recipe-from-source/`) and `setImageUrl`: Tandoor fetches external websites.
- Step file downloads (`/download-file/`): kitshn cannot attach files, the test would have to fake them in the database.
- Browser/social login (WebView): web UI, not API; it yields the same session cookie the allauth tests use.

## Known Tandoor bugs

Bugs in Tandoor itself that kitshn cannot work around are wrapped in
`knownTandoorBug(...)`: on affected versions a failure is reported as **skipped**
(with the reason) instead of failed; everywhere else the test runs normally, so a
fix in Tandoor is picked up automatically.

| Tandoor | Bug |
| --- | --- |
| 2.4.0 – 2.5.0 | Adding a shopping entry that creates a new food → HTTP 500 (fixed in 2.5.1) |
| 2.6.x (seen on 2.6.15) | Sorting recipes by cooking frequency (`sort_order=favorite`) → HTTP 500 (`Invalid sort key`) |

Keep `TandoorServerVersionCompatibility` in sync: versions with a known bug are
`MIXED_COMPATIBILITY`.

Bugs kitshn works around client-side don't belong here. Test the app's actual flow
instead, e.g. Tandoor 2.7.10+ fails to create meal plans with server-side
`addshopping`, so kitshn adds the entries itself (`createMealPlanWithShopping`).

## Running locally

```sh
e2e/taste/up.sh            # Tandoor "latest"; or any image tag, e.g. `up.sh 2.6.15`
./gradlew :shared:taste
docker compose -f e2e/taste/docker-compose.yml down -v
```

`up.sh` starts Postgres (on tmpfs) + Tandoor on <http://localhost:8090>, waits
for it and creates the user `taste` / `taste` with two spaces. The first boot of a
version takes a few minutes because Tandoor runs all migrations. Use `TASTE_PORT`
to change the port and `TASTE_URL` to point the tests at another server.

The suite creates data with unique names and cleans up after itself, so it can be
re-run against the same server.

## CI

`.github/workflows/taste.yml` ("Taste · Tandoor compatibility") runs the suite

- **nightly** against 2.5.1 (oldest release without known shopping bugs), the
  newest patch of each recent minor, `latest` and `develop` (the latter may fail
  without failing the run). A failure opens (or comments on) an issue labelled `taste`;
- on **pull requests** touching the API client, these tests or this directory;
- **manually** for a single image tag via *Run workflow*.

Each run's summary lists failing tests with the first line of their error, plus
tests skipped because of known Tandoor bugs.

## When a new Tandoor version comes out

1. Run the workflow manually with the new tag (or wait for the nightly run). A new
   minor release makes `serverVersionIsInCompatibilityList` fail until it's in the list.
2. Green → add the version to `TandoorServerVersionCompatibility` as `FULL_COMPATIBILITY`.
3. Red → the summary shows what changed. Fix the model/route if kitshn can adapt;
   if it's a Tandoor bug, wrap the test in `knownTandoorBug(...)`, add it to the table
   above and mark the version `MIXED_COMPATIBILITY`.
4. When kitshn starts using a new endpoint or field, add a test for it here.
