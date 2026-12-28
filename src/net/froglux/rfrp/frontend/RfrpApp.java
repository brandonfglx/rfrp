package net.froglux.rfrp.frontend;

import static dev.tamboui.toolkit.Toolkit.*;

import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.toolkit.Toolkit;
import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.elements.CanvasElement;
import dev.tamboui.toolkit.elements.Column;
import dev.tamboui.toolkit.elements.DialogElement;
import dev.tamboui.toolkit.elements.FormElement;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.toolkit.elements.Panel;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.TuiConfig;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.widgets.canvas.Context;
import dev.tamboui.widgets.canvas.shapes.Line;
import dev.tamboui.widgets.form.FieldType;
import dev.tamboui.widgets.form.FormState;
import dev.tamboui.widgets.form.Validators;
import dev.tamboui.widgets.input.TextInputState;
import net.froglux.rfrp.backend.ActivityEntry;
import net.froglux.rfrp.backend.FileRef;
import net.froglux.rfrp.backend.GoalFile;
import net.froglux.rfrp.backend.ProjectFile;
import net.froglux.rfrp.backend.RfrpService;
import net.froglux.rfrp.backend.SettingsFile;
import net.froglux.rfrp.backend.SettingsStore;
import net.froglux.rfrp.backend.Status;
import net.froglux.rfrp.backend.StatusHistoryEntry;
import net.froglux.rfrp.backend.UrlRef;
import net.froglux.rfrp.backend.User;
import net.froglux.rfrp.backend.RfrpService.GoalDraft;
import net.froglux.rfrp.backend.RfrpService.GoalQuery;
import net.froglux.rfrp.backend.RfrpService.GoalRow;
import net.froglux.rfrp.backend.RfrpService.Sort;

public class RfrpApp extends ToolkitApp {
	private enum Overlay {
		NONE, DETAIL, GOAL_EDITOR, PROJECT_EDITOR, TAG_EDITOR, PROFILE, HELP, CONFIRM_DELETE
	}

	private final RfrpService service;
	private final SettingsStore store;
	private SettingsFile settings;
	private final TuiConfig config;

	private int tab;
	private String status = "";
	private Sort sort = Sort.DUE;
	private boolean showArchived;

	private final TextInputState dashSearch = new TextInputState();
	private final TextInputState projSearch = new TextInputState();
	private final int[] kanSel = new int[Status.values().length];

	private String selectedProjectId = "";
	private boolean treeMode;
	private int chartSel;
	private int treeSel;
	private CanvasElement treeCanvas;
	private final Map<String, double[]> treePos = new HashMap<>();
	private final Map<String, double[]> treeOffsets = new HashMap<>();

	private Overlay overlay = Overlay.NONE;
	private GoalFile detailGoal;
	private GoalFile editingGoal;
	private String editorProjectId;
	private FormState editorForm;
	private FormState projectForm;
	private FormState tagForm;
	private FormState profileForm;
	private List<String> editorProjectIds = List.of();
	private String pendingDeleteGoalId;
	private String pendingDeleteProjectId;

	public RfrpApp(RfrpService service, SettingsStore store, SettingsFile settings, TuiConfig config) {
		this.service = service;
		this.store = store;
		this.settings = settings;
		this.config = config;
		this.tab = "projects".equals(settings.lastTab()) ? 1 : 0;

		try {
			this.sort = Sort.valueOf(settings.dashboardSort() == null ? "DUE" : settings.dashboardSort());
		} catch (IllegalArgumentException _) {}

		if (this.sort == Sort.RELEVANCE) {
			this.sort = Sort.DUE;
		}

		this.showArchived = Boolean.TRUE.equals(settings.showArchived());
		this.selectedProjectId = settings.selectedProjectId() == null ? "" : settings.selectedProjectId();
		this.treeMode = "tree".equals(settings.projectsView());

		if (!service.warnings.isEmpty()) {
			this.status = "Warnings: " + String.join(" | ", service.warnings);
		}

		ensureProject();
	}

	@Override
	protected TuiConfig configure() {
		TuiConfig base = config != null ? config : TuiConfig.defaults();
		return base.toBuilder()
			.mouseCapture(true)
			.mouseMotion(true)
			.bracketedPaste(true)
			.build();
	}

	@Override
	protected void onStart() {
		setWindowTitle("rfrp - " + service.source.name());
		focusTabTarget();

		if (runner() != null) {
			runner().eventRouter().addGlobalHandler(event -> {
				if (event instanceof KeyEvent keyEvent && keyEvent.code() == KeyCode.ESCAPE && overlay == Overlay.NONE) {
					String focused = runner().focusManager().focusedId();

					if (focused.equals("dashSearch") || focused.equals("projSearch")) {
						focusTabTarget();
						return EventResult.HANDLED;
					}
				}

				return EventResult.UNHANDLED;
			});
		}
	}

