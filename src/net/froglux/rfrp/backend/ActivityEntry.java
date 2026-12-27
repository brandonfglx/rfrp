package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record ActivityEntry(OffsetDateTime at, User by, String type, String field, String oldVal, String newVal, String desc) {
	public ActivityEntry() {
		this(null, null, "", "", "", "", "");
	}
}
