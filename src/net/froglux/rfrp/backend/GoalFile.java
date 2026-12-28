package net.froglux.rfrp.backend;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public record GoalFile(int formatVersion, String id, String title, String desc, Status status, User assignedTo, LocalDateTime dueDate, List<String> requiredGoalIds, OffsetDateTime createdAt, User createdBy, OffsetDateTime updatedAt, User updatedBy, OffsetDateTime archivedAt, User archivedBy, List<TagRef> tags, List<StatusHistoryEntry> statusHistory, List<UrlRef> urlRefs, List<FileRef> fileRefs) {
	public GoalFile() {
		this(1, "", "", "", Status.PENDING, null, null, new ArrayList<>(), null, null, null, null, null, null, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
	}
	
	public boolean isArchived() {
		return archivedAt != null;
	}

	public GoalFile normalize() {
		return new GoalFile(formatVersion, id == null ? "" : id, title == null ? "" : title, desc == null ? "" : desc,
			status == null ? Status.PENDING : status,
			assignedTo == null ? new User() : assignedTo, dueDate,
			requiredGoalIds == null ? new ArrayList<>() : requiredGoalIds, createdAt,
			createdBy == null ? new User() : createdBy, updatedAt,
			updatedBy == null ? new User() : updatedBy, archivedAt,
			archivedBy == null ? new User() : archivedBy,
			tags == null ? new ArrayList<>() : tags,
			statusHistory == null ? new ArrayList<>() : statusHistory,
			urlRefs == null ? new ArrayList<>() : urlRefs,
			fileRefs == null ? new ArrayList<>() : fileRefs);
	}

	public GoalFile withUpdatedAt(OffsetDateTime updatedAt) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}

	public GoalFile withUpdatedBy(User updatedBy) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}

	public GoalFile withHistory(List<StatusHistoryEntry> history) {
		List<StatusHistoryEntry> merged = new ArrayList<>(statusHistory);
		merged.addAll(history);
		Status newStatus = history.isEmpty() ? status : history.get(history.size() - 1).status();
		return new GoalFile(formatVersion, id, title, desc, newStatus, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, merged, urlRefs, fileRefs);
	}

	public GoalFile withTags(List<TagRef> tags) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}

	public GoalFile withArchivedAt(OffsetDateTime archivedAt) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}

	public GoalFile withArchivedBy(User archivedBy) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}

	public GoalFile withRequiredGoalIds(List<String> requiredGoalIds) {
		return new GoalFile(formatVersion, id, title, desc, status, assignedTo, dueDate, requiredGoalIds, createdAt, createdBy, updatedAt, updatedBy, archivedAt, archivedBy, tags, statusHistory, urlRefs, fileRefs);
	}
}
