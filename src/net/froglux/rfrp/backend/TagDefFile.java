package net.froglux.rfrp.backend;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public record TagDefFile(int formatVersion, String id, String name, List<String> excludes, OffsetDateTime createdAt, User createdBy) {
	public TagDefFile() {
		this(new ArrayList<>(), null);
	}

	public TagDefFile(List<String> excludes, OffsetDateTime createdAt) {
		this(1, "", "", excludes, createdAt, null);
	}

	public TagDefFile withExcludes(List<String> excludes) {
		return new TagDefFile(formatVersion, id, name, excludes, createdAt, createdBy);
	}
}
