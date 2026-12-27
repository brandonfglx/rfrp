package net.froglux.rfrp.backend;

import java.util.ArrayList;
import java.util.List;

public record ActivityFile(int formatVersion, List<ActivityEntry> activity) {
	public ActivityFile() {
		this(1, new ArrayList<>());
	}

	public ActivityFile(List<ActivityEntry> activity) {
		this(1, activity);
	}
}
