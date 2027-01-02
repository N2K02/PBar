## Experimental
- Improved: Rust timer percentages use machine-width arithmetic for ordinary durations.
- Improved: Extreme timer durations retain exact overflow-safe progress calculation.
- Added: Boundary and generated regression coverage for timer progress and screen-off pacing.

## Stable
- Improved: Download time estimates and progress learning use one consistent Rust session engine.
- Improved: Notification progress and timers are processed with bounded native parsing and frame scheduling.
- Fixed: Extreme progress values and estimated completion times no longer overflow.
- Improved: Display updates stop when the progress bar is not visible and adapt their pace to thermal conditions.
- Changed: App controls, default progress overlays and previews adapt to system colors while preserving personal progress colors.
- Improved: App update checks, verified APK downloads and neutral update panels with system accents.
