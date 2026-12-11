# Ryko AniList + Yokai integration

This branch is the isolated integration workspace for combining the Ryko AniList/social application with the Yokai/Mihon reader engine.

## Upstream AniSync dependency

- Repository: https://github.com/Marco-9456/AniSync
- Pinned source revision: 848b67e1dcf01ecf17584df690ffef101c1abdb0
- License: GNU GPL-3.0 (retain the upstream LICENSE and copyright notices when distributing derived code).
- Checkout path: `vendor/AniSync`

The uploaded Ryko project contains an `anisync-social` Android library module that stages AniSync Kotlin, resources, assets, and GraphQL sources from this submodule. The submodule source was absent from the uploaded ZIP, so this pinned dependency restores the source expected by that module.

## Integration constraints

- Keep the Yokai/Mihon extension-facing namespace `eu.kanade.tachiyomi` intact.
- Keep the Ryko application ID `com.ryko.manga`.
- Reuse the existing Ryko AniList OAuth token/session; do not introduce a second user login.
- Do not replace the Yokai reader, extension, download, or tracking services with AniSync equivalents.
- Port the AniList catalogue, library, social feed, and profile features into the existing app in stages, then connect reader progress to the existing AniList account.

The build workflow currently validates the unchanged reader application and submodule checkout. The AniSync UI/module is not yet wired into the application in this commit.
