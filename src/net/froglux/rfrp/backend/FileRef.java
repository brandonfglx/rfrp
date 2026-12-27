package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record FileRef(String path, String label, OffsetDateTime addedAt, User addedBy) {
	public FileRef() {
		this("", "", null, null);
	}
}
