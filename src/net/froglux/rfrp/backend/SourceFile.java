package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record SourceFile(int formatVersion, String id, String name, OffsetDateTime createdAt, User createdBy) {
	public SourceFile() {
		this(null);
	}
	
	public SourceFile(OffsetDateTime createdAt) {
		this(1, "", "", createdAt, null);
	}

	public SourceFile withId(String id) {
		return new SourceFile(formatVersion, id, name, createdAt, createdBy);
	}

	public SourceFile withName(String name) {
		return new SourceFile(formatVersion, id, name, createdAt, createdBy);
	}

	public SourceFile withCreatedAt(OffsetDateTime createdAt) {
		return new SourceFile(formatVersion, id, name, createdAt, createdBy);
	}

	public SourceFile withCreatedBy(User createdBy) {
		return new SourceFile(formatVersion, id, name, createdAt, createdBy);
	}
}
