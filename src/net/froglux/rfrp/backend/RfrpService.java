package net.froglux.rfrp.backend;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import net.froglux.rfrp.backend.RfrpService.QueryParser.Context;
import net.froglux.rfrp.backend.RfrpService.QueryParser.Node;
import net.froglux.rfrp.backend.RfrpService.QueryParser.Score;
import net.froglux.rfrp.backend.TomlStore.SourceLayout;

public class RfrpService {
	public enum Sort {
		DUE, TITLE, PROJECT, RELEVANCE
	}

	public record GoalDraft(String title, String desc, Status status, User assignedTo, LocalDateTime dueDate, List<String> requiredGoalIds, List<String> tagIds, List<UrlRef> urlRefs, List<FileRef> fileRefs) {

	}

	public record GoalRow(GoalFile goal, int depth, String parentId, boolean cycle, String alsoUnder) {

	}

	private Clock clock;
	private Path root;
	private SourceLayout layout;

	public SourceFile source;
	public Map<String, ProjectFile> projects = new LinkedHashMap<>();
	public Map<String, String> slugs = new LinkedHashMap<>();
	public Map<String, GoalFile> goals = new LinkedHashMap<>();
	public Map<String, String> goalProjectId = new LinkedHashMap<>();
	public Map<String, String> goalSlugs = new LinkedHashMap<>();
	public Map<String, List<ActivityEntry>> activityByGoal = new LinkedHashMap<>();
	public Map<String, TagDefFile> tags = new LinkedHashMap<>();
	public Map<String, String> tagSlugs = new LinkedHashMap<>();
	public List<String> warnings = new ArrayList<>();
	
	private RfrpService(Path root, Clock clock) {
		this.root = root.toAbsolutePath().normalize();
		this.clock = clock;
		this.layout = new SourceLayout(this.root);
	}

	public Path root() {
		return root;
	}

	public OffsetDateTime now() {
		return OffsetDateTime.now(clock);
	}

	public static boolean isSource(Path root) {
		return root != null && Files.isRegularFile(root.toAbsolutePath().normalize().resolve("rfrp.toml"));
	}

	public static RfrpService init(Path root, User user, Clock clock) throws IOException {
		Path abs = root.toAbsolutePath().normalize();
		if (Files.isRegularFile(abs) && !Files.isDirectory(abs)) {
			throw new IllegalArgumentException(abs + " is a file, not a directory");
		}

		SourceLayout layout = new SourceLayout(abs);
		if (Files.isRegularFile(layout.marker())) {
			throw new IllegalArgumentException(abs + " is already an rfrp source");
		}

		Files.createDirectories(layout.tagsDir());
		Files.createDirectories(layout.projectsDir());

		String base = abs.getFileName() == null ? "rfrp" : abs.getFileName().toString();

		RfrpService service = new RfrpService(abs, clock);
		SourceFile source = new SourceFile()
			.withId(TomlStore.newId())
			.withName(base.isBlank() ? "rfrp" : base)
			.withCreatedBy(user)
			.withCreatedAt(service.now());
		
		TomlStore.write(layout.marker(), source);
		service.source = source;

		return service;
	}

	public static RfrpService open(Path root, Clock clock) throws IOException {
		Path abs = root.toAbsolutePath().normalize();
		SourceLayout layout = new SourceLayout(abs);
		if (!Files.isRegularFile(layout.marker())) {
			throw new IllegalArgumentException(abs + " is not an rfrp source (no rfrp.toml)");
		}

		RfrpService service = new RfrpService(abs, clock);
		service.source = TomlStore.read(layout.marker(), SourceFile.class);
		service.loadTags();
		service.loadProjects();

		return service;
	}

