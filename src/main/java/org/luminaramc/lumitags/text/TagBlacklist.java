package org.luminaramc.lumitags.text;

import net.kyori.adventure.text.minimessage.MiniMessage;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Compares visible custom text, ignoring formatting inserted inside blocked terms. */
public final class TagBlacklist {
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final Pattern COLORS = Pattern.compile(
            "(?i)[&§]#[0-9a-f]{6}|[&§][0-9a-fk-orx]");
    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}");

    private TagBlacklist() {}

    public static boolean isBlocked(String input, List<String> words) {
        String text = plainLetters(normalize(input));
        return words.stream().map(TagBlacklist::normalize).map(TagBlacklist::plainLetters)
                .anyMatch(word -> !word.isBlank() && text.contains(word));
    }

    /** Replaces the generated list so removed presets do not leave stale entries. */
    public static boolean generate(org.bukkit.configuration.file.FileConfiguration config) {
        if (!config.getBoolean("auto-generate-preset-blacklist", true)) return false;
        var entries = new java.util.LinkedHashSet<String>();
        var presets = config.getConfigurationSection("presets");
        if (presets != null) for (String id : presets.getKeys(false)) {
            addVariants(entries, normalize(id));
            for (String type : List.of("prefix", "suffix")) {
                String value = presets.getString(id + "." + type);
                if (value == null) continue;
                String visible = normalize(value);
                addVariants(entries, visible);
                addVariants(entries, plainLetters(visible));
            }
        }
        var generated = new java.util.ArrayList<>(entries);
        if (generated.equals(config.getStringList("generated-preset-blacklist"))) return false;
        config.set("generated-preset-blacklist", generated);
        return true;
    }

    private static void addVariants(java.util.Set<String> entries, String value) {
        if (value.isBlank()) return;
        entries.add(value);
        entries.add(value.replace('-', ' ').replace('_', ' '));
        entries.add(value.replaceAll("[\s_-]+", ""));
    }

    private static String plainLetters(String value) {
        String stylized = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
        String ascii = "abcdefghijklmnopqrstuvwxyz";
        StringBuilder result = new StringBuilder();
        for (char c : value.toCharArray()) {
            int index = stylized.indexOf(c);
            // Some presets use Cyrillic small es instead of a small-cap s.
            result.append(c == 'ѕ' ? 's' : index >= 0 ? ascii.charAt(index) : c);
        }
        return result.toString();
    }

    public static List<String> configuredWords(org.bukkit.configuration.file.FileConfiguration config) {
        var words = new java.util.ArrayList<>(config.getStringList("custom-text-blacklist"));
        if (config.getBoolean("auto-generate-preset-blacklist", true)) {
            words.addAll(config.getStringList("generated-preset-blacklist"));
        }
        return words;
    }

    private static String normalize(String input) {
        String text = Normalizer.normalize(input, Normalizer.Form.NFKC);
        text = INVISIBLE.matcher(text).replaceAll("");
        text = COLORS.matcher(text).replaceAll("");
        // Only real formatting tags disappear in chat. Literal brackets can enclose visible words.
        if (text.indexOf('<') >= 0) text = MINI_MESSAGE.stripTags(text);
        return text.toLowerCase(Locale.ROOT);
    }
}
