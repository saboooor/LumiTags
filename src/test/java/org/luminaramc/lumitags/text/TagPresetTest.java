package org.luminaramc.lumitags.text;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TagPresetTest {
    @Test void shippedRewardsResolveAndAllTheirVisibleValuesStayReserved() throws Exception {
        var config = new YamlConfiguration();
        try (var stream = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(stream);
            config.load(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
        }
        TagBlacklist.generate(config);
        var words = TagBlacklist.configuredWords(config);
        var presets = TagPreset.all(config).toList();
        assertEquals(26, presets.size());
        assertEquals(13, presets.stream().filter(TagPreset::suffix).count());
        for (var preset : presets) {
            assertEquals(preset, TagPreset.find(config, preset.id().toUpperCase(java.util.Locale.ROOT)));
            assertTrue(TagBlacklist.isBlocked(preset.id(), words), preset.id());
            assertTrue(TagBlacklist.isBlocked(preset.text(), words), preset.text());
        }
    }

    @Test void prefersExactValidIdAndReadsReloadedEntries() {
        var config = new YamlConfiguration();
        config.set("presets.Wave.suffix", "Wave symbol");
        config.set("presets.wave.prefix", "Wave word");
        assertEquals("Wave word", TagPreset.find(config, "wave").text());
        assertEquals("Wave symbol", TagPreset.find(config, "Wave").text());
        config.set("presets.wave.prefix", "  ");
        assertEquals("Wave symbol", TagPreset.find(config, "wave").text());
        config.set("presets.Wave", null);
        assertNull(TagPreset.find(config, "wave"));
    }

    @Test void onlySelectableTopLevelIdsAreOffered() {
        var config = new YamlConfiguration();
        config.set("presets.visible.prefix", "Prefix");
        config.set("presets.visible.suffix", "Suffix");
        config.set("presets.hidden.nested.prefix", "Nested");
        config.set("presets.malformed.prefix", List.of("invalid"));
        assertEquals(List.of(new TagPreset("visible", "Suffix", true, "NAME_TAG")),
                TagPreset.all(config).toList());
        assertNull(TagPreset.find(config, "hidden.nested"));
        assertNull(TagPreset.find(config, "malformed"));
        TagBlacklist.generate(config);
        assertTrue(TagBlacklist.isBlocked("Prefix", TagBlacklist.configuredWords(config)));
    }
}
