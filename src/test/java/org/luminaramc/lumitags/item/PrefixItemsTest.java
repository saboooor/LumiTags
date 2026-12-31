package org.luminaramc.lumitags.item;

import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.luminaramc.lumitags.LumiTags;
import org.luminaramc.lumitags.manager.LuckPermsManager;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.mockito.Mockito.*;

class PrefixItemsTest {
    final UUID uuid = UUID.randomUUID();
    final LumiTags plugin = mock(LumiTags.class);
    final LuckPermsManager manager = mock(LuckPermsManager.class);
    final TagItemStore store = mock(TagItemStore.class);
    final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    final Player player = mock(Player.class);
    final PlayerInventory inventory = mock(PlayerInventory.class);
    final PlayerInteractEvent click = mock(PlayerInteractEvent.class);
    final ItemStack stack = mock(ItemStack.class);
    final ItemStack consumed = mock(ItemStack.class);
    final CompletableFuture<Void> saving = new CompletableFuture<>();
    PrefixItems items;

    @BeforeEach void setup() {
        var server = mock(Server.class);
        when(plugin.getName()).thenReturn("LumiTags");
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));
        when(plugin.getLuckPermsManager()).thenReturn(manager);
        when(plugin.getTagItemStore()).thenReturn(store);
        when(server.getScheduler()).thenReturn(scheduler);
        when(server.getPlayer(uuid)).thenReturn(player);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItem(EquipmentSlot.OFF_HAND)).thenReturn(stack);
        when(click.getPlayer()).thenReturn(player);
        when(click.getAction()).thenReturn(Action.RIGHT_CLICK_AIR);
        when(click.getHand()).thenReturn(EquipmentSlot.OFF_HAND);
        when(click.getItem()).thenReturn(stack);
        when(stack.getAmount()).thenReturn(1);
        when(stack.clone()).thenReturn(consumed);
        when(stack.hasItemMeta()).thenReturn(true);
        when(stack.isSimilar(stack)).thenReturn(true);
        var meta = mock(ItemMeta.class, RETURNS_DEEP_STUBS);
        when(stack.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer().get(new NamespacedKey(plugin, "prefix"), PersistentDataType.STRING))
                .thenReturn("Wave");
        when(meta.getPersistentDataContainer().get(new NamespacedKey(plugin, "tag_type"), PersistentDataType.STRING))
                .thenReturn("suffix");
        when(manager.applyItem(uuid, true, "Wave", consumed)).thenReturn(saving);
        items = new PrefixItems(plugin);
    }

    @Test void failedRedemptionRefundsExactlyOnceWithoutAnotherServerTick() throws Exception {
        items.onApply(click);
        items.onApply(click);
        verify(manager).applyItem(uuid, true, "Wave", consumed);
        verifyNoInteractions(store);
        saving.completeExceptionally(new IllegalStateException("plugin stopping"));
        verify(store).refund(uuid, consumed);
        verifyNoInteractions(scheduler);
        verify(inventory).setItem(EquipmentSlot.OFF_HAND, null);
    }

    @Test void staleClickDoesNotReplaceTheItemNowInTheHand() {
        when(inventory.getItem(EquipmentSlot.OFF_HAND)).thenReturn(mock(ItemStack.class));
        items.onApply(click);
        verify(click).setCancelled(true);
        verify(inventory, never()).setItem(eq(EquipmentSlot.OFF_HAND), any());
        verifyNoInteractions(manager, store);
    }

    @Test void mixedCasePresetItemPreservesConfiguredMaterialTextAndSlot() {
        var config = new org.bukkit.configuration.file.YamlConfiguration();
        config.set("presets.EveningWave.suffix", "<gold>Wave");
        config.set("presets.EveningWave.material", "PAPER");
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.applyTransformations(anyString())).thenReturn("custom");
        when(plugin.colorize(anyString())).thenAnswer(call -> call.getArgument(0));
        var meta = mock(ItemMeta.class, RETURNS_DEEP_STUBS);
        var materials = new java.util.ArrayList<org.bukkit.Material>();
        try (var construction = mockConstruction(ItemStack.class, (item, context) -> {
            materials.add((org.bukkit.Material) context.arguments().getFirst());
            when(item.getItemMeta()).thenReturn(meta);
        })) {
            items.create("eveningWAVE");
            org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(org.bukkit.Material.PAPER), materials);
            verify(construction.constructed().getFirst()).setItemMeta(meta);
            verify(meta.getPersistentDataContainer()).set(new NamespacedKey(plugin, "prefix"), PersistentDataType.STRING, "<gold>Wave");
            verify(meta.getPersistentDataContainer()).set(new NamespacedKey(plugin, "tag_type"), PersistentDataType.STRING, "suffix");
        }
    }

    @Test void stackedRedemptionUsesCurrentCountAndReportsSuccessToReconnectedPlayer() {
        var held = mock(ItemStack.class);
        var remaining = mock(ItemStack.class);
        when(inventory.getItem(EquipmentSlot.OFF_HAND)).thenReturn(held);
        when(held.isSimilar(stack)).thenReturn(true);
        when(held.getAmount()).thenReturn(5);
        when(held.clone()).thenReturn(consumed, remaining);
        var config = new org.bukkit.configuration.file.YamlConfiguration();
        config.set("commands.on-set", java.util.List.of("changed %player% %rank%"));
        when(plugin.getConfig()).thenReturn(config);
        items.onApply(click);
        verify(consumed).setAmount(1);
        verify(remaining).setAmount(4);
        verify(inventory).setItem(EquipmentSlot.OFF_HAND, remaining);
        var current = mock(Player.class);
        when(current.getName()).thenReturn("Steve");
        when(plugin.getServer().getPlayer(uuid)).thenReturn(current);
        saving.complete(null);
        verify(current).sendMessage("Your suffix has been applied.");
        verify(player, never()).sendMessage(anyString());
        verify(plugin.getServer()).dispatchCommand(null, "changed Steve Wave");
        verifyNoInteractions(store, scheduler);
    }

    @Test void customTagContainingAnAngleBracketStillDisplaysLegacyFormatting() {
        var config = new org.bukkit.configuration.file.YamlConfiguration();
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.applyTransformations("A < B")).thenReturn("§lᴀ < ʙ");
        when(plugin.colorize(anyString())).thenAnswer(call -> call.getArgument(0));
        var meta = mock(ItemMeta.class, RETURNS_DEEP_STUBS);
        try (var ignored = mockConstruction(ItemStack.class, (item, context) -> when(item.getItemMeta()).thenReturn(meta))) {
            items.create("A < B");
            verify(meta).displayName(net.kyori.adventure.text.Component.text("ᴀ < ʙ")
                    .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD));
            verify(meta.getPersistentDataContainer()).set(new NamespacedKey(plugin, "prefix"), PersistentDataType.STRING, "§lᴀ < ʙ");
        }
    }
}
