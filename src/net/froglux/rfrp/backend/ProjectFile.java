package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;

public record ProjectFile(int formatVersion, String id, String name, String desc, OffsetDateTime createdAt, User createdBy, OffsetDateTime updatedAt, User updatedBy, OffsetDateTime archivedAt, User archivedBy) {
	public ProjectFile() {
		this(null, null, null);
	}
	
	public ProjectFile(OffsetDateTime createdAt, OffsetDateTime updatedAt, OffsetDateTime archivedAt) {
		this(1, "", "", "", createdAt, null, updatedAt, null, archivedAt, null);
	}
	
	public boolean isArchived() {
		return archivedAt != null;
	}

	public ProjectFile normalize() {
		return new ProjectFile(formatVersion, id == null ? "" : id, name == null ? "" : name, desc == null ? "" : desc, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy);
	}

	public ProjectFile withUpdatedAt(OffsetDateTime updatedAt) {
		return new ProjectFile(formatVersion, id, name, desc, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy);
	}

	public ProjectFile withUpdatedBy(User updatedBy) {
		return new ProjectFile(formatVersion, id, name, desc, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy);
	}
}
