# Taste (Continuously Learned by [CommandCode][cmd])

[cmd]: https://commandcode.ai/

# architecture
- Keep shared business logic in KMP commonMain but use native UI per platform (Compose for Android, SwiftUI for iOS); do not use Compose Multiplatform to share UI across platforms. Confidence: 0.80

# ui
- Ensure button labels and UI text accurately reflect the current functionality, not stale labels from prior implementations. Confidence: 0.70
- Apply system bar padding (safe area) on all full-screen composables when using edge-to-edge display. Confidence: 0.70
- Ensure icons use appropriate tint colors that remain visible in both light and dark themes. Confidence: 0.70

# git
- Use `gh` CLI (`gh repo create`) to create and link GitHub repos instead of asking for a remote URL. Confidence: 0.65

# navigation
- For KMP projects with Compose on Android: Use Navigation 3 (`NavDisplay` + `SnapshotStateList` back stack) for routing instead of manual state + `AnimatedContent`. Confidence: 0.65
- For KMP projects with SwiftUI on iOS: Use `NavigationStack` + `NavigationPath` for routing instead of manual state switches. Confidence: 0.50

# communication
- When the user asks to run a specific command (e.g., git status), execute it directly and show the output concisely without adding extra analysis, commentary, or suggestions. Confidence: 0.75

# workflow
- For up-to-date info on Kotlin, SKIE, and Kotlin Multiplatform APIs, use the `kotlin-docs` MCP tool instead of relying on training data or trial-and-error compilation. Confidence: 0.60
