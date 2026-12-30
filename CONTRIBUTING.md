# Contributing to kitshn

Thank you for your interest in contributing to kitshn! Bug reports, ideas, translations and code are
all very welcome.

Please read this document before you start. It is not very long and saves us all some time.

## Ways to contribute

- **Translations** happen on [Weblate](https://hosted.weblate.org/projects/kitshn/), not via pull
  requests.
- **Bugs and feature ideas** go into [GitHub issues](https://github.com/kitshn-app/kitshn/issues/new/choose).
  Please search for existing issues first.
- **Security issues** must not be reported publicly. See [SECURITY.md](SECURITY.md).
- **Code** via pull requests, see below.

kitshn is a client for [Tandoor Recipes](https://github.com/TandoorRecipes/recipes). Problems with the
Tandoor server itself belong in the Tandoor repository.

## Before you start coding

For anything bigger than a small fix, **please open an issue or comment on an existing one first**
and describe what you want to change. This is not mandatory, but it avoids the situation where you
spend a weekend on a pull request that doesn't fit the direction of the project.

Smaller, focused pull requests get reviewed faster. One pull request should do one thing; please
don't mix unrelated refactorings into a fix.

## Development setup

- JDK 21
- Android Studio or IntelliJ IDEA with the Kotlin Multiplatform plugin
- For iOS: a Mac with Xcode (`iosApp/iosApp.xcodeproj`)

Common commands (run from the repo root):

```bash
./gradlew :androidApp:assembleDebug   # Android debug APK
./gradlew :desktopApp:run             # run the desktop app
./gradlew :shared:jvmTest             # shared tests
```

The project structure and architecture are described in [AGENTS.md](AGENTS.md). It is written for
AI coding tools, but it is just as useful for humans.

## Code style and legacy code

kitshn grew over several years, and a lot of older code doesn't follow the style we want today
(for example API calls directly inside composables). The project is moving to a cleaner architecture
step by step. This means **existing code is not always a good example to copy**.

Please read the section "Code style: target architecture and legacy code" in
[AGENTS.md](AGENTS.md) before changing UI or data code. It describes the target architecture and
lists the legacy patterns that new code should not use. You don't have to clean up the code around
your change, but please don't add new code in the old style.

## Tests

Update or add tests in the same pull request as the code change. Before opening a pull request, run:

```bash
./gradlew :shared:jvmTest :shared:compileCommonMainKotlinMetadata :shared:compileMobileMainKotlinMetadata
```

If you change the Tandoor API client, please also look at the Taste compatibility tests in
[e2e/taste/README.md](e2e/taste/README.md).

## Commit messages

kitshn uses [Conventional Commits](https://www.conventionalcommits.org/):

```
feat(import): rework social media import (resolved #474)
fix(onboarding): support instance URLs with umlauts in the domain (resolved #497)
```

- Type: `feat`, `fix`, `refactor`, `test`, `docs`, `ci`, `chore`, ...
- Scope: the area of the app, e.g. `shopping`, `mealplan`, `import`
- If the commit fixes an issue, add `(resolved #N)` at the end of the title.
- If AI was used, add a trailer (see below).

## Pull requests

- Fill out the pull request template completely. Pull requests with an empty or deleted template
  may be closed without review.
- Add screenshots or a short video for UI changes, ideally in light and dark mode.
- Mention on which platforms you tested (Android, iOS, Desktop).
- During review, we may ask you questions about your code. Please answer them yourself.

## Use of AI

AI coding tools have gotten really good; that is undeniable. I was a long-time AI skeptic myself,
but I have to admit that nowadays AI tools code way better and faster than I do, and that is true
for many developers.

I think that LLMs are a big opportunity for FOSS projects to get better and grow faster than ever
before.

However, kitshn does not aim to be a *vibe-coded* project. AI tools *are* allowed in kitshn, but a
human should **always** be responsible for every contribution and AI usage must be transparent.

### Rules

1. **Disclose AI use.** If AI generated code in your pull request, say so in the pull request
   template and mark the commits with a trailer at the end of the commit message:

   ```
   Assisted-by: Claude Code (Claude Opus 5.5)
   ```

   `Co-authored-by:` trailers that AI tools add automatically are accepted as well.

2. **You must understand every line.** You have read, reviewed and understood all code in your pull
   request, and you can explain it during review. "The AI wrote it" is not an answer to a review
   question. If you cannot explain your changes, the pull request will be closed.

3. **A human owns every pull request.** Pull requests, issues and comments created by
   autonomous AI agents without human supervision are not allowed. This includes bot accounts that
   are operated by an agent. The person who opens the pull request is responsible for it. Letting
   your AI tool submit a pull request or issue that you asked for and reviewed is fine.

4. **Write communication yourself.** Issues, pull request descriptions, comments and review replies
   must be written by you. Imperfect English is completely fine, and so are translation tools like
   DeepL for text you wrote yourself. Please do not paste AI-generated texts.

5. **Keep it reviewable.** AI makes it easy to write a lot of code. Reviewing it is still slow.
   Large, AI-generated pull requests without a prior discussion in an issue will most likely be
   closed.

### What counts as AI use

Disclosure is required when AI generated **complete code blocks** (functions, classes, tests, ...) or
when an **agentic tool** wrote or changed files for you (Claude Code, Copilot agent mode, Cursor,
Codex, ...). Single-line autocompletion and using AI to ask questions or to understand code do not
need to be disclosed.

Honest disclosure never counts against you. A well-reviewed AI-assisted pull request is just as
welcome as a handwritten one.

### Images and translations

- **AI-generated images are not accepted.** This includes icons, illustrations, graphics and edited
  or generated screenshots. Screenshots must show the real app.
- **Machine translations** (e.g. DeepL or Weblate's suggestions) are fine on Weblate, but they must be
  reviewed by a human who speaks the language. If you can't review a suggestion yourself, mark it as
  "Needs editing" instead of approving it.

### Consequences

Pull requests or issues that break these rules may be closed without review. Repeated violations can
lead to a block from the repository.

## License

kitshn is licensed under the [GNU General Public License v3.0](LICENSE). By contributing, you agree
that your contribution is licensed under the same license, and you confirm that you have the right to
submit it.
