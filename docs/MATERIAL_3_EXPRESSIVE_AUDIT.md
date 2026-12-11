# Ryko Material 3 Expressive UI Audit

Audit target: `akiraa14200/Ani` (main snapshot `8c13785d5351b454a87e9a8260bf90c94499a4f8`).
Reference: `meticha/material-3-expressive-catalog` (Apache-2.0), especially its `MaterialExpressiveTheme`, expressive button shapes/toggle buttons, ButtonGroup, bottom app bar/FAB, and navigation rail examples.

## Audit findings

### Existing foundation
- Compose BOM is `2026.02.00`; Compose Material 3 is `1.5.0-alpha14`.
- The app already opts into `ExperimentalMaterial3ExpressiveApi` in Kotlin compilation.
- `RykoTheme` currently obtains the app's configured Material color scheme through Accompanist's Material Components theme adapter, but wraps it in the regular `MaterialTheme`. It already has expressive corner radii and `MotionScheme.expressive()`. This is the correct single Compose theme boundary to upgrade rather than adding a second theme per tab.
- The current theme must continue respecting Ryko's existing appearance/color preferences. Do not hardcode the catalog's dynamic light/dark palette over the user's selected theme.

### Screen inventory and migration surface

| Area | Current implementation | Audit / target |
|---|---|---|
| Home | Compose in `ryko/presentation/home/HomeController.kt` | Expressive large/medium top app bar, hero carousel, poster cards, tonal action groups, animated category selection, accessible icon buttons. Keep AniList catalogue/data logic. |
| Library | Compose shell in `ryko/presentation/library/LibraryContent.kt`, grid components in `library/components` | Expressive grid cards, selection states, filters/chips, empty/loading states and FAB/menu. Preserve sorting, categories, bulk actions and manga actions. |
| Recents | Legacy Conductor + RecyclerView in `eu/kanade/tachiyomi/ui/recents/RecentsController.kt` | Needs a separate migration/audit of adapter, item, swipe, history, download and toolbar interactions. Theme wrapper alone cannot convert RecyclerViews. |
| Browse | Legacy Conductor + RecyclerView and BottomSheetBehavior in `eu/kanade/tachiyomi/ui/source/BrowseController.kt` | Migrate source/catalogue lists, search, pinned sources, filter sheets and extension badges. Preserve extension discovery and source operations. |
| Profile | Compose in `ryko/presentation/profile/ProfileController.kt` | Apply shared expressive typography/shapes/motion; expressive stat cards, segmented profile sections, settings icon button, connected and guest states. AniList remains optional. |
| Manga details | Legacy Conductor + RecyclerView in `eu/kanade/tachiyomi/ui/manga/MangaDetailsController.kt` | Large migration surface: cover/header, metadata, chapter list, chapter selection, download/read actions, tracker, menus and sheets. Keep the Read button and existing chapter logic. |
| Reader | Native Android custom views in `eu/kanade/tachiyomi/ui/reader/` | Reader canvas/pages must remain focused and distraction-free; redesign overlays, controls, chapter sheet and settings, not manga page rendering. |
| Settings | Mixed Compose preference screens and legacy preference controllers | Standardize section headers, preference rows, switches, sliders, dialogs, dropdowns, and settings navigation. Preserve every preference and persistence path. |
| Shared navigation | `MainActivity.kt` + XML bottom navigation/menu and Conductor routers | Unify selected/unselected icon treatment, navigation indicators, badges, motion, insets and app bars. Do not replace tab IDs or break deep links/back stack. |
| Dialogs/sheets/menus | Mixed Material Components, Compose and custom views | Shared expressive shape/elevation/color/motion language; migrate component-by-component without breaking destructive confirmations or contextual actions. |

## Design decisions

1. One app-wide design system: a single `RykoTheme` with user-selected color scheme, expressive typography, shapes, and spring motion.
2. Color: retain the user's current Ryko theme selection and light/dark behavior. Dynamic color can be an optional preference later, not an unconditional override.
3. Shapes: use expressive but disciplined shape families: compact controls 12–16dp, content cards 20–28dp, hero/large containers 28–36dp; avoid giving every item a pill shape.
4. Motion: use Material expressive spring motion for selection, expansion, FAB, navigation indicator and container transitions. Respect reduced-motion/system animation settings where practical.
5. Components: use the catalog's Compose-native patterns as implementation references (expressive button shapes, toggle buttons, ButtonGroup, bottom app bar/FAB, navigation rail, progress indicators). Adapt them to Ryko's existing state/actions; do not copy the demo app shell or add its Hilt/Navigation 3 architecture.
6. Icons: use Material Symbols/Material Icons with consistent 24dp visual bounds, semantic content descriptions, selected/unselected states, and animated state transitions. Remove text glyph substitutes (for example star/arrow/reload characters) from interactive controls.
7. Accessibility: preserve 48dp touch targets, contrast, font scaling, TalkBack labels, keyboard/focus semantics, and edge-to-edge insets.

## Implementation order

- Phase 1 — Foundation: upgrade `RykoTheme` to `MaterialExpressiveTheme` while preserving the app color scheme; establish shared component tokens and audit notes. Verify build.
- Phase 2 — Compose tabs: Home, Library, Profile and Compose settings; standardize cards, buttons, chips, icons, loading/empty/error states.
- Phase 3 — Main navigation: bottom bar/rail, tab indicators, app bars, FAB and navigation transitions.
- Phase 4 — Legacy content: Recents, Browse, Manga details, extension screens and remaining RecyclerView/View-based surfaces.
- Phase 5 — Reader overlays and global dialogs/sheets; retain the manga canvas and reader performance.
- Phase 6 — Visual/functional regression: verify each tab, all key actions, dynamic text size, light/dark themes, edge-to-edge insets, landscape/tablet and build APK.

## Explicit non-goals
- Do not change AniList authentication/tracking, manga sources/extensions, database models, downloads, chapter progress, or reader behavior as part of visual-only refactors.
- Do not remove existing controls or features to make a screen easier to redesign.
- Do not claim the whole app is migrated until every listed legacy and Compose surface has been updated and verified.
