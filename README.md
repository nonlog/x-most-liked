# X Most Liked

LSPosed module for **X (`com.twitter.android`)** that sets the default post detail reply sorting to **Most Liked** (`Likes`) instead of `Relevance`, while preserving manual switching inside any post.

Built for the modern **New X** (Compose + Decompose/Essenty) Android client architecture (`12.x+`) with zero hardcoded obfuscated class names.

## Features

- **Zero Hardcoded Obfuscation**: Uses [DexKit](https://github.com/LuckyPray/DexKit) at runtime to dynamically locate:
  - The `TimelineRankingMode` enum (`Recency`, `Relevance`, `Likes`).
  - The Essenty `InstanceKeeper` registration for `"post_detail_reply_ranking_mode"` so the top reply-sort selector UI stays in sync with the actual sort order.
  - The initial `com.x.repositories.post` timeline & prefetch constructors so the very first network fetch uses `Likes`.
- **Fast Startup Cache**: Caches resolved symbols in `code_cache/x_most_liked_hooks.json` keyed by X APK size and timestamp—subsequent cold starts have near-zero overhead and re-index automatically when X updates.
- **Live Settings Toggle**: Includes a lightweight module settings screen (`xposedsharedprefs`) to switch the default between **Most Liked**, **Most Recent**, or **Disabled (Stock Relevance)** without rebooting.

## Requirements

- Android 8.0+ (`minSdk 26`, `arm64-v8a` / `armeabi-v7a`)
- LSPosed (`xposedminversion 93`, uncompressed native library loading via `LspModuleClassLoader`)
- Official X Android client (`com.twitter.android`)

## Usage

1. Install the release APK and enable **X Most Liked** in **LSPosed Manager**.
2. Ensure **X (`com.twitter.android`)** is checked in module scope.
3. Force-stop and relaunch X. Open any post to see replies sorted by **Most liked** by default.

## Building

```bash
./gradlew :app:assembleRelease
```

To sign a release build, set `X_MOST_LIKED_KEYSTORE_FILE`, `X_MOST_LIKED_KEYSTORE_PASSWORD`, `X_MOST_LIKED_KEY_ALIAS`, and `X_MOST_LIKED_KEY_PASSWORD`.

## License

MIT