	private void loadTags() throws IOException {
		if (!Files.isDirectory(layout.tagsDir())) {
			return;
		}

		try (Stream<Path> files = Files.list(layout.tagsDir())) {
			for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".toml")).sorted().toList()) {
				try {
					TagDefFile tag = TomlStore.read(f, TagDefFile.class);
					if (tag.excludes() == null) {
						tag = tag.withExcludes(new ArrayList<>());
					}

					tags.put(tag.id(), tag);

					String fn = f.getFileName().toString();
					tagSlugs.put(tag.id(), fn.substring(0, fn.lastIndexOf(".")));
				} catch (Exception e) {
					warnings.add("Tag file " + f.getFileName() + ": " + e.getMessage());
				}
			}
		}
	}

	private void loadProjects() throws IOException {
		if (!Files.isDirectory(layout.projectsDir())) {
			return;
		}

		try (Stream<Path> dirs = Files.list(layout.projectsDir())) {
			for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
				String slug = dir.getFileName().toString();
				Path path = layout.projectFile(slug);
				if (!Files.isRegularFile(path)) {
					continue;
				}

				ProjectFile project;
				try {
					project = TomlStore.read(path, ProjectFile.class);
				} catch (Exception e) {
					warnings.add("Project " + slug + ": " + e.getMessage());
					continue;
				}

				project.normalize();
				projects.put(project.id(), project);
				slugs.put(project.id(), slug);
				loadGoals(project, slug);
			}
		}
	}

	private void loadGoals(ProjectFile project, String slug) throws IOException {
		Path goalsDir = layout.goalsDir(slug);
		if (!Files.isDirectory(goalsDir)) {
			return;
		}

		try (Stream<Path> dirs = Files.list(goalsDir)) {
			for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
				String goalSlug = dir.getFileName().toString();
				Path goalPath = layout.goalFile(slug, goalSlug);
				if (!Files.isRegularFile(goalPath)) {
					continue;
				}

				GoalFile goal;
				try {
					goal = TomlStore.read(goalPath, GoalFile.class);
				} catch (Exception e) {
					warnings.add("Goal " + slug + "/" + goalSlug + ": " + e.getMessage());
					continue;
				}

				goal.normalize();
				goals.put(goal.id(), goal);
				goalProjectId.put(goal.id(), project.id());
				goalSlugs.put(goal.id(), goalSlug);

				List<ActivityEntry> entries = new ArrayList<>();
				Path activityPath = layout.activityFile(slug, goalSlug);
				if (Files.isRegularFile(activityPath)) {
					try {
						ActivityFile af = TomlStore.read(activityPath, ActivityFile.class);
						if (af.activity() != null) {
							entries.addAll(af.activity());
						}
					} catch (Exception e) {
						warnings.add("Activity " + goalSlug + ": " + e.getMessage());
					}
				}

				activityByGoal.put(goal.id(), entries);
			}
		}
	}

	public String projectName(String id) {
		ProjectFile p = projects.get(id);
		return p == null ? "[unknown project]" : p.name();
	}

	public String goalTitle(String id) {
		GoalFile g = goals.get(id);
		return g == null ? "[unknown goal]" : g.title();
	}

	public String tagName(String id) {
		TagDefFile t = tags.get(id);
		return t == null ? "[unknown tag]" : t.name();
	}

	public List<String> tagNames(GoalFile goal) {
		List<String> out = new ArrayList<>();
		for (TagRef ref : goal.tags()) {
			out.add(tagName(ref.id()));
		}
		return out;
	}

	public boolean effectivelyArchived(GoalFile goal) {
		if (goal.isArchived()) {
			return true;
		}

		ProjectFile p = projects.get(goalProjectId.get(goal.id()));
		return p != null && p.isArchived();
	}

	public boolean isOverdue(GoalFile goal) {
		return goal.dueDate() != null && goal.dueDate().atOffset(OffsetDateTime.now(clock).getOffset()).isBefore(now());
	}

	public List<String> resolveTagIdsByName(List<String> names) {
		List<String> ids = new ArrayList<>();

		for (String raw : names) {
			if (raw == null || raw.isBlank()) {
				continue;
			}

			String wanted = raw.trim();
			String found = null;

			for (TagDefFile tag : tags.values()) {
				if (tag.name().equalsIgnoreCase(wanted)) {
					found = tag.id();
					break;
				}
			}

			if (found == null) {
				throw new IllegalArgumentException("Unknown tag: " + wanted);
			}

			if (!ids.contains(found)) {
				ids.add(found);
			}
		}

		return ids;
	}

	public List<String> resolveGoalIdsByTitle(List<String> titles) {
		List<String> ids = new ArrayList<>();

		for (String raw : titles) {
			if (raw == null || raw.isBlank()) {
				continue;
			}

			String wanted = raw.trim();
			List<GoalFile> matches = new ArrayList<>();

			for (GoalFile goal : goals.values()) {
				if (goal.title().equalsIgnoreCase(wanted)) {
					matches.add(goal);
				}
			}

			if (matches.isEmpty()) {
				throw new IllegalArgumentException("No goal with title: " + wanted);
			}

			if (matches.size() > 1) {
				throw new IllegalArgumentException("Multiple goals share the same title: " + wanted);
			}

			if (!ids.contains(matches.get(0).id())) {
				ids.add(matches.get(0).id());
			}
		}

		return ids;
	}

	// Project

	public ProjectFile createProject(String name, String desc, User user) throws IOException {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("Project name cannot be empty");
		}

		if (desc == null) {
			desc = "";
		}

		if (user == null) {
			user = new User();
		}

		ProjectFile project = new ProjectFile(Constants.FORMAT_VERSION, TomlStore.newId(), name.trim(), desc, now(), user, now(), user, null, null);

		String slug = TomlStore.uniqueSlug(TomlStore.slugify(project.name()), new HashSet<>(slugs.values()));
		TomlStore.write(layout.projectFile(slug), project);

		projects.put(project.id(), project);
		slugs.put(project.id(), slug);

		return project;
	}

	public void updateProject(String id, String name, String desc, User user) throws IOException {
		ProjectFile project = requireProject(id);
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("Project name cannot be empty");
		}

		if (user == null) {
			user = new User();
		}

		ProjectFile updated = touchProject(new ProjectFile(project.formatVersion(), project.id(), name.trim(), desc == null ? "" : desc, project.createdAt(), project.createdBy(), project.updatedAt(), project.updatedBy(), project.archivedAt(), project.archivedBy()), user);
		projects.put(id, updated);
		saveProject(updated);
	}

	public TagDefFile createTag(String name, List<String> excludeNames, User user) throws IOException {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("Tag name cannot be empty");
		}

		for (TagDefFile t : tags.values()) {
			if (t.name().equalsIgnoreCase(name.trim())) {
				throw new IllegalArgumentException("Tag already exists: " + name.trim());
			}
		}

		if (user == null) {
			user = new User();
		}

		TagDefFile tag = new TagDefFile(Constants.FORMAT_VERSION, TomlStore.newId(), name.trim(), resolveTagIdsByName(excludeNames == null ? List.of() : excludeNames), now(), user);
		String slug = TomlStore.uniqueSlug(TomlStore.slugify(tag.name()), new HashSet<>(tagSlugs.values()));
		
		TomlStore.write(layout.tagFile(slug), tag);
		tags.put(tag.id(), tag);
		tagSlugs.put(tag.id(), slug);
		
		return tag;
	}

	public GoalFile createGoal(String id, GoalDraft draft, User user) throws IOException {
		requireProject(id);
		if (draft.title() == null || draft.title().isBlank()) {
			throw new IllegalArgumentException("Goal title cannot be empty");
		}

		if (user == null) {
			user = new User();
		}

		List<String> tagIds = draft.tagIds() == null ? List.of() : draft.tagIds();
		validateTagIds(tagIds);

		List<String> required = dedupe(draft.requiredGoalIds());
		for (String rid : required) {
			if (!goals.containsKey(rid)) {
				throw new IllegalArgumentException("Required goal not found: " + rid);
			}
		}

		OffsetDateTime now = now();
		Status status = draft.status() == null ? Status.PENDING : draft.status();
		List<TagRef> tagRefs = new ArrayList<>();
		for (String tagId : tagIds) {
			tagRefs.add(new TagRef(tagId, now, user));
		}

		List<StatusHistoryEntry> history = new ArrayList<>();
		history.add(new StatusHistoryEntry(status, now, user));
		GoalFile goal = new GoalFile(Constants.FORMAT_VERSION, TomlStore.newId(), draft.title().trim(),
			draft.desc() == null ? "" : draft.desc(), status,
			draft.assignedTo() == null ? new User() : draft.assignedTo(), draft.dueDate(), required,
			now, user, now, user, null, null, tagRefs, history,
			draft.urlRefs() == null ? new ArrayList<>() : new ArrayList<>(draft.urlRefs()),
			draft.fileRefs() == null ? new ArrayList<>() : new ArrayList<>(draft.fileRefs()));
		
		Set<String> usedSlugs = new HashSet<>();
		for (Map.Entry<String, String> e : goalProjectId.entrySet()) {
			if (e.getValue().equals(id)) {
				usedSlugs.add(goalSlugs.get(e.getKey()));
			}
		}

		String slug = TomlStore.uniqueSlug(TomlStore.slugify(goal.title()), usedSlugs);
		goals.put(goal.id(), goal);
		goalProjectId.put(goal.id(), id);
		goalSlugs.put(goal.id(), slug);
		activityByGoal.put(goal.id(), new ArrayList<>());

		try {
			log(goal.id(), user, "CREATED", "", "", goal.title(), "");
			saveGoal(goal);
		} catch (IOException | RuntimeException e) {
			goals.remove(goal.id());
			goalProjectId.remove(goal.id());
			goalSlugs.remove(goal.id());
			activityByGoal.remove(goal.id());

			throw e;
		}

		return goal;
	}

	public void updateGoalFields(String goalId, String title, String desc, User assignedTo, LocalDateTime dueDate, List<String> requiredGoalIds, List<UrlRef> urlRefs, List<FileRef> fileRefs, User user) throws IOException {
		GoalFile goal = requireGoal(goalId);
		if (title == null || title.isBlank()) {
			throw new IllegalArgumentException("Goal title cannot be empty");
		}

		if (user == null) {
			user = new User();
		}

		List<String> required = dedupe(requiredGoalIds);
		required.remove(goalId);
		for (String rid : required) {
			if (!goals.containsKey(rid)) {
				throw new IllegalArgumentException("Required goal not found: " + rid);
			}
		}

		String newTitle = title.trim();
		String newDesc = desc == null ? "" : desc;
		User newAssignee = assignedTo == null ? new User() : assignedTo;

		if (!goal.title().equals(newTitle)) {
			log(goalId, user, "FIELD_CHANGED", "title", goal.title(), newTitle, "");
		}

		if (!Objects.equals(goal.desc(), newDesc)) {
			log(goalId, user, "FIELD_CHANGED", "description", goal.desc(), newDesc, "");
		}

		if (!Objects.equals(goal.assignedTo(), newAssignee)) {
			log(goalId, user, "FIELD_CHANGED", "assignedTo", String.valueOf(goal.assignedTo()), String.valueOf(newAssignee), "");
		}

		if (!Objects.equals(goal.dueDate(), dueDate)) {
			log(goalId, user, "FIELD_CHANGED", "due", goal.dueDate() == null ? "" : goal.dueDate().toString(), dueDate == null ? "" : dueDate.toString(), "");
		}

		if (!goal.requiredGoalIds().equals(required)) {
			log(goalId, user, "REQUIRED_CHANGED", "requiredGoalIds", titlesOf(goal.requiredGoalIds()), titlesOf(required), "");
		}

		List<UrlRef> mergedUrls = goal.urlRefs();
		if (urlRefs != null) {
			Map<String, UrlRef> oldByUrl = new HashMap<>();
			for (UrlRef u : goal.urlRefs()) {
				oldByUrl.put(u.url(), u);
			}

			mergedUrls = new ArrayList<>();
			for (UrlRef u : urlRefs) {
				UrlRef old = oldByUrl.get(u.url());
				mergedUrls.add(old != null ? old : new UrlRef(u.url(), u.label() == null ? "" : u.label(), now(), user));
			}

			Set<String> oldSet = new HashSet<>();
			for (UrlRef u : goal.urlRefs()) {
				oldSet.add(u.url());
			}

			Set<String> newSet = new HashSet<>();
			for (UrlRef u : mergedUrls) {
				newSet.add(u.url());
			}

			if (!oldSet.equals(newSet)) {
				log(goalId, user, "REFS_CHANGED", "urlRefs", String.join(",", oldSet), String.join(",", newSet), "");
			}
		}

		List<FileRef> mergedFiles = goal.fileRefs();
		if (fileRefs != null) {
			Map<String, FileRef> oldByPath = new HashMap<>();
			for (FileRef f : goal.fileRefs()) {
				oldByPath.put(f.path(), f);
			}

			mergedFiles = new ArrayList<>();
			for (FileRef f : fileRefs) {
				FileRef old = oldByPath.get(f.path());
				mergedFiles.add(old != null ? old : new FileRef(f.path(), f.label() == null ? "" : f.label(), now(), user));
			}

			Set<String> oldSet = new HashSet<>();
			for (FileRef f : goal.fileRefs()){
				oldSet.add(f.path());
			}

			Set<String> newSet = new HashSet<>();
			for (FileRef f : mergedFiles) {
				newSet.add(f.path());
			}

			if (!oldSet.equals(newSet)) {
				log(goalId, user, "REFS_CHANGED", "fileRefs", String.join(",", oldSet), String.join(",", newSet), "");
			}
		}

		GoalFile updated = touchGoal(new GoalFile(goal.formatVersion(), goal.id(), newTitle, newDesc, goal.status(), newAssignee, dueDate, required, goal.createdAt(), goal.createdBy(), goal.updatedAt(), goal.updatedBy(), goal.archivedAt(), goal.archivedBy(), goal.tags(), goal.statusHistory(), mergedUrls, mergedFiles), user);
		goals.put(goalId, updated);
		saveGoal(updated);
	}

	public void setStatus(String goalId, Status status, User user) throws IOException {
		GoalFile goal = requireGoal(goalId);
		if (status == null || goal.status() == status) {
			return;
		}

		if (user == null) {
			user = new User();
		}

		List<StatusHistoryEntry> history = new ArrayList<>();
		history.add(new StatusHistoryEntry(status, now(), user));

		GoalFile updated = touchGoal(goal.withHistory(history), user);
		goals.put(goalId, updated);
		log(goalId, user, "STATUS_CHANGED", "status", goal.status().name(), status.name(), "");
		saveGoal(updated);
	}

	public void setTags(String goalId, List<String> tagIds, User user) throws IOException {
		GoalFile goal = requireGoal(goalId);
		List<String> wanted = dedupe(tagIds);
		validateTagIds(wanted);

		if (sameOrder(goal, wanted)) {
			return;
		}

		if (user == null) {
			user = new User();
		}

		Map<String, TagRef> oldById = new HashMap<>();
		List<String> oldIds = new ArrayList<>();
		for (TagRef r : goal.tags()) {
			oldById.put(r.id(), r);
			oldIds.add(r.id());
		}

		List<TagRef> merged = new ArrayList<>();
		for (String id : wanted) {
			TagRef old = oldById.get(id);
			merged.add(old != null ? old : new TagRef(id, now(), user));
		}

		GoalFile updated = touchGoal(goal.withTags(merged), user);
		goals.put(goalId, updated);
		log(goalId, user, "TAGS_CHANGED", "tags", namesOf(oldIds), namesOf(wanted), "");
		saveGoal(updated);
	}

	public void setGoalArchived(String goalId, boolean archived, User user) throws IOException {
		GoalFile goal = requireGoal(goalId);
		if (user == null) {
			user = new User();
		}

		GoalFile updated = touchGoal(goal.withArchivedAt(archived ? now() : null).withArchivedBy(archived ? user : null), user);
		goals.put(goalId, updated);
		log(goalId, user, archived ? "ARCHIVED" : "RESTORED", "archived", "", "", "");
		saveGoal(updated);
	}

	public void deleteGoal(String goalId) throws IOException {
		requireGoal(goalId);

		String projectSlug = slugs.get(goalProjectId.get(goalId));
		String goalSlug = goalSlugs.get(goalId);

		goals.remove(goalId);
		goalProjectId.remove(goalId);
		goalSlugs.remove(goalId);
		activityByGoal.remove(goalId);

		for (GoalFile other : new ArrayList<>(goals.values())) {
			if (other.requiredGoalIds().contains(goalId)) {
				List<String> required = new ArrayList<>(other.requiredGoalIds());
				required.remove(goalId);

				GoalFile updated = other.withRequiredGoalIds(required);
				goals.put(other.id(), updated);

				try {
					saveGoal(updated);
				} catch (IOException e) {
					warnings.add("Failed to save goal " + other.id() + " after deleting: " + e.getMessage());
				}
			}
		}

		TomlStore.deleteTree(layout.goalDir(projectSlug, goalSlug));
	}

	public void deleteProject(String projectId) throws IOException {
		requireProject(projectId);

		String slug = slugs.get(projectId);
		List<String> goalIds = new ArrayList<>();
		for (Map.Entry<String, String> e : goalProjectId.entrySet()) {
			if (e.getValue().equals(projectId)) {
				goalIds.add(e.getKey());
			}
		}

		for (String gid : goalIds) {
			goals.remove(gid);
			goalProjectId.remove(gid);
			goalSlugs.remove(gid);
			activityByGoal.remove(gid);
		}

		projects.remove(projectId);
		slugs.remove(projectId);
		TomlStore.deleteTree(layout.projectsDir(slug));
	}

	private ProjectFile requireProject(String id) {
		ProjectFile project = projects.get(id);
		if (project == null) {
			throw new IllegalArgumentException("Unknown project: " + id);
		}
		return project;
	}

	private GoalFile requireGoal(String id) {
		GoalFile goal = goals.get(id);
		if (goal == null) {
			throw new IllegalArgumentException("Unknown goal: " + id);
		}
		return goal;
	}

	private void validateTagIds(List<String> tagIds) {
		Set<String> seen = new HashSet<>();
		for (String id : tagIds) {
			if (!tags.containsKey(id)) {
				throw new IllegalArgumentException("Unknown tag: " + tagName(id));
			}

			if (!seen.add(id)) {
				throw new IllegalArgumentException("Duplicate tag: " + tagName(id));
			}
		}

		List<String> ids = new ArrayList<>(seen);
		for (int i = 0; i < ids.size(); i++) {
			for (int j = i + 1; j < ids.size(); j++) {
				TagDefFile a = tags.get(ids.get(i));
				TagDefFile b = tags.get(ids.get(j));

				if ((a.excludes() != null && a.excludes().contains(b.id())) || (b.excludes() != null && b.excludes().contains(a.id()))) {
					throw new IllegalArgumentException("Tags are mutually exclusive: " + a.name() + " & " + b.name());
				}
			}
		}
	}

	private void saveProject(ProjectFile project) throws IOException {
		TomlStore.write(layout.projectFile(slugs.get(project.id())), project);
	}

	private void saveGoal(GoalFile goal) throws IOException {
		String slug = slugs.get(goalProjectId.get(goal.id()));
		String goalSlug = goalSlugs.get(goal.id());
		
		TomlStore.write(layout.goalFile(slug, goalSlug), goal);
		TomlStore.write(layout.activityFile(slug, goalSlug), new ActivityFile(activityByGoal.getOrDefault(goal.id(), List.of())));
	}

	/// Returns an updated GoalFile - does not modify the goal provided
	private GoalFile touchGoal(GoalFile goal, User user) {
		return goal.withUpdatedAt(now()).withUpdatedBy(user);
	}

	/// Returns an updated ProjectFile - does not modify the project provided
	private ProjectFile touchProject(ProjectFile project, User user) {
		return project.withUpdatedAt(now()).withUpdatedBy(user);
	}

	private void log(String id, User user, String type, String field, String oldVal, String newVal, String desc) {
		if (field == null) {
			field = "";
		}

		if (oldVal == null) {
			oldVal = "";
		}

		if (newVal == null) {
			newVal = "";
		}

		if (desc == null) {
			desc = "";
		}
		
		ActivityEntry entry = new ActivityEntry(now(), user, type, field, oldVal, newVal, desc);
		activityByGoal.computeIfAbsent(id, x -> new ArrayList<>()).add(entry);
	}

	// Utils

	private static List<String> dedupe(List<String> list) {
		if (list == null) {
			return new ArrayList<>();
		}

		return new ArrayList<>(new LinkedHashSet<>(list));
	}

	private static boolean sameOrder(GoalFile goal, List<String> wanted) {
		if (goal.tags().size() != wanted.size()) {
			return false;
		}

		for (int i = 0; i < wanted.size(); i++) {
			if (!goal.tags().get(i).id().equals(wanted.get(i))) {
				return false;
			}
		}

		return true;
	}

	private String namesOf(Collection<String> tagIds) {
		List<String> names = new ArrayList<>();
		for (String id : tagIds) {
			names.add(tagName(id));
		}
		return String.join(",", names);
	}

	private String titlesOf(List<String> goalIds) {
		List<String> titles = new ArrayList<>();
		for (String id : goalIds) {
			titles.add(goalTitle(id));
		}
		return String.join(",", titles);
	}

	// Query logic

	public record GoalQuery(String text, Sort sort, boolean includeArchived) {

	}

	class QueryParser {
		record Context(GoalFile goal, ProjectFile project, Set<String> tagNames, boolean effectivelyArchived) {

		}

		static final class Score {
			public int val;
		}

		interface Node {
			boolean test(Context context, Score score);
		}

		enum Kind {
			WORD,
			LPAREN,
			RPAREN
		}

		record Token(String text, Kind kind) {

		}

		private final List<Token> tokens;
		private int pos;
		private boolean sawArchived;

		public QueryParser(String text) {
			this.tokens = tokenize(text);
		}

		public Node parse() {
			if (tokens.isEmpty()) {
				return (context, score) -> true;
			}

			Node node = parseOr();
			if (pos != tokens.size()) {
				throw new IllegalArgumentException("Unexpected token: " + tokens.get(pos).text());
			}

			return node;
		}

		public Node bare(String text) {
			return atom(text);
		}

		private Node parseOr() {
			Node left = parseAnd();
			while (isWord("or")) {
				pos++;

				Node right = parseAnd();
				Node l = left;

				left = (context, score) -> {
					QueryParser.Score s1 = new QueryParser.Score();
					QueryParser.Score s2 = new QueryParser.Score();

					boolean a = l.test(context, s1);
					boolean b = right.test(context, s2);

					if (a) {
						score.val += s1.val;
					}

					if (b) {
						score.val += s2.val;
					}

					return a || b;
				};
			}

			return left;
		}

		private Node parseAnd() {
			Node left = parseUnary();
			while (pos < tokens.size() && tokens.get(pos).kind() != Kind.RPAREN && !isWord("or")) {
				if (isWord("and")) {
					pos++;
				}

				Node right = parseUnary();
				Node l = left;
				left = (context, score) -> l.test(context, score) & right.test(context, score);
			}

			return left;
		}

		private Node parseUnary() {
			if (isWord("not")) {
				pos++;
				Node inner = parseUnary();
				return (context, score) -> !inner.test(context, new Score());
			}

			return parseAtom();
		}

		private Node parseAtom() {
			if (pos >= tokens.size()) {
				throw new IllegalArgumentException("Unexpected end of search");
			}

			Token token = tokens.get(pos);
			if (token.kind() == Kind.LPAREN) {
				pos++;

				Node n = parseOr();
				if (pos >= tokens.size() || tokens.get(pos).kind() != Kind.RPAREN) {
					throw new IllegalArgumentException("Missing ) in search");
				}

				pos++;
				return n;
			}

			if (token.kind() != Kind.WORD) {
				throw new IllegalArgumentException("Unexpected ) in search");
			}

			pos++;
			return atom(token.text());
		}

		private boolean isWord(String word) {
			return pos < tokens.size() && tokens.get(pos).kind == Kind.WORD && tokens.get(pos).text().equalsIgnoreCase(word);
		}

		private Node atom(String word) {
			String field = null;
			String val = word;
			int colon = word.indexOf(":");

			if (colon > 0) {
				String prefix = word.substring(0, colon).toLowerCase();
				Set<String> fields = Set.of("title", "desc", "description", "tag", "tags", "status", "project", "assignee", "assigned", "archived", "due");
				if (fields.contains(prefix)) {
					field = prefix;
					val = word.substring(colon + 1);
				}
			}

			String f = field;
			String needle = val.toLowerCase();

			if (f != null && f.equals("archived")) {
				sawArchived = true;
			}

			return (context, score) -> {
				GoalFile goal = context.goal();

				boolean titleHit = goal.title().toLowerCase().contains(needle);
				boolean tagHit = context.tagNames().contains(needle);
				if (!tagHit) {
					for (String n : context.tagNames()) {
						if (n.contains(needle)) {
							tagHit = true;
							break;
						}
					}
				}

				boolean descHit = goal.desc().toLowerCase().contains(needle);
				boolean hit;
				if (f == null) {
					hit = titleHit || tagHit || descHit;
					if (hit) {
						score.val += titleHit ? 3 : tagHit ? 2 : 1;
					}
					return hit;
				}

				hit = switch (f) {
					case "title" -> titleHit;
					case "desc", "description" -> descHit;
					case "tag", "tags" -> tagHit;
					case "status" -> {
						String want = needle.replace(" ", "").replace("-", "");
						yield goal.status().name().toLowerCase().equals(want) || (want.equals("inprogress") && goal.status() == Status.DOING);
					}
					case "project" -> context.project() != null && context.project().name().toLowerCase().contains(needle);
					case "assignee", "assigned" -> goal.assignedTo() != null && goal.assignedTo().name() != null && goal.assignedTo().name().toLowerCase().contains(needle);
					case "archived" -> needle.equals("any") ? true : (needle.equals("true") ? context.effectivelyArchived() : !context.effectivelyArchived());
					case "due" -> dueHit(context, needle);
					default -> false;
				};

				if (hit) {
					if (f.equals("title")) {
						score.val += 3;
					} else if (f.equals("tag") || f.equals("tags")) {
						score.val += 2;
					} else if (f.equals("desc") || f.equals("description")) {
						score.val++;
					}
				}

				return hit;
			};
		}

		private boolean dueHit(Context context, String needle) {
			GoalFile goal = context.goal();

			return switch (needle) {
				case "none" -> goal.dueDate() == null;
				case "overdue" -> goal.dueDate() != null && goal.dueDate().atOffset(OffsetDateTime.now(clock).getOffset()).isBefore(now());
				case "today" -> goal.dueDate() != null && goal.dueDate().toLocalDate().equals(LocalDate.now(clock));
				case "week" -> goal.dueDate() != null && !goal.dueDate().atOffset(OffsetDateTime.now(clock).getOffset()).isBefore(now()) && !goal.dueDate().isAfter(LocalDateTime.now(clock).plusDays(7));
				default -> goal.dueDate() != null && goal.dueDate().toString().contains(needle);
			};
		}

		private static List<Token> tokenize(String text) {
			List<Token> out = new ArrayList<>();
			int i = 0;
			int n = text.length();

			while (i < n) {
				char c = text.charAt(i);
				if (Character.isWhitespace(c)) {
					i++;
					continue;
				}
				
				if (c == '(') {
					out.add(new Token("(", Kind.LPAREN));
					i++;
					continue;
				}

				if (c == ')') {
					out.add(new Token(")", Kind.RPAREN));
					i++;
					continue;
				}

				StringBuilder builder = new StringBuilder();
				while (i < n) {
					char ch = text.charAt(i);
					if (Character.isWhitespace(ch) || ch == '(' || ch == ')') {
						break;
					}

					if (ch == '"') {
						i++;
						while (i < n && text.charAt(i) != '"') {
							builder.append(text.charAt(i++));
						}

						if (i < n) {
							i++;
						}
						continue;
					}

					builder.append(ch);
					i++;
				}

				out.add(new Token(builder.toString(), Kind.WORD));
			}

			return out;
		}

		// Spanning order

		public List<GoalRow> spanningRows(String id, Sort sort, boolean includeArchived) {
			Map<String, GoalFile> inProject = new LinkedHashMap<>();
			for (GoalFile goal : goals.values()) {
				if (id.equals(goalProjectId.get(goal.id()))) {
					inProject.put(goal.id(), goal);
				}
			}

			Map<String, List<String>> children = new HashMap<>();
			Map<String, Integer> parentCount = new HashMap<>();
			for (GoalFile goal : inProject.values()) {
				List<String> kids = new ArrayList<>();
				for (String rid : goal.requiredGoalIds()) {
					if (inProject.containsKey(rid) && !kids.contains(rid)) {
						kids.add(rid);
					}
				}

				children.put(goal.id(), kids);
				for (String kid : kids) {
					parentCount.merge(kid, 1, Integer::sum);
				}
			}

			Map<String, Integer> subtree = new HashMap<>();
			for (String pid : inProject.keySet()) {
				subtreeSize(pid, children, subtree, new HashSet<>());
			}

			Comparator<GoalFile> siblingCmp = (a, b) -> {
				int c = Integer.compare(subtree.getOrDefault(b.id(), 0), subtree.getOrDefault(a.id(), 0));
				if (c != 0) {
					return c;
				}

				int d = 0;
				if (a.dueDate() == null && b.dueDate() != null) {
					d = 1;
				} else if (a.dueDate() != null && b.dueDate() == null) {
					d = -1;
				} else if (a.dueDate() != null && b.dueDate() != null) {
					d = b.dueDate().compareTo(a.dueDate());
				}
				if (d != 0) {
					return d;
				}

				return a.title().toLowerCase().compareTo(b.title().toLowerCase());
			};

			for (List<String> kids : children.values()) {
				kids.sort((x, y) -> siblingCmp.compare(inProject.get(x), inProject.get(y)));
			}

			List<GoalFile> roots = new ArrayList<>();
			for (GoalFile goal : inProject.values()) {
				if (parentCount.getOrDefault(goal.id(), 0) == 0) {
					roots.add(goal);
				}
			}
			roots.sort(siblingCmp);

			List<GoalRow> rows = new ArrayList<>();
			Set<String> visited = new HashSet<>();
			Map<String, String> alsoUnder = new HashMap<>();
			Map<String, Integer> rowIndex = new HashMap<>();
			for (GoalFile rootGoal : roots) {
				visit(rootGoal.id(), null, 0, false, inProject, children, rows, visited, alsoUnder, rowIndex);
			}

			List<GoalFile> remaining = new ArrayList<>();
			for (GoalFile goal : inProject.values()) {
				if (!visited.contains(goal.id())) {
					remaining.add(goal);
				}
			}

			remaining.sort(Comparator.comparing(g -> g.title().toLowerCase()));
			for (GoalFile goal : remaining) {
				if (!visited.contains(goal.id())) {
					visit(goal.id(), null, 0, true, inProject, children, rows, visited, alsoUnder, rowIndex);
				}
			}

			if (!includeArchived) {
				rows.removeIf(r -> effectivelyArchived(r.goal()));
			}

			return rows;
		}

		private int subtreeSize(String id, Map<String, List<String>> children, Map<String, Integer> memo, Set<String> visiting) {
			Integer cached = memo.get(id);
			if (cached != null) {
				return cached;
			}

			if (!visiting.add(id)) {
				return 0;
			}

			int size = 0;
			for (String kid : children.getOrDefault(id, List.of())) {
				size += 1 + subtreeSize(kid, children, memo, visiting);
			}

			visiting.remove(id);
			memo.put(id, size);
			return size;
		}

		private void visit(String id, String parentId, int depth, boolean cycle, Map<String, GoalFile> inProject, Map<String, List<String>> children, List<GoalRow> rows, Set<String> visited, Map<String, String> alsoUnder, Map<String, Integer> rowIndex) {
			if (visited.contains(id)) {
				if (parentId != null) {
					alsoUnder.putIfAbsent(id, goalTitle(parentId));
					Integer index = rowIndex.get(id);
					if (index != null) {
						GoalRow old = rows.get(index);
						rows.set(index, new GoalRow(old.goal(), old.depth(), old.parentId(), old.cycle(), alsoUnder.get(id)));
					}
				}

				return;
			}

			visited.add(id);
			GoalFile goal = inProject.get(id);
			rowIndex.put(id, rows.size());
			rows.add(new GoalRow(goal, depth, parentId, cycle, null));
			for (String kid : children.getOrDefault(id, List.of())) {
				visit(kid, id, depth + 1, false, inProject, children, rows, visited, alsoUnder, rowIndex);
			}
		}
	}

	public List<GoalFile> query(GoalQuery query) {
		QueryParser parser = new QueryParser(query.text() == null ? "" : query.text());
		Node root;

		try {
			root = parser.parse();
		} catch (RuntimeException e) {
			root = parser.bare(query.text() == null ? "" : query.text().trim());
			parser.sawArchived = false;
		}

		boolean includeArchived = query.includeArchived() || parser.sawArchived;
		Map<GoalFile, Integer> scores = new HashMap<>();
		List<GoalFile> out = new ArrayList<>();
		for (GoalFile goal : goals.values()) {
			Context context = contextOf(goal);

			if (!includeArchived && context.effectivelyArchived()) {
				continue;
			}

			Score score = new Score();
			if (root.test(context, score)) {
				out.add(goal);
				scores.put(goal, score.val);
			}
		}

		out.sort(comparator(query.sort(), scores, query.text()));
		return out;
	}

	private Context contextOf(GoalFile goal) {
		ProjectFile project = projects.get(goalProjectId.get(goal.id()));
		Set<String> names = new HashSet<>();

		for (String n : tagNames(goal)) {
			names.add(n == null ? "" : n.toLowerCase());
		}

		return new Context(goal, project, names, effectivelyArchived(goal));
	}

	private Comparator<GoalFile> comparator(Sort sort, Map<GoalFile, Integer> scores, String text) {
		Sort eff = sort == null ? Sort.DUE : sort;
		if (eff == Sort.RELEVANCE && (text == null || text.isBlank())) {
			eff = Sort.DUE;
		}

		if (eff == Sort.RELEVANCE) {
			return Comparator.<GoalFile>comparingInt(g -> -scores.getOrDefault(g, 0)).thenComparing(dueComparator());
		}

		return switch (eff) {
			case DUE -> dueComparator();
			case TITLE -> Comparator.comparing((GoalFile g) -> g.title() == null ? "" : g.title().toLowerCase());
			case PROJECT -> Comparator.comparing((GoalFile g) -> projectName(goalProjectId.get(g.id())).toLowerCase()).thenComparing(g -> g.title() == null ? "" : g.title().toLowerCase());
			case RELEVANCE -> dueComparator();
		};
	}

	private Comparator<GoalFile> dueComparator() {
		return Comparator.comparing((GoalFile g) -> g.dueDate(), Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(g -> g.title() == null ? "" : g.title().toLowerCase());
	}

	public List<GoalRow> spanningRows(String id, Sort sort, boolean includeArchived) {
		return new QueryParser("").spanningRows(id, sort, includeArchived);
	}
}
