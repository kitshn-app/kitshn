### ✌️ kitshn 2.3.0

Happy New Year 🎆🥂🎉

This release features a smarter social media import, a handier recipe toolbar and a batch of recipe fixes.

---

#### ✨ New
- Social media import reworked: it reads the whole post, including the author's own comments on Instagram where the recipe often hides, supports TikTok (including short links), YouTube, Facebook, Threads and Pinterest, hands recipe websites over to the website import, and always lets you check and edit the prompt before the AI runs (#474)
- "Add to shopping list" and "Add to meal plan" now sit right in the recipe toolbar, while edit and delete moved to the menu (#488 — thanks to @Comprehensive-Jason)

#### 🐛 Fixed
- Share links to recipes from another space on your own server open again, e.g. recipes shared by family members with their own space (#463)
- Ingredient headers are shown as section titles in recipes (#492 — thanks to @Comprehensive-Jason)
- "Add to shopping" no longer offers ingredient headers, which used to end up as empty shopping list entries
- The ingredient overview no longer merges ingredients across section headers, and no longer repeats them below when a single step holds all ingredients
- Adding shopping items with a new food no longer hangs after foods were created offline
- Home screen sections no longer pick keywords from a previously used server
- Favorites show up in the Books tab when it's the only recipe book (#487, #489 — thanks to @afanov)
- Cooking mode text is no longer oversized, and headings scale with it (#421, #446 — thanks to @digitalesIch)
- More space between paragraphs in step instructions (#265)
- Server addresses with umlauts in the domain (e.g. küche.example) work without typing punycode (#497)
- The double-tap setting now says it only applies to the shopping list, not shopping mode (#506)
- The Swedish translation is now included in the app
- iOS: kitshn asks for local network access and checks the server again right after you allow it (#348)

#### 🔧 Under the hood
Security updates for fastlane and the website, unused strings and old translated changelogs removed.

#### 🌍 Translations
**Arabic** · 🇨🇳 · 🇩🇰 · 🇳🇱 · 🇪🇪 · 🇭🇺 · 🇵🇱 · 🇵🇹 · 🇧🇷 · 🇷🇺 · 🇪🇸 · 🇸🇪 · 🇺🇦 updated on [Weblate](https://hosted.weblate.org/projects/kitshn) — thanks to everyone who contributed translations! 🙏

---

<details><summary>Full commit list</summary>

```
- l10n(Spanish): translated using Weblate
- fix(recipe): open share links from another space on the same server (resolved #463)
- refactor(home): keep home page keyword ids in Room
- fix(sync): don't deadlock when pushing offline-created foods
- fix(recipes): respect headers when merging ingredients in the overview
- fix(shopping): don't offer ingredient headers in "Add to shopping"
- feat(recipes): put shopping and meal plan in the recipe toolbar (#488)
- fix(books): show Favorites when it is the only recipe book (#489)
- fix(recipe): show ingredient headers as section titles
- l10n(Spanish): translated using Weblate
- test(import): compare image URLs as a plain list so the test passes on iOS
- fix(settings): clarify that double-click to check only applies to the shopping list (#506)
- fix(ios): add local network usage description and recheck server after permission prompt (resolved #348)
- chore(fastlane): remove old changelogs over the 500 character limit (resolved #69)
- fix(recipes): increase paragraph spacing in step instructions (#265)
- fix(cook): address review - consts, 1:1 line height, trim comments
- fix(cook): bound auto-grow font size and scale markdown headings
- chore(l10n): remove unused strings
- l10n: keep kitshn and Tandoor untranslated in Tamil, Ukrainian and Slovenian
- l10n: keep the kitshn brand name untranslated
- l10n(Russian): remove too long Google Play short description
- chore(l10n): remove outdated translated changelogs
- l10n(Ukrainian): add Google Play full description
- l10n(Polish): add Google Play title and short description
- l10n(Dutch): add Google Play title and short description
- l10n(Estonian): add Google Play title
- l10n(Arabic): add Google Play store listing
- l10n(Hungarian): add Google Play store listing
- l10n(Danish): add Google Play title and short description
- l10n(Swedish): add Google Play store listing
- l10n(Chinese (Simplified Han script)): add Google Play store listing
- l10n(Polish): translated using Weblate
- l10n(Spanish): translated using Weblate
- l10n(Spanish): translated using Weblate
- l10n(Spanish): translated using Weblate
- l10n(Portuguese): translated using Weblate
- l10n(Russian): translated using Weblate
- l10n(Portuguese (Brazil)): translated using Weblate
- l10n(Russian): translated using Weblate
- l10n(Russian): translated using Weblate
- test(ios): only check the imported identity in the PKCS#12 tests
- fix(l10n): ship Swedish translation from shared module
- chore(fastlane): update fastlane and dependencies to fix security advisories
- chore(web): update dependencies to fix security advisories
- chore(github): remove redundant security link from issue chooser
- docs: add contribution guidelines and AI usage policy
- feat(import): rework social media import (resolved #474)
- fix(ci): compile iOS tests again and run them on macos-15
- fix(onboarding): support instance URLs with umlauts in the domain (resolved #497)
- test(taste): stop customFilter from flaking on fuzzy name matches
```

</details>

**Full Changelog**: https://github.com/kitshn-app/kitshn/compare/v2.2.0...v2.3.0
