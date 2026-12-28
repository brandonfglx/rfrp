# Release v1.0.4
What's new:
 - Fixed issues with dialogs not accepting arrow keys, mouse clicks, or mouse drags
 - Fixed some NullPointerExceptions that occur when navigating dialogs

# Release v1.0.3
What's new:
 - Fixed missing tamboui classes in binary executable

# Release v1.0.2
What's new:
 - Fixed `jpak pak` not using `reflect-config.json`

# Release v1.0.1
What's new:
 - Fix CI issues with reflection
 - Fix issue where an empty path is not accepted for `rfrp init`

# Release v1.0.0
What's new:
 - Source: A directory where rfrp is based upon - all files related to an "instance" of rfrp is stored inside the Source directory
 - Project: A directory where mutliple goals are placed in - an rfrp Source is the parent of multiple Project directories
 - Goal: A directory that is the smallest unit inside rfrp - holds metadata and references to describe tasks the user wants to complete
 - CLI / TUI: rfrp is a complete command line program written in Java - uses picocli for CLI and tamboui for TUI
 - Configuration: the user can configure the settings for rfrp which is saved where configs are usually saved in depending on the OS (Linux: .config | macOS: Application Support | Windows: %APPDATA%)
 - Dashboard View: A kanban-style view on goals (shows it as pending, doing, review, and done states)
 - Projects View: Shows a file system tree-like view or a navigable tree layout

Known issues:
 - `rfrp` may not launch on terminals without proper support or some features may not work as expected
	- Consider using a more featured terminal (like [`Ghostty`](https://ghostty.org) for macOS and Linux - Windows Terminal should work okay)
 - Tree view may not work as expected (since it relies on a whole lot of custom rendering code which may not be cross-compatible)