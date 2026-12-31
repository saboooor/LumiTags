package org.luminaramc.lumitags.command;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.luminaramc.lumitags.LumiTags;
import org.luminaramc.lumitags.manager.LuckPermsManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LumiTagCommandTest {
    @Test void staffCanSetAndUnsetCachedOfflinePlayers() {
        LumiTags plugin = mock(LumiTags.class);
        var config = new YamlConfiguration();
        config.set("commands.on-set", java.util.List.of("changed %player% %rank%"));
        config.set("commands.on-off", java.util.List.of("removed %player%"));
        when(plugin.getConfig()).thenReturn(config);
        var sender = mock(org.bukkit.command.CommandSender.class);
        when(sender.hasPermission("group.moderator")).thenReturn(true);
        var target = mock(org.bukkit.OfflinePlayer.class);
        var uuid = java.util.UUID.randomUUID();
        when(target.getUniqueId()).thenReturn(uuid);
        when(target.getName()).thenReturn("Steve");
        var manager = mock(LuckPermsManager.class);
        when(plugin.getLuckPermsManager()).thenReturn(manager);
        doAnswer(call -> { ((Runnable) call.getArgument(3)).run(); return null; })
                .when(manager).setLumiTag(eq(uuid), anyString(), eq(sender), any());
        doAnswer(call -> { ((Runnable) call.getArgument(3)).run(); return null; })
                .when(manager).removeLumiTag(eq(uuid), anyString(), eq(sender), any());
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayerIfCached("Steve")).thenReturn(target);
            var command = new LumiTagCommand(plugin);
            command.onCommand(sender, null, "lumitags", new String[]{"Steve", "custom"});
            verify(manager).setLumiTag(eq(uuid), eq("custom"), eq(sender), any());
            command.onCommand(sender, null, "lumitags", new String[]{"Steve", "unset"});
            verify(manager).removeLumiTag(eq(uuid), eq("prefix"), eq(sender), any());
            command.onCommand(sender, null, "lumitags", new String[]{"Steve", "unset", "suffix"});
            verify(manager).removeLumiTag(eq(uuid), eq("suffix"), eq(sender), any());
            bukkit.verify(() -> org.bukkit.Bukkit.dispatchCommand(null, "changed Steve custom"));
            bukkit.verify(() -> org.bukkit.Bukkit.dispatchCommand(null, "removed Steve"), times(2));
            clearInvocations(manager);
            command.onCommand(sender, null, "lumitags", new String[]{"Unknown", "custom"});
            verifyNoInteractions(manager);
            when(sender.hasPermission("group.moderator")).thenReturn(false);
            command.onCommand(sender, null, "lumitags", new String[]{"Steve", "custom"});
            verifyNoInteractions(manager);
        }
    }

    @Test void presetAccessIsIndependentOfCustomTextAccess() {
        for (boolean presetAccess : new boolean[]{false, true}) {
            LumiTags plugin = mock(LumiTags.class);
            Player player = mock(Player.class);
            LuckPermsManager manager = mock(LuckPermsManager.class);
            var config = new YamlConfiguration();
            config.set("presets.coffee.prefix", "Coffee");
            config.set("presets.wave.suffix", "Wave");
            when(plugin.getConfig()).thenReturn(config);
            when(plugin.getLuckPermsManager()).thenReturn(manager);
            when(player.hasPermission("lumitags.use")).thenReturn(!presetAccess);
            when(player.hasPermission("lumitags.presets")).thenReturn(presetAccess);
            var command = new LumiTagCommand(plugin);
            for (String input : new String[]{"CoFfEe", "wave", "custom"}) {
                command.onCommand(player, null, "lumitags", new String[]{"set", input});
                if (input.equals("custom") != presetAccess) {
                    verify(manager).setLumiTag(eq(player.getUniqueId()), eq(input), any());
                } else {
                    verifyNoInteractions(manager);
                }
                clearInvocations(manager);
            }
            assertEquals(presetAccess ? java.util.List.of("coffee", "wave") : java.util.List.of(),
                    command.onTabComplete(player, null, "lumitags", new String[]{"set", ""}));
        }
    }

    @Test void suggestedMixedCasePresetsStaySelectableAndExemptFromTheBlacklistAfterReload() {
        var plugin = mock(LumiTags.class);
        var player = mock(Player.class);
        var manager = mock(LuckPermsManager.class);
        var config = new YamlConfiguration();
        config.set("presets.EveningWave.suffix", "<gold>Wave");
        config.set("presets.Empty.material", "PAPER");
        org.luminaramc.lumitags.text.TagBlacklist.generate(config);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getLuckPermsManager()).thenReturn(manager);
        when(player.hasPermission("lumitags.presets")).thenReturn(true);
        var command = new LumiTagCommand(plugin);
        command.onCommand(player, null, "lumitags", new String[]{"set", "EVENINGWAVE"});
        verify(manager).setLumiTag(eq(player.getUniqueId()), eq("EVENINGWAVE"), any());
        assertEquals(java.util.List.of("EveningWave"),
                command.onTabComplete(player, null, "lumitags", new String[]{"set", "e"}));
        clearInvocations(manager);
        config.set("presets.EveningWave", null);
        org.luminaramc.lumitags.text.TagBlacklist.generate(config);
        command.onCommand(player, null, "lumitags", new String[]{"set", "EveningWave"});
        verifyNoInteractions(manager);
        assertTrue(command.onTabComplete(player, null, "lumitags", new String[]{"set", "e"}).isEmpty());
    }
}
