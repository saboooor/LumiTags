package org.luminaramc.lumitags.text;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TagBlacklistTest {
    @Test void generatesRefreshesAndDisablesPresetBlacklist() {
        var config = new org.bukkit.configuration.file.YamlConfiguration();
        config.set("custom-text-blacklist", List.of("manual"));
        config.set("presets.cherry-blossom.prefix", "<red>ᴄʜᴇʀʀʏ ʙʟᴏѕѕᴏᴍ</red>");
        config.set("presets.wave.suffix", "🌊");
        assertTrue(TagBlacklist.generate(config));
        var words = TagBlacklist.configuredWords(config);
        for (String input : List.of("cherry-blossom", "cherry blossom", "cherryblossom",
                "ᴄʜᴇʀʀʏ ʙʟᴏѕѕᴏᴍ", "🌊", "wave", "manual")) {
            assertTrue(TagBlacklist.isBlocked(input, words), input);
        }
        assertFalse(TagBlacklist.generate(config));
        config.set("presets.cherry-blossom", null);
        assertTrue(TagBlacklist.generate(config));
        assertFalse(TagBlacklist.isBlocked("cherry blossom", TagBlacklist.configuredWords(config)));
        assertEquals(List.of("manual"), config.getStringList("custom-text-blacklist"));
        config.set("auto-generate-preset-blacklist", false);
        assertFalse(TagBlacklist.generate(config));
        assertEquals(List.of("manual"), TagBlacklist.configuredWords(config));
    }

    @Test void detectsTermsAcrossFormatting() {
        for (String input : List.of("BLOCKEDWORD", "blocked&cword", "blocked§lword",
                "blocked<gradient:#ff0000:#ffffff>word</gradient>",
                "blocked&#abcdefword", "blocked§x§a§b§c§d§e§fword",
                "blocked&x&a&b&c&d&e&fword", "blocked\u200bword", "ｂｌｏｃｋｅｄｗｏｒｄ",
                "a blockedword here")) {
            assertTrue(TagBlacklist.isBlocked(input, List.of("blockedword")), input);
        }
    }

    @Test void allowsCleanTextAndIgnoresEmptyEntries() {
        assertFalse(TagBlacklist.isBlocked("friendly", List.of("blockedword", "", " ", "<red>")));
        assertFalse(TagBlacklist.isBlocked("anything", List.of()));
        assertTrue(TagBlacklist.isBlocked("blocked <red>phrase", List.of("blocked phrase")));
    }

    @Test void literalBracketsAndMixedSmallCapsCannotHideVisibleBlockedText() {
        assertTrue(TagBlacklist.isBlocked("<blockedword>", List.of("blockedword")));
        assertTrue(TagBlacklist.isBlocked("a < blockedword > b", List.of("blockedword")));
        assertTrue(TagBlacklist.isBlocked("coꜰꜰee", List.of("coffee")));
        assertFalse(TagBlacklist.isBlocked("left < right > end", List.of("left  end")));
    }
}
