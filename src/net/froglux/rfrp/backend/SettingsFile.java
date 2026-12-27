package net.froglux.rfrp.backend;

public record SettingsFile(User user, String lastOpenedSource, String lastTab, String dashboardSort, String selectedProjectId, String projectsView, boolean showArchived) {
	public SettingsFile() {
		this(null, "", "dashboard", "DUE", "", "chart", true);
	}

	public SettingsFile withLastOpenedSource(String lastOpenedSource) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}

	public SettingsFile withUser(User user) {
		return new SettingsFile(user, lastOpenedSource, lastTab, dashboardSort, selectedProjectId, projectsView, showArchived);
	}
}
