package net.froglux.rfrp.backend;

public record User(String name, String email) {
	public User() {
		this("", "");
	}

	public User withName(String name) {
		return new User(name, email);
	}

	public User withEmail(String email) {
		return new User(name, email);
	}
}
