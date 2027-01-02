## Experimental
- Improved: Lightweight Rust networking and manual-only updater replace the full download engine and obsolete auto-install code.
- Improved: Overlay drawing avoids a JNI transition on every frame.
- Improved: Timer progress and thermal pacing retain their existing behavior, with regression coverage.
- Improved: Rust notification parsing skips whitespace already examined after a failed percentage candidate.

## Stable
- Improved: Download time estimates and progress learning use one consistent Rust session engine.
- Improved: Notification progress and timers are processed with bounded native parsing and frame scheduling.
- Fixed: Extreme progress values and estimated completion times no longer overflow.
- Improved: Display updates stop when the progress bar is not visible and adapt their pace to thermal conditions.
- Changed: App controls, default progress overlays and previews adapt to system colors while preserving personal progress colors.
- Improved: App update checks, verified APK downloads and neutral update panels with system accents.
