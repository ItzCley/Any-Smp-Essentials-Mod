package dev.anysmp.feature;

import java.util.List;

public record Feature(String id, Category category, String name, String description, List<Setting> settings) {
    public Feature(String id, Category category, String name, String description) {
        this(id, category, name, description, List.of());
    }

    /** A numeric setting shown as a slider with stepper arrows. */
    public record Setting(String key, String label, double min, double max, double step, double def, String unit) {}
}
