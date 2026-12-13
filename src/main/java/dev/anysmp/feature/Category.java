package dev.anysmp.feature;

/** Sidebar order as seen in the reference. HOME has no features of its own. */
public enum Category {
    HOME("Home"), COMBAT("Combat"), ITEMS("Items"), WORLD("World"),
    PLAYERS("Players"), STAFF("Staff"), PLUGINS("Plugins");

    public final String label;
    Category(String label) { this.label = label; }
}
