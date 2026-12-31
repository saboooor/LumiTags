package org.luminaramc.lumitags.text;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TagPresetTest {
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