	private void focusTabTarget() {
		if (runner() == null) {
			return;
		}

		runner().focusManager().setFocus(tab == 0 ? "dash-PENDING" : (treeMode ? "tree" : "chart"));
	}

	@Override
	protected Element render() {
		Column content = tab == 0 ? dashboardView() : projectsView();
		Element base = column(topBar(), content.fill(), statusBar());
		if (overlay != Overlay.NONE && overlayView() != null) {
			return stack(base, overlayView());
		}

		return base;
	}

	// UI

	private Element topBar() {
		return row(
			text("rfrp").bold().magenta(),
			spacer(),
			tabs(List.of("Dashboard", "Projects")).selected(tab),
			spacer(),
			text(settings.user().name() + " - " + service.source.name())
		).length(1);
	}

	private Element statusBar() {
		String msg = status == null || status.isBlank() ? "[?] help | [q] quit | [Tab] focus | [Ctrl+1/2] tabs" : status;
		return text(msg).length(1);
	}

	// Dashboard
	
	private Column dashboardView() {
		boolean searching = !dashSearch.text().isBlank();
		Sort effSort = searching ? Sort.RELEVANCE : sort;
		List<GoalFile> all = service.query(new GoalQuery(dashSearch.text(), effSort, showArchived));
		Map<Status, List<GoalFile>> byStatus = new EnumMap<>(Status.class);

		for (Status s : Status.values()) {
			byStatus.put(s, new ArrayList<>());
		}

		for (GoalFile g : all) {
			byStatus.get(g.status()).add(g);
		}

		List<Element> cols = new ArrayList<>();
		for (Status s : Status.values()) {
			int index = s.ordinal();
			
			List<GoalFile> goals = byStatus.get(s);
			List<String> cards = new ArrayList<>();

			for (GoalFile g : goals) {
				cards.add(cardLine(g));
			}

			kanSel[index] = Math.max(0, Math.min(kanSel[index], Math.max(0, goals.size() - 1)));

			ListElement<String> listEl = new ListElement<String>(cards)
				.title(s.name() + " (" + goals.size() + ")")
				.rounded()
				.selected(goals.isEmpty() ? 0 : kanSel[index])
				.id("dash-" + s.name())
				.focusable()
				.onKeyEvent(e -> dashKey(s, goals, e));
			cols.add(listEl);
		}

		Element header = row(
			text("Search: "),
			textInput(dashSearch)
				.placeholder("Search dashboard...")
				.id("dashSearch")
				.onKeyEvent(e -> {
					if (e.code() == KeyCode.ESCAPE) {
						focusTabTarget();
						return EventResult.HANDLED;
					}

					return EventResult.UNHANDLED;
				})
				.fill(),
			text("  [s] sort=" + sort + " | archived=" + (showArchived ? "shown" : "hidden") + " | [n] new goal | [N] new project | [>] next status")
		).length(1);
		return column(header, Toolkit.columns(cols).fill());
	}

