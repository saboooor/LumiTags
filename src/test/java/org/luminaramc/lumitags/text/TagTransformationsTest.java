package org.luminaramc.lumitags.text;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.luminaramc.lumitags.LumiTags;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TagTransformationsTest {
    @Test
    @ResourceLock(Resources.LOCALE)
    void transformationsAreIndependentOfServerLocaleAndPreserveWholeCharacters() {
        var plugin = mock(LumiTags.class, CALLS_REAL_METHODS);
        var config = new YamlConfiguration();
        doReturn(config).when(plugin).getConfig();
        doReturn(mock(java.util.logging.Logger.class)).when(plugin).getLogger();
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            config.set("transformations", List.of("uppercase", "ITALIC"));
            assertEquals("§oMINI", plugin.applyTransformations("mini"));
            config.set("transformations", List.of("lowercase"));
            assertEquals("mini", plugin.applyTransformations("MINI"));
            config.set("transformations", List.of("capitalize"));
            assertEquals("Idle", plugin.applyTransformations("idle"));
            // A Deseret letter occupies two UTF-16 units.
            assertEquals("𐐀nd", plugin.applyTransformations("𐐨nd"));
        } finally {
            Locale.setDefault(original);
        }
    }
}
