package net.froglux.rfrp.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

import org.tomlj.Toml;
import org.tomlj.TomlBindOptions;

public class TomlStore {
	public static final TomlBindOptions OPTIONS = TomlBindOptions.defaults().withUnknownKeysIgnored(true);

	public static <T> T read(Path path, Class<T> type) throws IOException {
		try {
			return Toml.parseAs(path, type, OPTIONS);
		} catch (RuntimeException e) {
			throw new IOException("Failed to parse " + path + ": " + e.getMessage(), e);
		}
	}

	public static void write(Path path, Object val) throws IOException {
		write(path, Toml.toToml(val, OPTIONS));
	}

	public static void write(Path path, String val) throws IOException {
		Path parent = path.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}

		Path tmp = path.resolveSibling(path.getFileName() + ".tmp-" + UUID.randomUUID());
		Files.writeString(tmp, val, StandardCharsets.UTF_8);

		try {
			Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static String newId() {
		return UUID.randomUUID().toString();
	}

	public static String slugify(String val) {
		String lower = val == null ? "" : val.toLowerCase().trim();
		StringBuilder str = new StringBuilder();

		boolean last = true;
		for (int i = 0; i < lower.length(); i++) {
			char c = lower.charAt(i);
			if (Character.isLetterOrDigit(c)) {
				str.append(c);
				last = false;
			} else if (!last) {
				str.append('-');
				last = true;
			}
		}

		while (!str.isEmpty() && str.charAt(str.length() -  1) == '-') {
			str.deleteCharAt(str.length() - 1);
		}

		return str.isEmpty() ? "untitled" : str.toString();
	}

	public static String uniqueSlug(String base, Collection<String> used) {
		String slug = base;

		int n = 2;
		while (used.contains(slug)) {
			slug = base + "-" + (n++);
		}

		return slug;
	}

	public static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) {
			return;
		}

		try (Stream<Path> walk = Files.walk(dir)) {
			for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		}
	}

	public record SourceLayout(Path root) {
		public Path marker() {
			return root.resolve("rfrp.toml");
		}

		public Path tagsDir() {
			return root.resolve("tags");
		}

		public Path tagFile(String slug) {
			return tagsDir().resolve(slug + ".toml");
		}

		public Path projectsDir() {
			return root.resolve("projects");
		}

		public Path projectsDir(String slug) {
			return projectsDir().resolve(slug);
		}

		public Path projectFile(String slug) {
			return projectsDir(slug).resolve("project.toml");
		}

		public Path goalsDir(String slug) {
			return projectsDir(slug).resolve("goals");
		}

		public Path goalDir(String projectSlug, String goalSlug) {
			return goalsDir(projectSlug).resolve(goalSlug);
		}

		public Path goalFile(String projectSlug, String goalSlug) {
			return goalDir(projectSlug, goalSlug).resolve("goal.toml");
		}

		public Path activityFile(String projectSlug, String goalSlug) {
			return goalDir(projectSlug, goalSlug).resolve("activity.toml");
		} 
	}
}
