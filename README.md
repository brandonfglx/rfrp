<div align="center">
	<h1>rfrp</h1>
	<picture>
		<img src="./resources/demo/demo.png" alt="rfrp demo">
	</picture>
	<h2>A Java CLI to aid in the Rapid-Fire Research Process</h2>
</div>

> [!NOTE]
> `rfrp` is made using [`jpak`](https://github.com/brandonfglx/jpak), a non-standard package manager. See [Building From Source](#building-from-source) for more information. Also check out the [changelog](./CHANGELOG.md) for the latest updates and feature regressions.

## Quick Start
Requirements: A modern terminal (unsure if your terminal is modern? - try using [`ghostty`](https://ghostty.org/download) for macOS and Linux or Windows Terminal for Windows)

 1. Head to [Releases](https://github.com/brandonfglx/rfrp/releases/latest) and download the archive that corresponds with your operating system and CPU architecture.
 2. Extract the binary from the archive
 3. (macOS only): Remove the quarantine from the app: `xattr -d com.apple.quarantine wave.app`
 4. Add `rfrp` to your PATH
 4. Launch the application using your preferred terminal: `rfrp --help`

Hooray, you have started `rfrp`! Now you can create a Source directory using: `rfrp init example` and then: `rfrp example`.

## Building From Source
`rfrp` utilizes a non-standard project manager, [`jpak`](https://github.com/brandonfglx/jpak). You must first install `jpak` before attempting to build and package `rfrp`.

Once `jpak` is installed, do the following:
 1. Clone the repository using git
 2. Optional: Call `jpak build` to compile `.class` files or `jpak run` to compile and run `rfrp`
 3. Package `rfrp` by calling `jpak pak` (this builds a platform-specific application)
 4. Use your built package

## Features
 - Source: A directory where rfrp is based upon - all files related to an "instance" of rfrp is stored inside the Source directory
 - Project: A directory where mutliple goals are placed in - an rfrp Source is the parent of multiple Project directories
 - Goal: A directory that is the smallest unit inside rfrp - holds metadata and references to describe tasks the user wants to complete
 - CLI / TUI: rfrp is a complete command line program written in Java - uses picocli for CLI and tamboui for TUI
 - Configuration: the user can configure the settings for rfrp which is saved where configs are usually saved in depending on the OS (Linux: .config | macOS: Application Support | Windows: %APPDATA%)
 - Dashboard View: A kanban-style view on goals (shows it as pending, doing, review, and done states)
 - Projects View: Shows a file system tree-like view or a navigable tree layout

## Technicals
 - Backend:
	- `rfrp` relies on a singular file system structure to store all of the data related to projects and goals
	- Information is stored as `.toml` files, with each Project having a `project.toml` and each goal having an `activity.toml` to log activity and a `goal.toml` to store attributes
	- Settings are stored separately inside the user's config folder (depends on OS) in the form of a `settings.toml`
	- To parse TOML files, `rfrp` uses the `tomlj` dependency - crutial since TOML is used to store all information
	- Goals are directories instead of files because it is designed to store files directly or symlinks to files that are related to it, so `rfrp` can act like a complete project manager (like jpak) but beyond the scope of programming
	- The main interaction between the frontend and the backend happens through [`RfrpService`](./src/net/froglux/rfrp/backend/RfrpService.java). It contains most of the API between the two models
	- Users are not actual accounts (like one would expect), but rather just a simple username and email field stored inside [`User`](./src/net/froglux/rfrp/backend/User.java). `rfrp` is not designed to be hosted online, rather it is supposed to be a local project manager to help supplement your workflow. If you want to have some semblance of cross-device support, you could use [`git`](https://git-scm.com) to upload the Source directory to a remote git server and retrieve it from other devices.
	- History is stored inside a goal's `activity.toml` file. It logs all activity that occurs to a goal so that one can backtrack and find "blame" for whoever decided to change their goal
 - Frontend:
	- `rfrp` does not have a web view (or anything similar to it); rather it relies on the terminal for displaying text and managing keyboard and mouse input. As a result, some "older" terminals like macOS's built-in `Terminal.app` may not support `rfrp`'s feature set and thus may fail abruptly.
	- The CLI is made using [picocli](https://picocli.info) and the TUI is made using [tamboui](https://tamboui.dev) - all added using `jpak` as dependencies
	- The initial layer the user encounters is the CLI - manages basic features and the `config` command
	- Most of the application is interacted via the TUI - creating projects and goals, changing views, etc.
	- TUI is contained entirely inside [`RfrpApp.java`](./src/net/froglux/rfrp/frontend/RfrpApp.java). It contains all the logic regarding the interface including the "connective tissue" to interface with the [backend services](./src/net/froglux/rfrp/backend/).

## Challenges During Development
Some challenges that occurred during development in no particular order:
 - Getting started: the worst part of `rfrp` (or any project really) is getting started. I had a general idea on how to layout the UI and the general features, but I didn't really know what to do to get started until I began researching viable CLI and TUI frameworks to use.
 - UI: I do not have a lot of experience working with proper CLI/TUI frameworks in Java. I do have [experience](https://github.com/brandonfglx/bd) working with them in Rust [though](https://github.com/brandonfglx/jpak) so I eventually got the hang of things.
 - Backend: The backend became a much larger beast than I was initially anticipating, especially when it ballooned into 10+ files.
 - native-image: since `rfrp` is a native executable, it needs to be compiled to multiple OSes (otherwise you would be running a `.jar` but that is not fun!), so I had to make some changes to `jpak` to allow passing in arguments to `native-image` since `picocli` and `tamboui` relies on Java's Reflection and FFI to access some tooling.

## License
`rfrp` is licensed under [GNU General Public License Version 3](./LICENSE).
