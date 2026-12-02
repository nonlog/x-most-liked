# Changelog

## [0.1.0] - 2026-12-03

### Added
- Initial release of **X Most Liked** (`dev.nonlog.xmostliked`) for modern New X (`com.twitter.android` 12.x+).
- Runtime DexKit 2.0.2 resolution for `TimelineRankingMode` (`Recency` / `Relevance` / `Likes`), Essenty `InstanceKeeper` (`post_detail_reply_ranking_mode`), and `com.x.repositories.post` timeline/prefetch constructors.
- Persistent APK-fingerprinted hook target cache (`code_cache/x_most_liked_hooks.json`) for instant subsequent launches and automatic invalidation on X app updates.
- Lightweight module settings activity (`xposedsharedprefs`) supporting **Most Liked**, **Most Recent**, or **Stock Relevance** without sacrificing manual in-post switching.
- Uncompressed JNI packaging (`useLegacyPackaging = false`) for direct `LspModuleClassLoader` `libdexkit.so` loading on LSPosed.
