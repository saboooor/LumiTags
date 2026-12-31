package org.luminaramc.lumitags.text;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Objects;
import java.util.stream.Stream;

/** A configured reward, resolved from the current configuration on each command. */
public record TagPreset(String id, String text, boolean suffix, String material) {
    public static TagPreset find(ConfigurationSection config, String input) {
        var presets = config.getConfigurationSection("presets");
        if (presets == null) return null;
        var ids = presets.getKeys(false);
        if (ids.contains(input)) {
            var exact = read(presets, input);
            if (exact != null) return exact;
        }
        return ids.stream().filter(input::equalsIgnoreCase).map(id -> read(presets, id))
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    public static Stream<TagPreset> all(ConfigurationSection config) {
        var presets = config.getConfigurationSection("presets");
        if (presets == null) return Stream.empty();
        return presets.getKeys(false).stream().map(id -> read(presets, id)).filter(Objects::nonNull);
    }

    private static TagPreset read(ConfigurationSection presets, String id) {
        var section = presets.getConfigurationSection(id);
        if (section == null) return null;
        String suffix = section.isString("suffix") ? section.getString("suffix") : null;
        boolean useSuffix = suffix != null && !suffix.isBlank();
        String text = useSuffix ? suffix : section.isString("prefix") ? section.getString("prefix") : null;
        if (text == null || text.isBlank()) return null;
        return new TagPreset(id, text, useSuffix, section.getString("material", "NAME_TAG"));
    }
}
