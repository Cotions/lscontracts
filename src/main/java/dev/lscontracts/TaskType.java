package dev.lscontracts;

public enum TaskType {
	BLOCKS("Blocks"),
	MOBS("Mobs"),
	KILLS("Kills"),
	BOSSES("Bosses"),
	XP("XP"),
	OTHER("Task");

	public final String label;

	TaskType(String label) {
		this.label = label;
	}

	/** Guesses the type from normalised text such as "xp contract", "kill 75 mobs", "mine 500 blocks". */
	public static TaskType guess(String n) {
		if (n.contains("boss")) return BOSSES;
		if (n.contains("mob")) return MOBS;
		if (n.matches(".*\\bxp\\b.*") || n.contains("experience")) return XP;
		if (n.contains("block") || n.contains("mine ") || n.contains("break")) return BLOCKS;
		if (n.contains("kill") || n.contains("player")) return KILLS;
		return OTHER;
	}
}
