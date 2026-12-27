package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record StatusHistoryEntry(Status status, OffsetDateTime enteredAt, User by) {
	public StatusHistoryEntry() {
		this(Status.PENDING, null, null);
	}
}
