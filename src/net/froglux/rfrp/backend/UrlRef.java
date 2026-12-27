package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record UrlRef(String url, String label, OffsetDateTime addedAt, User addedBy) {
	public UrlRef() {
		this("", "", null, null);
	}
}
