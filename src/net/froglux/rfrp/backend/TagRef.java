package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record TagRef(String id, OffsetDateTime addedAt, User addedBy) {
	public TagRef() {
		this("", null, null);
	}
}
