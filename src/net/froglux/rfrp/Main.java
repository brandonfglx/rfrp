package net.froglux.rfrp;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Callable;

import dev.tamboui.picocli.TuiMixin;
import dev.tamboui.tui.TuiConfig;
import net.froglux.rfrp.backend.RfrpService;
import net.froglux.rfrp.backend.SettingsFile;
import net.froglux.rfrp.backend.SettingsStore;
import net.froglux.rfrp.frontend.RfrpApp;

@Command(name = "rfrp", version = "rfrp 1.0.0", mixinStandardHelpOptions = true, subcommands = { Main.InitCommand.class, Main.ConfigCommand.class }, description = "A Java CLI to Aid in the Rapid-Fire Research Process")
public class Main implements Runnable {

	@Mixin
	public TuiMixin tui;

	@Parameters(index = "0", arity = "0..1", paramLabel = "PATH", description = "Source to open (opens last opened if empty)")
	public Path path;

	public static void main(String[] args) {
		CommandLine cmd = new CommandLine(new Main());
		cmd.setExecutionExceptionHandler((ex, _, _) -> {
			Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
			String msg = cause.getMessage() == null ? cause.toString() : cause.getMessage();
			System.err.println("rfrp: " + msg);
			return 1;
		});
		System.exit(cmd.execute(args));
	}

	@Override
	public void run() {
		try {
			launch(path, tui.toConfig());
		} catch (RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new IllegalStateException(e.getMessage(), e);
		}
	}

	public static void requireIdentity(SettingsFile settings) {
		if (settings.user().name() == null || settings.user().name().isBlank() || settings.user().email() == null || settings.user().email().isBlank()) {
			throw new IllegalStateException("rfrp username and email are not set. Set them using rfrp config!");
		}
	}

	public static void launch(Path req, TuiConfig config) throws Exception {
		SettingsStore store = new SettingsStore();
		SettingsFile settings = store.load();
		requireIdentity(settings);

		Path source = req;
		if (source == null) {
			if (settings.lastOpenedSource() == null || settings.lastOpenedSource().isBlank()) {
				throw new IllegalStateException("No source given and none opened yet. Create one with `rfrp init [PATH]` or pass a source path: `rfrp [PATH]`!");
			}

			source = Path.of(settings.lastOpenedSource());
		}
		source = source.toAbsolutePath().normalize();
		
		RfrpService service = RfrpService.open(source, Clock.systemDefaultZone());
		settings = settings.withLastOpenedSource(source.toString());
		store.save(settings);

		new RfrpApp(service, store, settings, config).run();
	}

	@Command(name = "init", mixinStandardHelpOptions = true, description = "Create a new rfrp source at PATH (default: current directory)")
	public static class InitCommand implements Callable<Integer> {
		@Parameters(index = "0", arity = "0..1", paramLabel = "PATH")
		public Path path = Path.of(".");

		@Override
		public Integer call() throws Exception {
			SettingsStore store = new SettingsStore();
			SettingsFile settings = store.load();
			requireIdentity(settings);

			Path root = path.toAbsolutePath().normalize();
			RfrpService.init(root, settings.user(), Clock.systemDefaultZone());
			settings = settings.withLastOpenedSource(root.toString());
			
			store.save(settings);
			System.out.println("Initialized rfrp source at " + root);
			return 0;
		}
	}

	@Command(name = "config", mixinStandardHelpOptions = true, description = "User settings", subcommands = { ConfigCommand.SetCommand.class, ConfigCommand.ShowCommand.class })
	public static class ConfigCommand implements Runnable {
		@Override
		public void run() {
			System.out.println("Usage: rfrp config (set|show) ...");
		}

		@Command(name = "set", mixinStandardHelpOptions = true, description = "Set a value: rfrp config set (username | email) <value>")
		public static class SetCommand implements Callable<Integer> {
			@Parameters(index = "0", paramLabel = "KEY")
			public String key;

			@Parameters(index = "1", paramLabel = "VALUE")
			public String val;

			@Override
			public Integer call() throws Exception {
				SettingsStore store = new SettingsStore();
				SettingsFile settings = store.load();

				switch (key) {
					case "username", "name" -> settings = settings.withUser(settings.user().withName(val));
					case "email" -> settings = settings.withUser(settings.user().withEmail(val));
					default -> throw new IllegalArgumentException("key must be username|user|email");
				}

				store.save(settings);
				System.out.println(key + " set.");
				return 0;
			}
		}

		@Command(name = "show", mixinStandardHelpOptions = true, description = "Show user settings")
		public static class ShowCommand implements Runnable {
			@Override
			public void run() {
				try {
					SettingsStore store = new SettingsStore();
					SettingsFile settings = store.load();
					System.out.printf("%-20s:%s\n%-20s:%s\n%-20s:%s\n%-20s:%s\n",
						"username", blank(settings.user().name()),
						"email", blank(settings.user().email()),
						"lastOpenedSource", settings.lastOpenedSource() == null || settings.lastOpenedSource().isBlank() ? "[none]" : settings.lastOpenedSource(),
						"config file", store.file());
				} catch (Exception e) {
					throw new IllegalStateException(e.getMessage(), e);
				}
			}

			private static String blank(String val) {
				return val == null || val.isBlank() ? "[not set]" : val;
			}
		}
	}

}
