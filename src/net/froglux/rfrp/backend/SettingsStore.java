package net.froglux.rfrp.backend;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class SettingsStore {
	public Path file() {
		return configDir().resolve("settings.toml");
	}

	public static Path configDir() {
		String override = System.getenv("RFRP_HOME");
		if (override != null && !override.isBlank()) {
			return Path.of(override);
		}

		Path home = Path.of(System.getProperty("user.home", "."));
		String os = System.getProperty("os.name", "").toLowerCase();
		if (os.contains("win")) {
			String appData = System.getenv("APPDATA");
			return appData != null && !appData.isBlank() ? Path.of(appData, "rfrp") : home.resolve("AppData/Roaming/rfrp");
		}

		if (os.contains("mac")) {
			return home.resolve("Library/Application Support/rfrp");
		}

		String xdg = System.getenv("XDG_CONFIG_HOME");
		Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : home.resolve(".config");

		return base.resolve("rfrp");
	}

	public SettingsFile load() throws IOException {
		Path file = file();
		if (!Files.isRegularFile(file)) {
			return new SettingsFile();
		}

		return TomlStore.read(file, SettingsFile.class);
	}

	public void save(SettingsFile settings) throws IOException {
		TomlStore.write(file(), settings);
	}
}
