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

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.style.Style;
import dev.tamboui.text.Span;
import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.elements.CanvasElement;
import dev.tamboui.toolkit.elements.Column;
import dev.tamboui.toolkit.elements.DialogElement;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.toolkit.elements.Panel;
import dev.tamboui.toolkit.elements.Row;
import dev.tamboui.toolkit.elements.TextAreaElement;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.TuiConfig;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import dev.tamboui.toolkit.elements.ScrollableElement;
import dev.tamboui.widgets.canvas.Context;
import dev.tamboui.widgets.canvas.shapes.Line;
import dev.tamboui.toolkit.elements.FormFieldElement;
import dev.tamboui.widgets.form.SelectFieldState;
import dev.tamboui.widgets.input.TextAreaState;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.scrollbar.ScrollbarState;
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

	private static final Color ACCENT = Color.MAGENTA;
	private static final Color FOCUS_COLOR = Color.CYAN;
	private static final Color BORDER = Color.DARK_GRAY;

	private static Color statusColor(Status s) {
		return switch (s) {
			case PENDING -> Color.YELLOW;
			case DOING -> Color.CYAN;
			case REVIEW -> Color.MAGENTA;
			case DONE -> Color.GREEN;
		};
	}

	private DialogElement styled(DialogElement dialog) {
		return dialog.rounded().borderColor(ACCENT).id("overlay-dialog").focusable().width(dialogWidth()).padding(0).spacing(1);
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
	private ScrollableElement editorScroll;
	private ScrollableElement detailScroll;
	private ScrollableElement helpScroll;
	private List<String> detailLines;
	private Element activeDetailActions;
	private Element activeConfirmButtons;
	private boolean scrollbarDragging;
	private int scrollbarGrab;
	private List<String> editorFieldIds = List.of();
	private final Map<String, Integer> editorChildIds = new HashMap<>();
	private final List<Integer> editorChildHeights = new ArrayList<>();
	private Overlay lastRenderedOverlay = Overlay.NONE;
	private final Map<String, double[]> treePos = new HashMap<>();
	private final Map<String, double[]> treeOffsets = new HashMap<>();

	private String dragGoalId;
	private boolean dragFlip;
	private double dragStartMx;
	private double dragStartMy;
	private double dragStartOffX;
	private double dragStartOffY;

	private Overlay overlay = Overlay.NONE;
	private GoalFile detailGoal;
	private GoalFile editingGoal;
	private String editorProjectId;
	private TextInputState goalTitleInput;
	private TextAreaState goalDescInput;
	private SelectFieldState goalStatusInput;
	private SelectFieldState goalProjectInput;
	private TextInputState goalAssignedInput;
	private TextInputState goalDueInput;
	private TextInputState goalTagsInput;
	private TextInputState goalRequiredInput;
	private TextInputState goalUrlsInput;
	private TextInputState goalFilesInput;
	private TextInputState projectNameInput;
	private TextAreaState projectDescInput;
	private TextInputState tagNameInput;
	private TextInputState tagExcludesInput;
	private TextInputState profileUsernameInput;
	private TextInputState profileEmailInput;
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
					focusTabTarget();
					return EventResult.HANDLED;
				}

				if (event instanceof MouseEvent me && overlay != Overlay.NONE) {
					ScrollableElement scroll = activeScroll();
					Rect scrollArea = scroll == null ? null : scroll.renderedArea();
					boolean inScroll = scrollArea != null && !scrollArea.isEmpty() && scrollArea.contains(me.x(), me.y());

					if (scroll != null && scrollArea != null && !scrollArea.isEmpty() && (inScroll || scrollbarDragging)) {
						ScrollbarState state = scroll.state();

						if (me.kind() == MouseEventKind.SCROLL_UP || me.kind() == MouseEventKind.SCROLL_DOWN) {
							if (inScroll) {
								int step = overlay == Overlay.DETAIL || overlay == Overlay.HELP ? 3 : 1;
								int maxPos = Math.max(0, state.contentLength() - Math.max(1, state.viewportContentLength()));
								state.position(Math.clamp(state.position() + (me.kind() == MouseEventKind.SCROLL_UP ? -step : step), 0, maxPos));
								return EventResult.HANDLED;
							}
						} else if (me.isRelease() && scrollbarDragging) {
							scrollbarDragging = false;
							return EventResult.HANDLED;
						} else if (me.kind() == MouseEventKind.DRAG && scrollbarDragging) {
							dragScrollbar(scrollArea, state, me.y());
							return EventResult.HANDLED;
						} else if (me.isPress() && me.isLeftButton() && inScroll && me.x() == scrollArea.x() + scrollArea.width() - 1) {
							scrollbarDragging = true;
							pressScrollbar(scrollArea, state, me.y());
							return EventResult.HANDLED;
						}
					}

					if ((me.isPress() || me.kind() == MouseEventKind.DRAG) && !dialogContentContains(me.x(), me.y())) {
						return EventResult.HANDLED;
					}
				}

				return EventResult.UNHANDLED;
			});
		}
	}

	private ScrollableElement activeScroll() {
		return switch (overlay) {
			case DETAIL -> detailScroll;
			case HELP -> helpScroll;
			case GOAL_EDITOR, PROJECT_EDITOR, TAG_EDITOR, PROFILE -> editorScroll;
			default -> null;
		};
	}

	private int thumbLength(Rect area, ScrollbarState state) {
		int content = Math.max(1, state.contentLength());
		int viewport = Math.max(1, state.viewportContentLength());
		return Math.clamp((int) Math.ceil((double) area.height() * viewport / content), 1, area.height());
	}

	private int thumbTop(Rect area, ScrollbarState state) {
		int range = Math.max(1, state.contentLength() - state.viewportContentLength());
		int track = Math.max(0, area.height() - thumbLength(area, state));
		return area.y() + (int) ((double) track * state.position() / range);
	}

	private void pressScrollbar(Rect area, ScrollbarState state, int y) {
		int top = thumbTop(area, state);
		if (y < top || y >= top + thumbLength(area, state)) {
			int page = Math.max(1, state.viewportContentLength());
			state.position(state.position() + (y < top ? -page : page));
			top = thumbTop(area, state);
		}

		scrollbarGrab = y - top;
	}

	private void dragScrollbar(Rect area, ScrollbarState state, int y) {
		int thumbLen = thumbLength(area, state);
		int top = Math.clamp(y - scrollbarGrab, area.y(), Math.max(area.y(), area.y() + area.height() - thumbLen));
		int range = Math.max(0, state.contentLength() - state.viewportContentLength());
		int track = Math.max(1, area.height() - thumbLen);
		
		state.position((int) Math.round((double) (top - area.y()) * range / track));
	}

	private int dialogWidth() {
		int width = 72;
		if (runner() != null && runner().tuiRunner() != null) {
			int termWidth = runner().tuiRunner().terminal().size().width();
			if (termWidth > 0) {
				width = Math.clamp(termWidth * 3 / 4, 40, 110);
			}
		}

		return width;
	}

	private List<String> wrapLines(List<String> lines, int width) {
		List<String> out = new ArrayList<>();
		if (width < 10) {
			width = 10;
		}

		for (String raw : lines) {
			String line = raw == null ? "" : raw;
			if (line.isEmpty()) {
				out.add("");
				continue;
			}

			String indent = "";
			int i = 0;
			while (i < line.length() && line.charAt(i) == ' ') {
				indent += " ";
				i++;
			}

			String rest = line;
			while (rest.length() > width) {
				int limit = Math.min(width, rest.length());
				int breakAt = rest.lastIndexOf(" ", limit);

				if (breakAt <= indent.length()) {
					out.add(rest.substring(0, limit));
					rest = indent + rest.substring(limit);
				} else {
					out.add(rest.substring(0, breakAt));
					rest = indent + rest.substring(breakAt + 1);
				}
			}

			out.add(rest);
		}

		return out;
	}

	private void focusTabTarget() {
		if (runner() == null) {
			return;
		}

		String target;
		if (tab == 0) {
			target = "dash-PENDING";
		} else if (service.projects.isEmpty() || !treeMode) {
			target = "chart";
		} else {
			target = "tree";
		}

		runner().focusManager().setFocus(target);
	}

	private TextElement clickable(String label, String id, Runnable action) {
		return text(label).dim().focusable().id(id).onMouseEvent(e -> {
			if (e.isPress()) {
				action.run();
				return EventResult.HANDLED;
			}

			return EventResult.UNHANDLED;
		});
	}

	private TextElement tabLabel(String label, int targetTab) {
		TextElement el = text(label);
		el = tab == targetTab ? el.bold().fg(FOCUS_COLOR) : el.dim();

		return el.focusable().id("tab-" + targetTab).onMouseEvent(e -> {
			if (e.isPress()) {
				switchTab(targetTab);
				return EventResult.HANDLED;
			}

			return EventResult.UNHANDLED;
		});
	}

	private void switchTab(int targetTab) {
		tab = targetTab;
		saveUIPrefs();
		focusTabTarget();
	}

	private void focus(String id) {
		if (runner() != null) {
			runner().focusManager().setFocus(id);
		}
	}

	private void focusSearch() {
		focus(tab == 0 ? "dashSearch" : "projSearch");
	}

	private void advancedFocusedDashboardGoal() {
		if (runner() == null) {
			return;
		}

		String focused = runner().focusManager().focusedId();
		if (focused == null || !focused.startsWith("dash-")) {
			return;
		}

		Status s;
		try {
			s = Status.valueOf(focused.substring(5));
		} catch (IllegalArgumentException _) {
			return;
		}

		List<GoalFile> goals = service.query(new GoalQuery(dashSearch.text(), dashSearch.text().isBlank() ? sort : Sort.RELEVANCE, showArchived)).stream().filter(g -> g.status() == s).toList();
		if (!goals.isEmpty()) {
			moveStatus(goals.get(Math.min(kanSel[s.ordinal()], goals.size() - 1)), true);
		}
	}

	@Override
	protected Element render() {
		if (overlay != lastRenderedOverlay) {
			Overlay previous = lastRenderedOverlay;
			lastRenderedOverlay = overlay;

			scrollbarDragging = false;

			if (overlay == Overlay.DETAIL || overlay == Overlay.CONFIRM_DELETE || overlay == Overlay.HELP) {
				focus("overlay-dialog");
			} else if (overlay == Overlay.GOAL_EDITOR) {
				focus("goal-title");
			} else if (overlay == Overlay.PROJECT_EDITOR) {
				focus("project-name");
			} else if (overlay == Overlay.TAG_EDITOR) {
				focus("tag-name");
			} else if (overlay == Overlay.PROFILE) {
				focus("profile-username");
			} else if (overlay == Overlay.NONE && previous != Overlay.NONE) {
				focusTabTarget();
			}
		}

		if (overlay != Overlay.NONE) {
			DialogElement dialog = overlayView();
			if (dialog != null) {
				if (status != null && status.startsWith("Error")) {
					return column(dialog.fill(), statusBar());
				}

				return dialog;
			}
		}

		Column content = tab == 0 ? dashboardView() : projectsView();
		return column(topBar(), content.fill(), statusBar());
	}

	private boolean dialogContentContains(int mouseX, int mouseY) {
		Element[] candidates = switch (overlay) {
			case DETAIL -> new Element[] { detailScroll, activeDetailActions };
			case HELP -> new Element[] { helpScroll };
			case CONFIRM_DELETE -> new Element[] { activeConfirmButtons };
			default -> new Element[] { editorScroll };
		};

		for (Element candidate : candidates) {
			if (candidate == null) {
				continue;
			}

			Rect candidateArea = candidate.renderedArea();

			if (candidateArea != null && !candidateArea.isEmpty() && candidateArea.contains(mouseX, mouseY)) {
				return true;
			}
		}

		return false;
	}

	private void closeOverlay() {
		overlay = Overlay.NONE;
	}

	// UI

	private Element topBar() {
		Row tabsRow = row(
			spacer(),
			tabLabel("Dashboard", 0),
			text("    "),
			tabLabel("Projects", 1),
			spacer()
		).fill();

		return panel(
			row(
				text("rfrp").bold().fg(ACCENT),
				tabsRow,
				text(settings.user().name() + " - " + service.source.name()).dim()
			).spacing(1))
			.rounded()
			.borderColor(BORDER)
			.padding(0)
			.length(3);
	}

	private Element statusBar() {
		if (status != null && !status.isBlank()) {
			TextElement line = text(status);
			line = status.startsWith("Error") || status.startsWith("Warning") ? line.bold().fg(Color.RED) : line.dim();
			
			return panel(line).rounded().borderColor(BORDER).padding(0).length(3);
		}

		return panel(row(
			clickable("[?] help", "hint-help", () -> overlay = Overlay.HELP),
			text(" | ").dim(),
			clickable("[q] quit", "hint-quit", () -> quit()),
			text(" | ").dim(),
			clickable("[Tab] focus", "hint-focus", () -> {
				if (runner() != null) {
					runner().focusManager().focusNext();
				}
			}),
			text(" | ").dim(),
			clickable("[Ctrl+1] Dashboard", "hint-tab0", () -> switchTab(0)),
			text(" | ").dim(),
			clickable("[Ctrl+2] Projects", "hint-tab1", () -> switchTab(1)),
			text(" | ").dim(),
			clickable("[/] search", "hint-search", this::focusSearch)
		).spacing(0)).rounded().borderColor(BORDER).padding(0).length(3);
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

			kanSel[index] = Math.max(0, Math.min(kanSel[index], Math.max(0, goals.size() - 1)));

			ListElement<GoalFile> listEl = new ListElement<GoalFile>()
				.data(goals, g -> column(
					text(g.title()).bold(),
					text(cardMeta(g)).dim()
				))
				.title(s.name() + " (" + goals.size() + ")")
				.rounded()
				.borderColor(statusColor(s))
				.highlightColor(statusColor(s))
				.highlightSymbol("> ")
				.scrollbar()
				.scrollbarThumbColor(statusColor(s))
				.selected(goals.isEmpty() ? 0 : kanSel[index])
				.id("dash-" + s.name())
				.focusable()
				.fill()
				.onKeyEvent(e -> dashKey(s, goals, e));

			cols.add(listEl);
		}

		Element hints = row(
			clickable("[s] sort=" + sort, "hint-sort", this::cycleSort),
			text(" | ").dim(),
			clickable("archived=" + (showArchived ? "shown" : "hidden"), "hint-archived", () -> {
				showArchived = !showArchived;
				saveUIPrefs();
			}),
			text(" | ").dim(),
			clickable("[n] new goal", "hint-new-goal", () -> openGoalEditor(null, selectedProjectId)),
			text(" | ").dim(),
			clickable("[>] next status", "hint-next-status", this::advancedFocusedDashboardGoal)
		).spacing(0);

		Element header = row(
			text("Search").bold().fg(FOCUS_COLOR),
			textInput(dashSearch)
				.placeholder("Search dashboard...")
				.id("dashSearch")
				.onKeyEvent(e -> {
					if (e.code() == KeyCode.ESCAPE) {
						focusTabTarget();
						return EventResult.HANDLED;
					}

					return EventResult.UNHANDLED;
				}
			).fill(),
			hints
		).spacing(1).length(1);

		Row board = new Row();
		for (Element col : cols) {
			board.add(col);
		}

		return column(header, board.spacing(1).fill());
	}

	private EventResult commonKey(KeyEvent e, Runnable up, Runnable down, Runnable enter) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		if (e.code() == KeyCode.ESCAPE) {
			focusTabTarget();
			return EventResult.HANDLED;
		}

		if (e.hasCtrl() && e.isChar('1')) {
			switchTab(0);
			return EventResult.HANDLED;
		}

		if (e.hasCtrl() && e.isChar('2')) {
			switchTab(1);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.F2) {
			openProfile();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.UP) {
			up.run();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.DOWN) {
			down.run();
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.ENTER) {
			enter.run();
			return EventResult.HANDLED;
		}

		if (e.isChar('/')) {
			focusSearch();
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

	private EventResult dashKey(Status status, List<GoalFile> goals, KeyEvent e) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		int index = status.ordinal();
		EventResult common = commonKey(e,
			() -> kanSel[index] = Math.max(0, kanSel[index] - 1),
			() -> kanSel[index] = Math.min(Math.max(0, goals.size() - 1), kanSel[index] + 1),
			() -> {
				if (!goals.isEmpty()) {
					openDetail(goals.get(kanSel[index]));
				}
			});

		if (common.isHandled()) {
			return common;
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

		return EventResult.UNHANDLED;
	}

	private String cardMeta(GoalFile goal) {
		StringBuilder builder = new StringBuilder();
		if (goal.dueDate() != null) {
			builder.append(" | due ").append(goal.dueDate());

			if (service.isOverdue(goal)) {
				builder.append(" | OVERDUE!");
			}
		}

		List<String> tags = service.tagNames(goal);
		if (!tags.isEmpty()) {
			if (builder.length() > 0) {
				builder.append(" | ");
			}

			builder.append("[").append(String.join(", ", tags)).append("]");
		}

		if (goal.assignedTo() != null && !goal.assignedTo().name().isBlank()) {
			if (builder.length() > 0) {
				builder.append(" | ");
			}

			builder.append("@").append(goal.assignedTo().name());
		}

		return builder.isEmpty() ? "[???]" : builder.toString();
	}

	// Projects

	private void ensureProject() {
		if (!service.projects.containsKey(selectedProjectId)) {
			selectedProjectId = service.projects.keySet().stream().findFirst().orElse("");
		}
	}

	private Column projectsView() {
		ensureProject();

		Element hints = row(
			clickable("[p] switch", "hint-switch", this::cycleProject),
			text(" | ").dim(),
			clickable("[v] " + (treeMode ? "tree" : "chart") + " view", "hint-view", () -> {
				treeMode = !treeMode;
				saveUIPrefs();
				focusTabTarget();
			}),
			text(" | ").dim(),
			clickable("[s] sort=" + sort, "hint-sort-p", this::cycleSort),
			text(" | ").dim(),
			clickable("[n] goal", "hint-new-goal-p", () -> openGoalEditor(null, selectedProjectId)),
			text(" | ").dim(),
			clickable("[N] project", "hint-new-project-p", this::openProjectEditor),
			text(" | ").dim(),
			clickable("[t] tag", "hint-new-tag", this::openTagEditor)
		).spacing(0);

		Element header = row(
			clickable(service.projectName(selectedProjectId), "hint-project-title", this::cycleProject).bold().fg(FOCUS_COLOR),
			textInput(projSearch)
				.placeholder("Search project...")
				.id("projSearch")
				.onKeyEvent(e -> {
					if (e.code() == KeyCode.ESCAPE) {
						focusTabTarget();
						return EventResult.HANDLED;
					}

					return EventResult.UNHANDLED;
				}
			).fill(),
			hints
		).spacing(1).length(1);

		if (service.projects.isEmpty()) {
			ListElement<String> empty = new ListElement<String>(List.of("No projects yet - press N to create one."))
				.title("Projects")
				.rounded()
				.borderColor(BORDER)
				.highlightColor(FOCUS_COLOR)
				.highlightSymbol("> ")
				.selected(0)
				.id("chart")
				.focusable()
				.onKeyEvent(e -> chartKey(e, List.of()));
			
			return column (header, empty.fill());
		}

		if (treeMode) {
			List<GoalRow> rows = filteredRows();
			return column(header, row(treeElement(rows).fill(), previewPanel(rows).length(30)).spacing(1).fill());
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
			.borderColor(ACCENT)
			.highlightColor(FOCUS_COLOR)
			.highlightSymbol("> ")
			.scrollbar()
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

		EventResult common = commonKey(e,
			() -> chartSel = Math.max(0, chartSel - 1),
			() -> chartSel = Math.min(Math.max(0, rows.size() - 1), chartSel + 1),
			() -> {
				if (!rows.isEmpty()) {
					openDetail(rows.get(chartSel).goal());
				}
			});

		if (common.isHandled()) {
			return common;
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
			.halfBlock()
			.backgroundColor(Color.RESET)
			.title("Tree")
			.borderColor(ACCENT)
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
		double rowH = rows.isEmpty() ? 10 : Math.max(6.0, 52.0 / rows.size());

		for (int i = 0; i < rows.size(); i++) {
			GoalRow row = rows.get(i);
			double x = 3 + row.depth() * 18;
			double y = 52 - i * rowH;
			double[] off = treeOffsets.getOrDefault(row.goal().id(), new double[] { 0, 0 });

			x += off[0];
			y += off[1];

			String label = (i == treeSel ? "> " : "- ") + truncate(row.goal().title(), 20);
			double boxW = Math.max(10, label.length() * 1.3 + 2);
			double[] p = new double[] { x, y, boxW };

			pos.put(row.goal().id(), p);
			treePos.put(row.goal().id(), p);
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

			double elbowX = p[0] + p[2] + 1;
			context.draw(Line.of(p[0] + p[2], p[1], elbowX, p[1], ACCENT));
			context.draw(Line.of(elbowX, p[1], elbowX, c[1], ACCENT));
			context.draw(Line.of(elbowX, c[1], c[0] - 1, c[1], ACCENT));
		}

		for (int i = 0; i < rows.size(); i++) {
			GoalRow row = rows.get(i);
			double[] p = pos.get(row.goal().id());
			if (p == null) {
				continue;
			}

			String label = (i == treeSel ? "> " : "- ") + truncate(row.goal().title(), 20);
			Color edge = i == treeSel ? FOCUS_COLOR : ACCENT;

			double x1 = p[0] - 1;
			double x2 = p[0] + p[2];
			double y1 = p[1] - 2.2;
			double y2 = p[1] + 2.2;

			context.draw(Line.of(x1, y2, x2, y2, edge));
			context.draw(Line.of(x1, y1, x2, y1, edge));
			context.draw(Line.of(x1, y1, x1, y2, edge));
			context.draw(Line.of(x2, y1, x2, y2, edge));

			Style style = i == treeSel ? Style.create().fg(Color.WHITE).bold() : Style.create().fg(Color.GRAY);
			context.print(p[0], p[1], dev.tamboui.text.Line.from(Span.styled(label, style)));
		}
	}

	private Panel previewPanel(List<GoalRow> rows) {
		if (rows.isEmpty()) {
			return panel("Goal", text("[none]"))
				.rounded()
				.borderColor(BORDER)
				.focusedBorderColor(FOCUS_COLOR)
				.padding(1);
		}

		GoalFile goal = rows.get(Math.min(treeSel, rows.size() - 1)).goal();
		List<Element> lines = new ArrayList<>();

		lines.add(text(goal.title()).bold());
		lines.add(text(goal.desc() == null || goal.desc().isBlank() ? "[no description]" : goal.desc()));

		List<String> tags = service.tagNames(goal);
		lines.add(text("Tags: " + (tags.isEmpty() ? "-" : String.join(", ", tags))));
		lines.add(text("Status: " + goal.status() + (service.isOverdue(goal) ? " | OVERDUE!" : "")));
		lines.add(clickable("[enter] More Details", "preview-more-details", () -> openDetail(goal)));
		lines.add(text("drag node | [up/down] navigate").dim());

		return panel("Goal", lines.toArray(Element[]::new))
			.rounded()
			.borderColor(BORDER)
			.focusedBorderColor(FOCUS_COLOR)
			.padding(1);
	}

	private EventResult treeKey(KeyEvent e, List<GoalRow> rows) {
		if (!e.isPressOrRepeat()) {
			return EventResult.UNHANDLED;
		}

		EventResult common = commonKey(e,
			() -> treeSel = Math.max(0, treeSel - 1),
			() -> treeSel = Math.min(Math.max(0, rows.size() - 1), treeSel + 1),
			() -> {
				if (!rows.isEmpty()) {
					openDetail(rows.get(treeSel).goal());
				}
			});

		if (common.isHandled()) {
			return common;
		}

		if (e.isChar('v')) {
			treeMode = false;
			saveUIPrefs();
			focusTabTarget();
			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private EventResult treeMouse(MouseEvent e, List<GoalRow> rows, Map<String, double[]> pos) {
		Rect area = renderedAreaOfTree();

		if (area == null || area.width() <= 0 || area.height() <= 0) {
			return EventResult.UNHANDLED;
		}

		double mx = (e.x() - area.x()) * 100.0 / area.width();
		double myDirect = (e.y() - area.y()) * 60.0 / area.height();
		double myFlip = 60.0 - myDirect;

		boolean dragging = e.kind() != null && e.kind().name().contains("DRAG");

		if (dragging) {
			if (dragGoalId == null) {
				return EventResult.UNHANDLED;
			}

			double my = dragFlip ? myFlip : myDirect;
			treeOffsets.put(dragGoalId, new double[] { dragStartOffX + (mx - dragStartMx), dragStartOffY + (my - dragStartMy) });

			return EventResult.HANDLED;
		}

		if (e.isRelease()) {
			boolean wasDragging = dragGoalId != null;
			dragGoalId = null;

			return wasDragging ? EventResult.HANDLED : EventResult.UNHANDLED;
		}

		if (!e.isPress()) {
			return EventResult.UNHANDLED;
		}

		// Check whether the user actually clicked a node (in either y-direction)
		for (int i = 0; i < rows.size(); i++) {
			String id = rows.get(i).goal().id();
			double[] p = pos.get(id);

			if (p == null) {
				p = treePos.get(id);
			}

			if (p == null) {
				continue;
			}

			double boxW = p.length > 2 ? p[2] : 24;
			boolean inX = mx >= p[0] && mx <= p[0] + boxW + 2;
			boolean directHit = inX && Math.abs(myDirect - p[1]) <= 3.5;
			boolean flipHit = inX && Math.abs(myFlip - p[1]) <= 3.5;

			if (directHit || flipHit) {
				treeSel = i;
				dragGoalId = id;
				dragFlip = flipHit && !directHit;
				dragStartMx = mx;
				dragStartMy = dragFlip ? myFlip : myDirect;
				
				double[] off = treeOffsets.getOrDefault(id, new double[] { 0, 0 });
				dragStartOffX = off[0];
				dragStartOffY = off[1];

				return EventResult.HANDLED;
			}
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

	private DialogElement overlayView() {
		return switch (overlay) {
			case DETAIL -> detailDialog();
			case GOAL_EDITOR -> goalEditorDialog();
			case PROJECT_EDITOR -> projectEditorDialog();
			case TAG_EDITOR -> tagEditorDialog();
			case PROFILE -> profileDialog();
			case HELP -> helpDialog();
			case CONFIRM_DELETE -> confirmDialog();
			case NONE -> null;
		};
	}

	private void openDetail(GoalFile goal) {
		detailGoal = goal;
		overlay = Overlay.DETAIL;
	}

	private DialogElement detailDialog() {
		GoalFile goal = service.goals.getOrDefault(detailGoal.id(), detailGoal);
		List<String> lines = new ArrayList<>();

		lines.add("Project: " + service.projectName(service.goalProjectId.get(goal.id())));
		lines.add("Status: " + goal.status());
		lines.add("Assignee: " + (goal.assignedTo().name().isBlank() ? "[unknown user]" : goal.assignedTo()));
		lines.add("Due: " + (goal.dueDate() == null ? "[none]" : goal.dueDate()));
		lines.add("Tags: " + (service.tagNames(goal).isEmpty() ? "[none]" : String.join(", ", service.tagNames(goal))));
		lines.add("");
		lines.add("Description:");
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
		lines.add("Created " + goal.createdAt() + " by " + goal.createdBy());
		lines.add("Updated " + goal.updatedAt() + " by " + goal.updatedBy());

		if (!goal.statusHistory().isEmpty()) {
			lines.add("");
			lines.add("Status history:");

			for (StatusHistoryEntry h : goal.statusHistory()) {
				lines.add("  " + h.status() + " since " + h.enteredAt() + " (" + h.by() + ")");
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
		
		List<String> wrapped = wrapLines(lines, Math.max(30, dialogWidth() - 6));
		if (!wrapped.equals(detailLines)) {
			int pos = detailScroll == null ? 0 : detailScroll.state().position();
			detailLines = wrapped;
			List<Element> texts = new ArrayList<>();

			for (String line : wrapped) {
				texts.add(text(line));
			}

			detailScroll = scrollable(texts.toArray(new Element[0]));
			detailScroll.state().contentLength(texts.size()).position(pos);
		}

		Element body = panel(detailScroll.fill()).borderColor(BORDER).padding(0).fill();
		
		Element actions = row(
			clickable("[e] edit", "detail-edit", () -> openGoalEditor(goal, null)),
			text(" | ").dim(),
			clickable("[a] archive/restore", "detail-archive", () -> toggleGoalArchive(goal)),
			text(" | ").dim(),
			clickable("[<] previous status", "detail-prev", () -> moveStatus(goal, false)),
			text(" | ").dim(),
			clickable("[>] next status", "detail-next", () -> moveStatus(goal, true)),
			text(" | ").dim(),
			clickable("[d] delete", "detail-delete", () -> {
				pendingDeleteGoalId = goal.id();
				overlay = Overlay.CONFIRM_DELETE;
			}),
			text(" | ").dim(),
			clickable("[esc] close", "detail-close", this::closeOverlay)
		).spacing(0);
		activeDetailActions = actions;
		
		return styled(dialog(goal.title(), column(body, actions))
			.rounded()
			.onCancel(this::closeOverlay)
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
			}));
	}

	private DialogElement confirmDialog() {
		String what = pendingDeleteGoalId != null ? "Delete goal " + service.goalTitle(pendingDeleteGoalId) + " permanently?" : "Delete project " + service.projectName(pendingDeleteProjectId) + " and all of its goals permanently?";
		
		Element buttons = row(
			clickable("[enter] confirm", "confirm-yes", this::performConfirmedDelete),
			text(" | ").dim(),
			clickable("[esc] cancel", "confirm-no", this::cancelConfirmedDelete)
		).spacing(0);

		activeConfirmButtons = buttons;

		return styled(dialog("Confirm", text(what), buttons)
			.rounded()
			.onConfirm(this::performConfirmedDelete)
			.onCancel(this::cancelConfirmedDelete)
		);
	}

	private void performConfirmedDelete() {
		try {
			if (pendingDeleteGoalId != null) {
				service.deleteGoal(pendingDeleteGoalId);
				status = "Goal deleted.";
				detailGoal = null;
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
	}

	private void cancelConfirmedDelete() {
		pendingDeleteGoalId = null;
		pendingDeleteProjectId = null;
		overlay = detailGoal != null ? Overlay.DETAIL : Overlay.NONE;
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

		if (helpScroll == null) {
			List<Element> texts = new ArrayList<>();

			for (String line : lines) {
				texts.add(text(line));
			}

			helpScroll = scrollable(texts.toArray(new Element[0]));
		}

		return styled(dialog("Help", panel(helpScroll.fill()).borderColor(BORDER).padding(0))
			.rounded()
			.onCancel(this::closeOverlay));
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

		goalTitleInput = new TextInputState(goal == null ? "" : goal.title());
		goalDescInput = new TextAreaState(goal == null ? "" : goal.desc());
		goalStatusInput = new SelectFieldState(List.of("PENDING", "DOING", "REVIEW", "DONE"), statusIndex);
		goalProjectInput = new SelectFieldState(projectNames, projectIndex);
		goalAssignedInput = new TextInputState(goal == null ? settings.user().name() : (goal.assignedTo() == null ? "" : goal.assignedTo().name()));
		goalDueInput = new TextInputState(goal != null && goal.dueDate() != null ? goal.dueDate().toString() : "");
		goalTagsInput = new TextInputState(tags);
		goalRequiredInput = new TextInputState(required);
		goalUrlsInput = new TextInputState(urls);
		goalFilesInput = new TextInputState(files);

		editorFieldIds = new ArrayList<>();
		editorChildIds.clear();
		editorChildHeights.clear();
		List<Element> fields = new ArrayList<>();

		addEditorField(fields, editorTextField("Title", goalTitleInput, "goal-title", this::saveGoalEditor, this::cancelGoalEditor), "goal-title");
		addEditorChild(fields, text("Description").bold());
		addEditorField(fields, editorTextArea(goalDescInput, "goal-desc", this::cancelGoalEditor), "goal-desc");
		addEditorField(fields, editorSelectField("Status", goalStatusInput, "goal-status", this::saveGoalEditor, this::cancelGoalEditor), "goal-status");

		if (editingGoal == null) {
			addEditorField(fields, editorSelectField("Project", goalProjectInput, "goal-project", this::saveGoalEditor, this::cancelGoalEditor), "goal-project");
		}

		addEditorField(fields, editorTextField("Assigned to", goalAssignedInput, "goal-assigned", this::saveGoalEditor, this::cancelGoalEditor), "goal-assigned");
		addEditorField(fields, editorTextField("Due date", goalDueInput, "goal-due", this::saveGoalEditor, this::cancelGoalEditor), "goal-due");
		addEditorField(fields, editorTextField("Tags (comma-separated, order = priority)", goalTagsInput, "goal-tags", this::saveGoalEditor, this::cancelGoalEditor), "goal-tags");
		addEditorField(fields, editorTextField("Subgoals (comma-separated)", goalRequiredInput, "goal-required", this::saveGoalEditor, this::cancelGoalEditor), "goal-required");
		addEditorField(fields, editorTextField("URLs (semicolon-separated)", goalUrlsInput, "goal-urls", this::saveGoalEditor, this::cancelGoalEditor), "goal-urls");
		addEditorField(fields, editorTextField("Files (semicolon-separated, relative to source)", goalFilesInput, "goal-files", this::saveGoalEditor, this::cancelGoalEditor), "goal-files");

		editorScroll = scrollable(fields.toArray(new Element[0]));

		overlay = Overlay.GOAL_EDITOR;
	}

	private void addEditorChild(List<Element> fields, Element child) {
		editorChildHeights.add(child.constraint() instanceof Constraint.Length length ? length.value() : 1);
		fields.add(child);
	}

	private void addEditorField(List<Element> fields, Element field, String id) {
		editorChildIds.put(id, fields.size());
		editorFieldIds.add(id);
		addEditorChild(fields, field);
	}

	private void cancelGoalEditor() {
		if (editingGoal != null) {
			detailGoal = editingGoal;
			overlay = Overlay.DETAIL;
		} else {
			overlay = Overlay.NONE;
		}
	}

	private FormFieldElement editorTextField(String label, TextInputState state, String id, Runnable submit, Runnable cancel) {
		FormFieldElement field = formField(label, state)
			.id(id)
			.length(3)
			.labelWidth(18)
			.rounded()
			.borderColor(BORDER)
			.focusedBorderColor(FOCUS_COLOR)
			.onSubmit(submit)
			.onKeyEvent(e -> handleEditorNavKey(e, cancel));
		field.onMouseEvent(e -> {
			if (e.isPress() && e.isLeftButton()) {
				focus(id);

				Rect a = field.renderedArea();

				if (a != null && !a.isEmpty()) {
					int target = Math.clamp(e.x() - a.x() - 19, 0, state.text().length());
					state.moveCursorToStart();

					for (int i = 0; i < target; i++) {
						state.moveCursorRight();
					}
				}

				return EventResult.HANDLED;
			}

			return EventResult.UNHANDLED;
		});
		
		return field;
	}

	private FormFieldElement editorSelectField(String label, SelectFieldState state, String id, Runnable submit, Runnable cancel) {
		return formField(label, state)
			.id(id)
			.length(3)
			.labelWidth(18)
			.rounded()
			.borderColor(BORDER)
			.focusedBorderColor(FOCUS_COLOR)
			.onSubmit(submit)
			.onMouseEvent(e -> {
				if (e.isPress() && e.isLeftButton()) {
					focus(id);

					state.selectNext();
					return EventResult.HANDLED;
				}

				return EventResult.UNHANDLED;
			})
			.onKeyEvent(e -> handleEditorNavKey(e, cancel));
	}

	private TextAreaElement editorTextArea(TextAreaState state, String id, Runnable cancel) {
		TextAreaElement area = textArea(state)
			.id(id)
			.length(5)
			.wrapWord()
			.rounded()
			.borderColor(BORDER)
			.focusedBorderColor(FOCUS_COLOR)
			.onKeyEvent(e -> handleEditorNavKey(e, cancel));
		area.onMouseEvent(e -> {
			if (e.isPress() && e.isLeftButton()) {
				focus(id);

				Rect a = area.renderedArea();

				if (a != null && !a.isEmpty()) {
					int row = Math.clamp(e.y() - a.y() - 1, 0, Math.max(0, state.lineCount() - 1));
					state.moveCursorToStart();
					
					for (int i = 0; i < row; i++) {
						state.moveCursorDown();
					}

					state.moveCursorToLineStart();
					int col = Math.clamp(e.x() - a.x() - 1, 0, state.getLine(row).length());
					
					for (int i = 0; i < col; i++) {
						state.moveCursorRight();
					}
				}

				return EventResult.HANDLED;
			}

			return EventResult.UNHANDLED;
		});

		return area;
	}

	private EventResult handleEditorNavKey(KeyEvent e, Runnable cancel) {
		if (e.code() == KeyCode.ESCAPE) {
			cancel.run();
			return EventResult.HANDLED;
		}

		if (e.isKey(KeyCode.TAB)) {
			focusAdjacentField(!e.isFocusPrevious());
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.UP) {
			focusAdjacentField(false);
			return EventResult.HANDLED;
		}

		if (e.code() == KeyCode.DOWN) {
			focusAdjacentField(true);
			return EventResult.HANDLED;
		}

		return EventResult.UNHANDLED;
	}

	private int visiblePos(int pos, int child) {
		if (pos > child) {
			return child;
		}

		Rect area = editorScroll.renderedArea();
		int areaHeight = area == null ? 0 : area.height();
		int used = 0;

		for (int i = pos; i <= child; i++) {
			used += editorChildHeights.get(i);
		}

		while (used > areaHeight && pos < child) {
			used -= editorChildHeights.get(pos);
			pos++;
		}

		return pos;
	}

	private void focusAdjacentField(boolean next) {
		if (runner() == null || editorFieldIds.isEmpty() || editorScroll == null) {
			return;
		}

		String focused = runner().focusManager().focusedId();
		int index = editorFieldIds.indexOf(focused);
		int target = index < 0 ? 0 : (index + (next ? 1 : -1) + editorFieldIds.size()) % editorFieldIds.size();
		String targetId = editorFieldIds.get(target);
		int child = editorChildIds.getOrDefault(targetId, target);

		editorScroll.state().position(visiblePos(editorScroll.state().position(), child));
		focus(targetId);
	}

	private DialogElement goalEditorDialog() {
		return styled(dialog(editingGoal == null ? "New goal" : "Edit goal", editorScroll.fill())
			.rounded()
			.onCancel(this::cancelGoalEditor));
	}

	private void saveGoalEditor() {
		try {
			if (goalTitleInput.text().isBlank()) {
				status = "Error: Title is required";
				return;
			}

			LocalDateTime dueDate = parseDateTime(goalDueInput.text());
			Status status = Status.valueOf(goalStatusInput.selectedValue());

			List<String> tagIds = service.resolveTagIdsByName(split(goalTagsInput.text(), ","));
			List<String> requiredIds = service.resolveGoalIdsByTitle(split(goalRequiredInput.text(), ","));

			User user = user();
			List<UrlRef> urls = new ArrayList<>();
			for (String u : split(goalUrlsInput.text(), ";")) {
				urls.add(new UrlRef(u, "", null, user));
			}

			List<FileRef> files = new ArrayList<>();
			for (String f : split(goalFilesInput.text(), ";")) {
				files.add(new FileRef(f, "", null, user));
			}

			if (editingGoal == null) {
				int pIndex = goalProjectInput.selectedIndex();
				String pid = editorProjectIds.get(Math.max(0, Math.min(pIndex, editorProjectIds.size() - 1)));
				service.createGoal(pid, new GoalDraft(goalTitleInput.text(), goalDescInput.text(), status, parseAssignee(goalAssignedInput.text()), dueDate, requiredIds, tagIds, urls, files), user);
			} else {
				service.updateGoalFields(editingGoal.id(), goalTitleInput.text(), goalDescInput.text(), parseAssignee(goalAssignedInput.text()), dueDate, requiredIds, urls, files, user);
				service.setTags(editingGoal.id(), tagIds, user);
				service.setStatus(editingGoal.id(), status, user);
			}

			this.status = "Saved.";
			overlay = Overlay.NONE;
			detailGoal = editingGoal;
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private void openProjectEditor() {
		projectNameInput = new TextInputState("");
		projectDescInput = new TextAreaState("");

		editorFieldIds = new ArrayList<>();
		editorChildIds.clear();
		editorChildHeights.clear();
		List<Element> fields = new ArrayList<>();

		addEditorField(fields, editorTextField("Name", projectNameInput, "project-name", this::saveProjectEditor, this::closeOverlay), "project-name");
		addEditorChild(fields, text("Description").bold());
		addEditorField(fields, editorTextArea(projectDescInput, "project-desc", this::closeOverlay), "project-desc");

		editorScroll = scrollable(fields.toArray(new Element[0]));

		overlay = Overlay.PROJECT_EDITOR;
	}

	private void saveProjectEditor() {
		try {
			if (projectNameInput.text().isBlank()) {
				status = "Error: Name is required";
				return;
			}

			ProjectFile p = service.createProject(projectNameInput.text(), projectDescInput.text(), user());
			
			selectedProjectId = p.id();
			status = "Project created.";
			overlay = Overlay.NONE;
			saveUIPrefs();
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private DialogElement projectEditorDialog() {
		return styled(dialog("New project", editorScroll.fill())
			.rounded()
			.onCancel(this::closeOverlay));
	}

	private void openTagEditor() {
		tagNameInput = new TextInputState("");
		tagExcludesInput = new TextInputState("");

		editorFieldIds = new ArrayList<>();
		editorChildIds.clear();
		editorChildHeights.clear();
		List<Element> fields = new ArrayList<>();

		addEditorField(fields, editorTextField("Tag name", tagNameInput, "tag-name", this::saveTagEditor, this::closeOverlay), "tag-name");
		addEditorField(fields, editorTextField("Mutually exclusive with (comma tag names)", tagExcludesInput, "tag-excludes", this::saveTagEditor, this::closeOverlay), "tag-excludes");

		editorScroll = scrollable(fields.toArray(new Element[0]));

		overlay = Overlay.TAG_EDITOR;
	}

	private void saveTagEditor() {
		try {
			if (tagNameInput.text().isBlank()) {
				status = "Error: Tag name is required";
				return;
			}

			service.createTag(tagNameInput.text(), split(tagExcludesInput.text(), ","), user());

			status = "Tag created.";
			overlay = Overlay.NONE;
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private DialogElement tagEditorDialog() {
		return styled(dialog("New tag", editorScroll.fill())
			.rounded()
			.onCancel(this::closeOverlay));
	}

	private void openProfile() {
		profileUsernameInput = new TextInputState(settings.user().name());
		profileEmailInput = new TextInputState(settings.user().email());

		editorFieldIds = new ArrayList<>();
		editorChildIds.clear();
		editorChildHeights.clear();
		List<Element> fields = new ArrayList<>();

		addEditorField(fields, editorTextField("Username", profileUsernameInput, "profile-username", this::saveProfile, this::closeOverlay), "profile-username");
		addEditorField(fields, editorTextField("Email", profileEmailInput, "profile-email", this::saveProfile, this::closeOverlay), "profile-email");

		editorScroll = scrollable(fields.toArray(new Element[0]));

		overlay = Overlay.PROFILE;
	}

	private void saveProfile() {
		try {
			String name = profileUsernameInput.text().trim();
			String email = profileEmailInput.text().trim();

			if (name.isBlank() || email.isBlank()) {
				status = "Error: Username and email are required";
				return;
			}

			if (!email.contains("@")) {
				status = "Error: Invalid email";
				return;
			}

			settings = settings.withUser(new User(name, email));
			store.save(settings);

			status = "Profile saved.";
			overlay = Overlay.NONE;
		} catch (Exception e) {
			status = "Error: " + e.getMessage();
		}
	}

	private DialogElement profileDialog() {
		Element body = column(
			editorScroll.fill(),
			text("Config file: " + store.file()),
			text("Last source: " + service.root())
		).spacing(1);

		return styled(dialog("Profile - " + settings.user().name(), body)
			.rounded()
			.onCancel(this::closeOverlay));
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
				.withProjectsView(treeMode ? "Switch to Chart" : "Switch to Tree")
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
