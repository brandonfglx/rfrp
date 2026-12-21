<div align="center">
	<h1>rfrp</h1>
	<picture>
		<img src="./resources/demo/demo.png" alt="rfrp demo">
	</picture>
	<h2>A Java CLI to Aid in the Rapid-Fire Research Process</h2>
</div>

> [!NOTE]
> `rfrp` is made using [`jpak`](https://github.com/brandonfglx/jpak), a non-standard package manager. See [Building From Source](#building-from-source) for more information.

## Quick Start
 1. Head to [Releases](https://github.com/brandonfglx/rfrp/releases/latest) and download the archive that corresponds with your operating system and CPU architecture.
 2. Extract the binary from the archive
 3. (macOS only): Remove the quarantine from the app: `xattr -d com.apple.quarantine wave.app`
 4. Add `rfrp` to your PATH
 4. Launch the application using your preferred terminal: `rfrp`

Hooray, you have started `rfrp`! Feel free to explore the program how ever you want.

## Building From Source
`rfrp` utilizes a non-standard project manager, [`jpak`](https://github.com/brandonfglx/jpak). You must first install `jpak` before attempting to build and package `rfrp`.

Once `jpak` is installed, do the following:
 1. Clone the repository using git
 2. Optional: Call `jpak build` to compile `.class` files or `jpak run` to compile and run `rfrp`
 3. Package `rfrp` by calling `jpak pak` (this builds a platform-specific application)
 4. Use your built package

## Features
 - 

## Technicals


## License
`rfrp` is licensed under [GNU General Public License Version 3](./LICENSE).
