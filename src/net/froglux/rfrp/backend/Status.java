package net.froglux.rfrp.backend;

public enum Status {
	PENDING,
	DOING,
	REVIEW,
	DONE;

	public Status next() {
		return switch (this) {
			case PENDING -> DOING;
			case DOING -> REVIEW;
			case REVIEW -> DONE;
			case DONE -> DONE;
		};
	}

	public Status prev() {
		return switch (this) {
			case PENDING -> PENDING;
			case DOING -> PENDING;
			case REVIEW -> DOING;
			case DONE -> REVIEW;
		};
	}
}