	private EventResult dashKey(Status status, List<GoalFile> goals, KeyEvent e) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		int index = status.ordinal();
		if (e.hasCtrl() && e.isChar('1')) {
			tab = 0;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.hasCtrl() && e.isChar('2')) {
			tab = 1;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.F2) {
			openProfile();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.UP) {
			kanSel[index] = Math.max(0, kanSel[index] - 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.DOWN) {
			kanSel[index] = Math.min(Math.max(0, goals.size() - 1), kanSel[index] + 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.ENTER && !goals.isEmpty()) {
			openDetail(goals.get(kanSel[index]));
			return EventResult.HANDLED;
		}

		if (e.isChar('>') && !goals.isEmpty()) {
			moveStatus(goals.get(kanSel[index]), true);
			return EventResult.HANDLED;
		}

		if (e.isChar('<') && !goals.isEmpty()) {
			moveStatus(goals.get(kanSel[index]), false);
			return EventResult.HANDLED;
		}

		if (e.isChar('n')) {
			openGoalEditor(null, selectedProjectId);
			return EventResult.HANDLED;
		}

		if (e.isChar('N')) {
			openProjectEditor();
			return EventResult.HANDLED;
		}

		if (e.isChar('e') && !goals.isEmpty()) {
			openGoalEditor(goals.get(kanSel[index]), null);
			return EventResult.HANDLED;
		}

		if (e.isChar('a') && !goals.isEmpty()) {
			toggleGoalArchive(goals.get(kanSel[index]));
			return EventResult.HANDLED;
		}

		if (e.isChar('s')) {
			cycleSort();
			return EventResult.HANDLED;
		}

		if (e.isChar('t')) {
			openTagEditor();
			return EventResult.HANDLED;
		}

		if (e.isChar('/')) {
			if (runner() != null) {
				runner().focusManager().setFocus(tab == 0 ? "dashSearch" : "projSearch");
			}

			return EventResult.HANDLED;
		}

		if (e.isChar('?')) {
			overlay = Overlay.HELP;
			return EventResult.HANDLED;
		}

		if (e.isChar('q')) {
			quit();
			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private String cardLine(GoalFile goal) {
		StringBuilder builder = new StringBuilder(goal.title());
		if (goal.dueDate() != null) {
			builder.append(" | due ").append(goal.dueDate());

			if (service.isOverdue(goal)) {
				builder.append(" | OVERDUE!");
			}
		}

		List<String> tags = service.tagNames(goal);
		if (!tags.isEmpty()) {
			builder.append(" | [").append(String.join(", ", tags)).append("]");
		}
		if (!goal.assignedTo().name().isBlank()) {
			builder.append(" | @").append(goal.assignedTo());
		}

		return builder.toString();
	}

	// Projects

	private void ensureProject() {
		if (!service.projects.containsKey(selectedProjectId)) {
			selectedProjectId = service.projects.keySet().stream().findFirst().orElse("");
		}
	}

	private Column projectsView() {
		ensureProject();
		Element header = row(
			text("Project: " + service.projectName(selectedProjectId) + " [p] switch"),
			textInput(projSearch)
				.placeholder("Search project...")
				.id("projSearch")
				.onKeyEvent(e -> {
					if (e.code() == KeyCode.ESCAPE) {
						focusTabTarget();
						return EventResult.HANDLED;
					}

					return EventResult.UNHANDLED;
				})
				.fill(),
			text("  [v] view=" + (treeMode ? "tree" : "chart") + " | [s] sort=" + sort + " | [n] goal" + " | [N] project | [t] tag")
		).length(1);

		if (service.projects.isEmpty()) {
			return column(header, panel("No Projects yet - press N to create one.").fill());
		}

		if (treeMode) {
			List<GoalRow> rows = filteredRows();
			return column(header, row(treeElement(rows).fill(), previewPanel(rows).length(30)).fill());
		}

		List<GoalRow> rows = filteredRows();
		List<String> lines = new ArrayList<>();
		for (GoalRow row : rows) {
			lines.add(chartLine(row));
		}

		chartSel = Math.max(0, Math.min(chartSel, Math.max(0, lines.size() - 1)));
		ListElement<String> chart = new ListElement<String>(lines)
			.title("Chart (most spanning on top)")
			.rounded()
			.selected(lines.isEmpty() ? 0 : chartSel)
			.id("chart")
			.focusable()
			.onKeyEvent(e -> chartKey(e, rows));
		
		return column(header, chart.fill());
	}

	private List<GoalRow> filteredRows() {
		List<GoalRow> all = service.spanningRows(selectedProjectId, sort, showArchived);
		String text = projSearch.text();
		if (text == null || text.isBlank()) {
			return all;
		}

		Set<String> keep = new HashSet<>();
		for (GoalFile goal : service.query(new GoalQuery(text, Sort.RELEVANCE, showArchived))) {
			keep.add(goal.id());
		}

		List<GoalRow> out = new ArrayList<>();
		for (GoalRow row : all) {
			if (keep.contains(row.goal().id())) {
				out.add(row);
			}
		}

		return out;
	}

	private String chartLine(GoalRow row) {
		GoalFile goal = row.goal();
		StringBuilder builder = new StringBuilder();
		builder.append("  ".repeat(row.depth())).append("- ").append(goal.title());
		builder.append("  [").append(goal.status()).append("]");

		if (goal.dueDate() != null) {
			builder.append(" due ").append(goal.dueDate());
		}

		List<String> tags = service.tagNames(goal);
		if (!tags.isEmpty()) {
			builder.append(" [").append(String.join(", ", tags)).append("]");
		}

		if (row.cycle()) {
			builder.append(" (cycle)");
		}

		if (row.alsoUnder() != null) {
			builder.append(" (also under ").append(row.alsoUnder()).append(")");
		}

		return builder.toString();
	}

	private EventResult chartKey(KeyEvent e, List<GoalRow> rows) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		if (e.hasCtrl() && e.isChar('1')) {
			tab = 0;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.hasCtrl() && e.isChar('2')) {
			tab = 1;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.F2) {
			openProfile();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.UP) {
			chartSel = Math.max(0, chartSel - 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.DOWN) {
			chartSel = Math.min(Math.max(0, rows.size() - 1), chartSel + 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.ENTER && !rows.isEmpty()) {
			openDetail(rows.get(chartSel).goal());
			return EventResult.HANDLED;
		}

		if (e.isChar('p')) {
			cycleProject();
			return EventResult.HANDLED;
		}

		if (e.isChar('v')) {
			treeMode = !treeMode;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.isChar('n')) {
			openGoalEditor(null, selectedProjectId);
			return EventResult.HANDLED;
		}

		if (e.isChar('N')) {
			openProjectEditor();
			return EventResult.HANDLED;
		}

		if (e.isChar('t')) {
			openTagEditor();
			return EventResult.HANDLED;
		}

		if (e.isChar('e') && !rows.isEmpty()) {
			openGoalEditor(rows.get(chartSel).goal(), null);
			return EventResult.HANDLED;
		}

		if (e.isChar('a') && !rows.isEmpty()) {
			toggleGoalArchive(rows.get(chartSel).goal());
			return EventResult.HANDLED;
		}

		if (e.isChar('s')) {
			cycleSort();
			return EventResult.HANDLED;
		}

		if (e.isChar('/')) {
			if (runner() != null) {
				runner().focusManager().setFocus(tab == 0 ? "dashSearch" : "projSearch");
			}

			return EventResult.HANDLED;
		}

		if (e.isChar('?')) {
			overlay = Overlay.HELP;
			return EventResult.HANDLED;
		}

		if (e.isChar('q')) {
			quit();
			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private void cycleProject() {
		List<String> ids = new ArrayList<>(service.projects.keySet());
		if (ids.isEmpty()) {
			return;
		}

		int i = ids.indexOf(selectedProjectId);
		selectedProjectId = ids.get((i + 1) % ids.size());
		chartSel = 0;
		treeSel = 0;
		saveUIPrefs();
	}

	private CanvasElement treeElement(List<GoalRow> rows) {
		treeSel = Math.max(0, Math.min(treeSel, Math.max(0, rows.size() - 1)));

		Map<String, double[]> pos = new HashMap<>();
		treePos.clear();

		CanvasElement canvas = new CanvasElement()
			.bounds(0, 0, 100, 60)
			.title("Tree")
			.rounded()
			.focusable()
			.id("tree")
			.paint(ctx -> drawTree(ctx, rows, pos))
			.onKeyEvent(e -> treeKey(e, rows))
			.onMouseEvent(e -> treeMouse(e, rows, pos));
		
		treeCanvas = canvas;
		return canvas;
	}

	private void drawTree(Context context, List<GoalRow> rows, Map<String, double[]> pos) {
		double rowH = rows.isEmpty() ? 10 : Math.max(4.0, 56.0 / rows.size());
		Map<String, GoalRow> byId = new HashMap<>();
		for (GoalRow row : rows) {
			byId.put(row.goal().id(), row);
		}

		for (int i = 0; i < rows.size(); i++) {
			GoalRow row = rows.get(i);
			double x = 3 + row.depth() * 20;
			double y = 56 - i * rowH;
			double[] off = treeOffsets.getOrDefault(row.goal().id(), new double[] { 0, 0 });

			x += off[0];
			y += off[1];

			pos.put(row.goal().id(), new double[] { x, y });
			treePos.put(row.goal().id(), new double[] { x, y });
		}

		for (GoalRow row : rows) {
			if (row.parentId() == null) {
				continue;
			}

			double[] p = pos.get(row.parentId());
			double[] c = pos.get(row.goal().id());

			if (p == null || c == null) {
				continue;
			}

			double elbowX = p[0] + 14;
			context.draw(Line.of(p[0] + 14, p[1], elbowX, p[1], Color.MAGENTA));
			context.draw(Line.of(elbowX, p[1], elbowX, c[1], Color.MAGENTA));
			context.draw(Line.of(elbowX, c[1], c[0], c[1], Color.MAGENTA));
		}

		for (int i = 0; i < rows.size(); i++) {
			GoalRow row = rows.get(i);
			double[] p = pos.get(row.goal().id());
			if (p == null) {
				continue;
			}

			String label = (i == treeSel ? "> " : "- ") + truncate(row.goal().title(), 20);
			context.print(p[0], p[1], label);
		}
	}

	private Panel previewPanel(List<GoalRow> rows) {
		if (rows.isEmpty()) {
			return panel("Goal", text("[none]"));
		}

		GoalFile goal = rows.get(Math.min(treeSel, rows.size() - 1)).goal();
		List<Element> lines = new ArrayList<>();

		lines.add(text(goal.title()).bold());
		lines.add(text(goal.desc() == null || goal.desc().isBlank() ? "[no description]" : goal.desc()));

		List<String> tags = service.tagNames(goal);
		lines.add(text("Tags: " + (tags.isEmpty() ? "-" : String.join(", ", tags))));
		lines.add(text("Status: " + goal.status() + (service.isOverdue(goal) ? " | OVERDUE!" : "")));
		lines.add(text("[enter] details | drag node | [up/down] navigate"));

		return panel("Goal", lines.toArray(Element[]::new));
	}

	private EventResult treeKey(KeyEvent e, List<GoalRow> rows) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		if (e.hasCtrl() && e.isChar('1')) {
			tab = 0;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.hasCtrl() && e.isChar('2')) {
			tab = 1;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.F2) {
			openProfile();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.UP) {
			treeSel = Math.max(0, treeSel - 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.DOWN) {
			treeSel = Math.min(Math.max(0, rows.size() - 1), treeSel + 1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.ENTER && !rows.isEmpty()) {
			openDetail(rows.get(treeSel).goal());
			return EventResult.HANDLED;
		}

		if (e.isChar('v')) {
			treeMode = false;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.isChar('q')) {
			quit();
			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private EventResult treeMouse(MouseEvent e, List<GoalRow> rows, Map<String, double[]> pos) {
		// Map terminal changes between coordinate systems, so choose the closer mapping.
		double best = Double.MAX_VALUE;
		String bestId = null;
		int bestIndex = -1;
		boolean bestFlip = false;
		Rect area = renderedAreaOfTree();

		if (area == null || area.width() <= 0 || area.height() <= 0) {
			return EventResult.UNHANDLED;
		}

		double mx = (e.x() - area.x()) * 100.0 / area.width();
		double myDirect = (e.y() - area.y()) * 60.0 / area.height();
		double myFlip = 60.0 - myDirect;

		for (int i = 0; i < rows.size(); i++) {
			String id = rows.get(i).goal().id();
			double[] p = pos.get(id);

			if (p == null) {
				p = treePos.get(id);
			}

			if (p == null) {
				continue;
			}

			double d1 = Math.hypot(mx - p[0], myDirect - p[1]);
			double d2 = Math.hypot(mx - p[0], myFlip - p[1]);
			double d = Math.min(d1, d2);

			if (d < best) {
				best = d;
				bestId = id;
				bestIndex = i;
			}
		}

		boolean dragging = e.kind() != null && e.kind().name().contains("DRAG");
		if (bestId != null && (e.isPress() || dragging)) {
			treeSel = bestIndex;

			if (dragging) {
				double[] basePos = treePos.getOrDefault(bestId, new double[] { 0, 0 });
				double my = bestFlip ? myFlip : myDirect;
				treeOffsets.put(bestId, new double[] { mx - basePos[0], my - basePos[1] });
			}

			if (e.isPress()) {
				openDetail(rows.get(bestIndex).goal());
			}

			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private Rect renderedAreaOfTree() {
		if (treeCanvas == null) {
			return Rect.ZERO;
		}

		Rect area = treeCanvas.renderedArea();
		return area == null ? Rect.ZERO : area;
	}

	// Overlays

	private Element overlayView() {
		return switch (overlay) {
			case DETAIL -> detailDialog();
			case GOAL_EDITOR -> goalEditorDialog();
			case PROJECT_EDITOR -> projectEditorDialog();
			case TAG_EDITOR -> tagEditorDialog();
			case PROFILE -> profileDialog();
			case HELP -> helpDialog();
			case CONFIRM_DELETE -> confirmDialog();
			case NONE -> null;
			default -> null;
		};
	}

	private void openDetail(GoalFile goal) {
		detailGoal = goal;
		overlay = Overlay.DETAIL;
	}

	private DialogElement detailDialog() {
		GoalFile goal = detailGoal;
		List<String> lines = new ArrayList<>();

		lines.add("Project: " + service.projectName(service.goalProjectId.get(goal.id())));
		lines.add("Status: " + goal.status() + " | Assignee: " + (goal.assignedTo().name().isBlank() ? "[unknown user]" : goal.assignedTo()));
		lines.add("Due: " + (goal.dueDate() == null ? "[none]" : goal.dueDate()));
		lines.add("Tags: " + (service.tagNames(goal).isEmpty() ? "[none]" : String.join(", ", service.tagNames(goal))));
		lines.add("");
		lines.add(goal.desc() == null || goal.desc().isBlank() ? "[no description]" : goal.desc());
		lines.add("");
		lines.add("Subgoals:");
		
		if (goal.requiredGoalIds().isEmpty()) {
			lines.add("[none]");
		}

		for (String rid: goal.requiredGoalIds()) {
			lines.add("  - " + service.goalTitle(rid));
		}

		lines.add("");
		lines.add("Refs");
		for (UrlRef u : goal.urlRefs()) {
			lines.add("  url: " + u.url() + (u.label().isBlank() ? "" : " (" + u.label() + ")"));
		}

		for (FileRef f : goal.fileRefs()) {
			String note = Files.exists(service.root().resolve(f.path())) ? "" : " [missing]";
			lines.add("  file: " + f.path() + note);
		}

		if (goal.urlRefs().isEmpty() && goal.fileRefs().isEmpty()) {
			lines.add("  [none]");
		}

		lines.add("");
		lines.add("Created " + goal.createdAt() + " by " + goal.createdBy() + " | Updated " + goal.updatedAt() + " by " + goal.updatedBy());

		List<TextElement> hist = new ArrayList<>();
		for (StatusHistoryEntry h : goal.statusHistory()) {
			hist.add(text(h.status() + " since " + h.enteredAt() + " (" + h.by() + ")"));
		}

		if (!hist.isEmpty()) {
			lines.add("");
			lines.add("Status history:");
			
			for (TextElement h : hist) {
				lines.add("  " + h.content());
			}
		}

		lines.add("");
		lines.add("Activity:");
		
		List<ActivityEntry> acts = new ArrayList<>(service.activityByGoal.getOrDefault(goal.id(), List.of()));
		Collections.reverse(acts); // Render latest activity first
		for(ActivityEntry a : acts) {
			lines.add("  " + a.at() + " " + a.type() + " " + a.field() + " " + a.oldVal() + " -> " + a.newVal() + " (" + a.by() + ")");
		}

		lines.add("");
		lines.add("[e]dit | [a]rchive/restore | [<][>] status | [d]elete | [esc] close");

		ListElement<String> body = new ListElement<String>(lines).displayOnly().scrollbar();
		return dialog(goal.title(), body)
			.rounded()
			.onCancel(() -> overlay = Overlay.NONE)
			.onKeyEvent(e -> {
				if (!e.isPressOrRepeat()) {
					return EventResult.UNHANDLED;
				}

				if (e.isChar('e')) {
					openGoalEditor(goal, null);
					return EventResult.HANDLED;
				}

				if (e.isChar('a')) {
					toggleGoalArchive(goal);
					return EventResult.HANDLED;
				}

				if (e.isChar('>')) {
					moveStatus(goal, true);
					return EventResult.HANDLED;
				}

				if (e.isChar('<')) {
					moveStatus(goal, false);
					return EventResult.HANDLED;
				}

				if (e.isChar('d')) {
					pendingDeleteGoalId = goal.id();
					overlay = Overlay.CONFIRM_DELETE;
					return EventResult.HANDLED;
				}

				return EventResult.UNHANDLED;
			});
	}

	private DialogElement confirmDialog() {
		String what = pendingDeleteGoalId != null ? "Delete goal " + service.goalTitle(pendingDeleteGoalId) + " permanently?" : "Delete project " + service.projectName(pendingDeleteProjectId) + " and all of its goals permanently?";
		return dialog("Confirm", text(what), text("[enter] confirm | [esc] cancel"))
			.rounded()
			.onConfirm(() -> {
				try {
					if (pendingDeleteGoalId != null) {
						service.deleteGoal(pendingDeleteGoalId);
						status = "Goal deleted.";
					} else if (pendingDeleteProjectId != null) {
						service.deleteProject(pendingDeleteProjectId);
						selectedProjectId = "";
						ensureProject();
						status = "Project deleted.";
					}
				} catch (Exception e) {
					status = "Error: " + e.getMessage();
				}

				pendingDeleteGoalId = null;
				pendingDeleteProjectId = null;
				overlay = Overlay.NONE;
				saveUIPrefs();
			})
			.onCancel(() -> {
				pendingDeleteGoalId = null;
				pendingDeleteProjectId = null;
				overlay = detailGoal != null ? Overlay.DETAIL : Overlay.NONE;
			});
	}

	private DialogElement helpDialog() {
		List<String> lines = List.of(
			"Dashboard: [up/down] select | [enter] details | [</>] status | [n] new goal | [N] new project",
			"           [e] edit | [a] archive/store | [s] sort | [t] new tag | [F2] profile | [q] quit",
			"",
			"Projects:  [p] switch project | [v] chart/tree | Chart: [enter] details | Tree: [click/drag] nodes",
			"",
			"Search:    Boolean logic supported (NOT, AND, OR - implicit AND) | Search for key terms in title, description, or tags",
			"           Ranked: title > tags > description",
			"",
			"Forms:     [enter] submit | [esc] cancel | [tab] move between fields",
			"",
			"Detail:    [e] edit | [a] archive/restore | [</>] status | [d] delete"
		);
		return dialog("Help", new ListElement<String>(lines).displayOnly())
			.rounded()
			.onCancel(() -> overlay = Overlay.NONE);
	}

	// Editors

	private void openGoalEditor(GoalFile goal, String projectId) {
		editingGoal = goal;
		editorProjectId = projectId != null ? projectId : (goal != null ? service.goalProjectId.get(goal.id()) : selectedProjectId);

		List<String> projectNames = new ArrayList<>();
		editorProjectIds = new ArrayList<>();

		for (ProjectFile p : service.projects.values()) {
			projectNames.add(p.name());
			editorProjectIds.add(p.id());
		}

		if (editorProjectIds.isEmpty()) {
			status = "Create a project first!";
			return;
		}

		int statusIndex = goal == null ? Status.DOING.ordinal() : goal.status().ordinal();
		int projectIndex = Math.max(0, editorProjectIds.indexOf(editorProjectId));

		String tags = goal == null ? "" : String.join(", ", service.tagNames(goal));
		String required = "";

		if (goal != null) {
			List<String> titles = new ArrayList<>();
			for (String rid : goal.requiredGoalIds()) {
				titles.add(service.goalTitle(rid));
			}
			required = String.join(", ", titles);
		}

		String urls = "";
		String files = "";

		if (goal != null) {
			List<String> us = new ArrayList<>();
			for (UrlRef u : goal.urlRefs()) {
				us.add(u.url());
			}

			urls = String.join("; ", us);

			List<String> fs = new ArrayList<>();
			for (FileRef f : goal.fileRefs()) {
				fs.add(f.path());
			}

			files = String.join("; ", fs);
		}

		var b = FormState.builder()
			.textField("title", goal == null ? "" : goal.title())
			.textField("description", goal == null ? "" : goal.desc())
			.selectField("status", List.of("PENDING", "DOING", "REVIEW", "DONE"), statusIndex)
			.textField("assignedTo", goal == null ? settings.user().name() : (goal.assignedTo() == null ? "" : goal.assignedTo().name()))
			.textField("dueDate", goal != null && goal.dueDate() != null ? goal.dueDate().toString() : "")
			.textField("tags", tags)
			.textField("required", required)
			.textField("urls", urls)
			.textField("files", files);
		
		if (goal == null) {
			b.selectField("project", projectNames, projectIndex);
		}

		editorForm = b.build();
		overlay = Overlay.GOAL_EDITOR;
	}

	private DialogElement goalEditorDialog() {
		FormElement form = new FormElement(editorForm)
				.field("title", "Title", Validators.required())
				.field("description", "Description", FieldType.TEXT_AREA)
				.field("status", "Status", FieldType.SELECT);

		if (editingGoal == null) {
			form = form.field("project", "Project", FieldType.SELECT);
		}

		form = form
				.field("assignedTo", "Assigned to")
				.field("dueDate", "Due date")
				.field("tags", "Tags (comma-separated, order = priority)")
				.field("required", "Subgoals (comma-separated)")
				.field("urls", "URLs (semicolon-separated)")
				.field("files", "Files (semicolon-separated, relative to source)")
				.rounded()
				.submitOnEnter(true)
				.onSubmit(fs -> saveGoalEditor(fs));
		return dialog(editingGoal == null ? "New goal" : "Edit goal", form)
				.rounded()
				.onCancel(() -> overlay = editingGoal != null ? Overlay.DETAIL : Overlay.NONE);
	}

	private void saveGoalEditor(FormState fs) {
		try {
			LocalDateTime dueDate = parseDateTime(fs.textValue("dueDate"));
			Status status = Status.valueOf(fs.selectValue("status"));
			
			List<String> tagIds = service.resolveTagIdsByName(split(fs.textValue("tags"), ","));
			List<String> requiredIds = service.resolveGoalIdsByTitle(split(fs.textValue("required"), ","));

			User user = user();
			List<UrlRef> urls = new ArrayList<>();
			for (String u : split(fs.textValue("urls"), ";")) {
				urls.add(new UrlRef(u, "", null, user));
			}

			List<FileRef> files = new ArrayList<>();
			for (String f : split(fs.textValue("files"), ";")) {
				files.add(new FileRef(f, "", null, user));
			}

			if (editingGoal == null) {
				int pIndex = fs.selectIndex("project");
				String pid = editorProjectIds.get(Math.max(0, Math.min(pIndex, editorProjectIds.size() - 1)));
				service.createGoal(pid, new GoalDraft(fs.textValue("title"), fs.textValue("description"), status, parseAssignee(fs.textValue("assignedTo")), dueDate, requiredIds, tagIds, urls, files), user);
			} else {
				service.updateGoalFields(editingGoal.id(), fs.textValue("title"), fs.textValue("description"), parseAssignee(fs.textValue("assignedTo")), dueDate, requiredIds, urls, files, user);
				service.setTags(editingGoal.id(), tagIds, user);
				service.setStatus(editingGoal.id(), status, user);
			}
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private void openProjectEditor() {
		projectForm = FormState.builder()
			.textField("name", "")
			.textField("description", "")
			.build();
		overlay = Overlay.PROJECT_EDITOR;
	}

	private DialogElement projectEditorDialog() {
		FormElement form = new FormElement(projectForm)
			.field("name", "Name", Validators.required())
			.field("description", "Description", FieldType.TEXT_AREA)
			.rounded()
			.submitOnEnter(true)
			.onSubmit(fs -> {
				try {
					ProjectFile p = service.createProject(fs.textValue("name"), fs.textValue("description"), user());
					selectedProjectId = p.id();

					status = "Project created.";
					overlay = Overlay.NONE;
					saveUIPrefs();
				} catch (Exception e) {
					status = "Error: " + e.getMessage();
				}
			});
		return dialog("New project", form)
			.rounded()
			.onCancel(() -> overlay = Overlay.NONE);
	}

	private void openTagEditor() {
		tagForm = FormState.builder()
			.textField("name", "")
			.textField("excludes", "")
			.build();
		overlay = Overlay.TAG_EDITOR;
	}

	private DialogElement tagEditorDialog() {
		FormElement form = new FormElement(tagForm)
			.field("name", "Tag name", Validators.required())
			.field("excludes", "Mutually exclusive with (comma tag names)")
			.rounded()
			.submitOnEnter(true)
			.onSubmit(fs -> {
				try {
					service.createTag(fs.textValue("name"), split(fs.textValue("excludes"), ","), user());
					status = "Tag created.";
					overlay = Overlay.NONE;
				} catch (Exception e) {
					status = "Error: " + e.getMessage();
				}
			});
		return dialog("New tag", form)
			.rounded()
			.onCancel(() -> overlay = Overlay.NONE);
	}

	private void openProfile() {
		profileForm = FormState.builder()
			.textField("username", settings.user().name())
			.textField("email", settings.user().email())
			.build();
		overlay = Overlay.PROFILE;
	}

	private DialogElement profileDialog() {
		FormElement form = new FormElement(profileForm)
			.field("username", "Username", Validators.required())
			.field("email", "Email", Validators.required(), Validators.email())
			.rounded()
			.submitOnEnter(true)
			.onSubmit(fs -> {
				try {
					User user = new User(fs.textValue("username").trim(), fs.textValue("email").trim());
					settings = settings.withUser(user);
					store.save(settings);

					status = "Profile saved.";
					overlay = Overlay.NONE;
				} catch (Exception e) {
					status = "Error: " + e.getMessage();
				}
			});
		Element body = column(form, text("Config file: " + store.file()), text("Last source: " + service.root()));
		return dialog("Profile - " + settings.user().name(), body)
			.rounded()
			.onCancel(() -> overlay = Overlay.NONE);
	}

	// Actions

	private User user() {
		return new User(settings.user().name(), settings.user().email());
	}

	private User parseAssignee(String text) {
		String name = text == null ? "" : text.trim();
		if (name.isBlank()) {
			return new User();
		}

		if (name.equalsIgnoreCase(settings.user().name())) {
			return user();
		}

		if (editingGoal != null && editingGoal.assignedTo() != null && name.equalsIgnoreCase(editingGoal.assignedTo().name())) {
			return editingGoal.assignedTo();
		}

		return new User(name, "");
	}

	private void moveStatus(GoalFile goal, boolean forward) {
		try {
			service.setStatus(goal.id(), forward ? goal.status().next() : goal.status().prev(), user());
			status = goal.title() + " -> " + goal.status();
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private void toggleGoalArchive(GoalFile goal) {
		try {
			service.setGoalArchived(goal.id(), !goal.isArchived(), user());
			status = goal.title() + (goal.isArchived() ? " archived." : " restored.");
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private void cycleSort() {
		sort = switch (sort) {
			case DUE -> Sort.TITLE;
			case TITLE -> Sort.PROJECT;
			case PROJECT -> Sort.DUE;
			case RELEVANCE -> Sort.DUE;
		};

		status = "Sort: " + sort;
		saveUIPrefs();
	}

	private void saveUIPrefs() {
		try {
			settings = settings.withLastTab(tab == 1 ? "projects" : "dashboard")
				.withDashboardSort(sort.name())
				.withSelectedProjectId(selectedProjectId)
				.withProjectsView(treeMode ? "tree" : "chart")
				.withShowArchived(showArchived);
			store.save(settings);
		} catch (Exception e) {
			status = "Error: " + e.getMessage() + " (when saving settings)";
		}
	}

	private static LocalDateTime parseDateTime(String s) {
		if (s == null || s.isBlank()) {
			return null;
		}

		try {
			return LocalDateTime.parse(s.trim());
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException("Invalid due date: " + s);
		}
	}

	private static List<String> split(String s, String sep) {
		List<String> out = new ArrayList<>();
		if (s == null || s.isBlank()) {
			return out;
		}

		for (String part : s.split(Pattern.quote(sep))) {
			String t = part.trim();
			if (!t.isBlank()) {
				out.add(t);
			}
		}

		return out;
	}

	private static String truncate(String s, int max) {
		if (s == null) {
			return null;
		}

		return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)) + "...";
	}
}
