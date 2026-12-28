package net.froglux.rfrp.backend;

public record SettingsFile(User user, String lastOpenedSource, String lastTab, String dashboardSort, String selectedProjectId, String projectsView, Boolean showArchived) {
	public SettingsFile() {
		this(new User(), "", "dashboard", "DUE", "", "chart", Boolean.FALSE);
	}

	public SettingsFile {
		user = user == null ? new User() : user;
		lastOpenedSource = lastOpenedSource == null ? "" : lastOpenedSource;
		lastTab = lastTab == null ? "dashboard" : lastTab;
		dashboardSort = dashboardSort == null ? "DUE" : dashboardSort;
		selectedProjectId = selectedProjectId == null ? "" : selectedProjectId;
		projectsView = projectsView == null ? "chart" : projectsView;
		showArchived = showArchived == null ? Boolean.FALSE : showArchived;
	}

	public SettingsFile withUser(User user) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withLastOpenedSource(String lastOpenedSource) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withLastTab(String lastTab) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withDashboardSort(String dashboardSort) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withSelectedProjectId(String selectedProjectId) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withProjectsView(String projectsView) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withShowArchived(Boolean showArchived) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}
}
