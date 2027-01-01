## Experimental
- Changed: Download ETA tracking, confidence checks and completion learning use one Rust session engine.
- Improved: Progress tracking avoids allocating boxed speed values for repeated notifications.
- Fixed: Extreme estimated finish times no longer overflow the saved deadline.

## Stable
- Improved: Download time estimates and progress learning use one consistent Rust session engine.
- Improved: Notification progress and timers are processed with bounded native parsing and frame scheduling.
- Fixed: Extreme progress values and estimated completion times no longer overflow.
- Improved: Display updates stop when the progress bar is not visible and resume when needed.
- Changed: Home and grouped settings use a neutral charcoal theme; personal progress bar colors are preserved.
- Improved: App update checks and verified APK downloads.
