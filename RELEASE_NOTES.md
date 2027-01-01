## Experimental
- Changed: Default progress overlays and the in-app preview use the same system accent colors.
- Improved: Progress track and active marker use matching readable colors in the preview and overlay.
- Changed: App controls and startup screens adapt to the system palette without changing personal progress colors.

## Stable
- Improved: Download time estimates and progress learning use one consistent Rust session engine.
- Improved: Notification progress and timers are processed with bounded native parsing and frame scheduling.
- Fixed: Extreme progress values and estimated completion times no longer overflow.
- Improved: Display updates stop when the progress bar is not visible and adapt their pace to thermal conditions.
- Changed: App controls, default progress overlays and previews adapt to system colors while preserving personal progress colors.
- Improved: App update checks and verified APK downloads.
