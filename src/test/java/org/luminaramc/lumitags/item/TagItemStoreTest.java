package org.luminaramc.lumitags.item;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.UnsafeValues;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TagItemStoreTest {
    @TempDir Path directory;
    final UUID uuid = UUID.randomUUID();
    MockedStatic<Bukkit> bukkit;
    File file;

    @BeforeEach void setup() {
        bukkit = mockStatic(Bukkit.class);
        UnsafeValues unsafe = mock(UnsafeValues.class);
        ItemFactory factory = mock(ItemFactory.class);
        org.bukkit.Server server = mock(org.bukkit.Server.class);
        when(server.getItemFactory()).thenReturn(factory);
        when(factory.ensureServerConversions(any(ItemStack.class))).thenAnswer(call -> call.getArgument(0));
        bukkit.when(Bukkit::getServer).thenReturn(server);
        bukkit.when(Bukkit::getLogger).thenReturn(mock(java.util.logging.Logger.class));
        bukkit.when(Bukkit::getUnsafe).thenReturn(unsafe);
        bukkit.when(Bukkit::getItemFactory).thenReturn(factory);
        when(unsafe.getDataVersion()).thenReturn(3700);
        when(unsafe.getMaterial(anyString(), anyInt())).thenAnswer(call -> Material.valueOf(call.getArgument(0)));
        when(factory.equals(null, null)).thenReturn(true);
        file = directory.resolve("tag-items.yml").toFile();
    }

    @AfterEach void close() { bukkit.close(); }
    ItemStack item(Material material) { return new ItemStack(material); }
    YamlConfiguration saved() { return YamlConfiguration.loadConfiguration(file); }
    String active(String type) { return "players." + uuid + ".active." + type; }
    String refunds() { return "players." + uuid + ".refunds"; }

    PlayerInventory onlineInventory() {
        Player player = mock(Player.class);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getStorageContents()).thenReturn(new ItemStack[36]);
        bukkit.when(() -> Bukkit.getPlayer(uuid)).thenReturn(player);
        return inventory;
    }

    @Test void replacementAndUnsetReturnEachAppliedItemOnceAcrossRestart() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        assertEquals(0, saved().getList(refunds()).size());
        store = new TagItemStore(file);
        assertTrue(store.hasActiveItem(uuid, "prefix"));
        assertFalse(store.hasActiveItem(uuid, "suffix"));
        store.replace(uuid, "prefix", item(Material.PAPER));
        store.replace(uuid, "prefix", null);
        store.replace(uuid, "prefix", null);
        var returns = saved().getList(refunds());
        assertEquals(2, returns.size());
        assertEquals(Material.NAME_TAG, ((ItemStack) returns.get(0)).getType());
        assertEquals(Material.PAPER, ((ItemStack) returns.get(1)).getType());
        assertNull(saved().getItemStack(active("prefix")));
        assertFalse(store.hasActiveItem(uuid, "prefix"));
    }

    @Test void commandReplacementReturnsItemButDoesNotCreateAnItem() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        store.replace(uuid, "prefix", null);
        store.replace(uuid, "prefix", null);
        assertEquals(1, saved().getList(refunds()).size());
    }

    @Test void prefixAndSuffixOwnershipAreIndependent() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        store.replace(uuid, "suffix", item(Material.PAPER));
        store.replace(uuid, "suffix", null);
        assertEquals(Material.NAME_TAG, saved().getItemStack(active("prefix")).getType());
        assertEquals(1, saved().getList(refunds()).size());
    }

    @Test void commandOriginsSurviveRestartAndClearIndependentlyOnRedemptionOrUnset() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.PAPER));
        store.replaceCommand(uuid, "prefix", TagItemStore.CommandKind.CUSTOM);
        store.replaceCommand(uuid, "suffix", TagItemStore.CommandKind.PRESET);
        store = new TagItemStore(file);
        assertEquals(TagItemStore.CommandKind.CUSTOM, store.commandKind(uuid, "prefix"));
        assertEquals(TagItemStore.CommandKind.PRESET, store.commandKind(uuid, "suffix"));
        assertEquals(1, saved().getList(refunds()).size());
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        assertNull(store.commandKind(uuid, "prefix"));
        assertEquals(TagItemStore.CommandKind.PRESET, store.commandKind(uuid, "suffix"));
        store.replace(uuid, "suffix", null);
        store = new TagItemStore(file);
        assertNull(store.commandKind(uuid, "suffix"));
        assertTrue(store.hasActiveItem(uuid, "prefix"));
        assertEquals(1, saved().getList(refunds()).size());
    }

    @Test void failedWriteRestoresThePreviousCommandOriginInMemoryAndOnDisk() throws Exception {
        var store = new TagItemStore(file);
        store.replaceCommand(uuid, "prefix", TagItemStore.CommandKind.PRESET);
        Files.createDirectory(directory.resolve("tag-items.yml.tmp"));
        assertThrows(IOException.class, () -> store.replaceCommand(uuid, "prefix", TagItemStore.CommandKind.CUSTOM));
        assertEquals(TagItemStore.CommandKind.PRESET, store.commandKind(uuid, "prefix"));
        assertEquals(TagItemStore.CommandKind.PRESET, new TagItemStore(file).commandKind(uuid, "prefix"));
    }

    @Test void fullInventoryQueuesReturnUntilClaimAndDoesNotDeliverTwice() throws Exception {
        var store = new TagItemStore(file);
        store.refund(uuid, item(Material.PAPER));
        PlayerInventory inventory = onlineInventory();
        when(inventory.addItem(any(ItemStack.class))).thenAnswer(call -> new java.util.HashMap<>(Map.of(0, call.getArgument(0))));
        store.deliver(uuid);
        assertEquals(1, saved().getList(refunds()).size());
        when(inventory.addItem(any(ItemStack.class))).thenReturn(new java.util.HashMap<>());
        store.deliver(uuid);
        store.deliver(uuid);
        assertEquals(0, saved().getList(refunds()).size());
        verify(inventory, times(2)).addItem(any(ItemStack.class));
    }

    @Test void joiningWithoutReturnsDoesNotWriteOrInspectTheInventory() throws Exception {
        var store = new TagItemStore(file);
        var inventory = onlineInventory();
        store.deliver(uuid);
        verifyNoInteractions(inventory);
        assertFalse(file.exists());
    }

    @Test void interruptedBatchRestoresInventoryAndKeepsBothReturnsForRetry() throws Exception {
        var store = new TagItemStore(file);
        store.refund(uuid, item(Material.PAPER));
        store.refund(uuid, item(Material.NAME_TAG));
        var inventory = onlineInventory();
        ItemStack[] contents = new ItemStack[36];
        contents[0] = item(Material.STONE);
        when(inventory.getStorageContents()).thenReturn(contents);
        when(inventory.addItem(any(ItemStack.class))).thenAnswer(call -> {
            contents[0].setAmount(12);
            return new HashMap<>();
        }).thenThrow(new IllegalStateException("inventory unavailable")).thenReturn(new HashMap<>());
        assertThrows(IOException.class, () -> store.deliver(uuid));
        var restored = org.mockito.ArgumentCaptor.forClass(ItemStack[].class);
        verify(inventory).setStorageContents(restored.capture());
        assertEquals(1, restored.getValue()[0].getAmount());
        assertEquals(2, saved().getList(refunds()).size());
        var restarted = new TagItemStore(file);
        restarted.deliver(uuid);
        restarted.deliver(uuid);
        assertTrue(saved().getList(refunds()).isEmpty());
        verify(inventory, times(4)).addItem(any(ItemStack.class));
    }

    @Test void failedInventoryDeliveryCannotUndoACommittedReplacement() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        var inventory = onlineInventory();
        when(inventory.addItem(any(ItemStack.class))).thenThrow(new IllegalStateException("inventory unavailable"));
        assertDoesNotThrow(() -> store.replaceCommand(uuid, "prefix", TagItemStore.CommandKind.CUSTOM));
        assertFalse(store.hasActiveItem(uuid, "prefix"));
        assertEquals(TagItemStore.CommandKind.CUSTOM, new TagItemStore(file).commandKind(uuid, "prefix"));
        assertEquals(1, saved().getList(refunds()).size());
        verify(inventory).setStorageContents(any(ItemStack[].class));
    }

    @Test void refundRemainsQueuedExactlyOnceWhenTheInventoryIsUnavailable() throws Exception {
        var store = new TagItemStore(file);
        var inventory = onlineInventory();
        when(inventory.addItem(any(ItemStack.class))).thenThrow(new IllegalStateException("player left"))
                .thenReturn(new HashMap<>());
        assertDoesNotThrow(() -> store.refund(uuid, item(Material.PAPER)));
        assertEquals(1, saved().getList(refunds()).size());
        var restarted = new TagItemStore(file);
        restarted.deliver(uuid);
        restarted.deliver(uuid);
        verify(inventory, times(2)).addItem(any(ItemStack.class));
        assertTrue(saved().getList(refunds()).isEmpty());
    }

    @Test void failedClaimSaveReturnsInventoryAndQueueToTheirPreviousState() throws Exception {
        var store = new TagItemStore(file);
        store.refund(uuid, item(Material.PAPER));
        var inventory = onlineInventory();
        when(inventory.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
        Path temporary = Files.createDirectory(directory.resolve("tag-items.yml.tmp"));
        assertThrows(IOException.class, () -> store.deliver(uuid));
        verify(inventory).setStorageContents(any(ItemStack[].class));
        assertEquals(1, saved().getList(refunds()).size());
        Files.delete(temporary);
        store.deliver(uuid);
        assertTrue(saved().getList(refunds()).isEmpty());
        verify(inventory, times(2)).addItem(any(ItemStack.class));
    }

    @Test void invalidStoredItemsAndCommandKindsAreRejectedBeforeTheyCanBeLost() throws Exception {
        for (String field : java.util.List.of("refunds: [not-an-item]", "refunds: bad-list",
                "active: bad-section", "active: {prefix: bad-item}",
                "commands: {suffix: unknown}")) {
            String invalid = "players:\n  " + uuid + ":\n    " + field + "\n";
            Files.writeString(file.toPath(), invalid);
            assertThrows(IllegalStateException.class, () -> new TagItemStore(file), field);
            assertEquals(invalid, Files.readString(file.toPath()));
        }
    }

    @Test void failedOwnershipSaveRetainsOriginalItemAndDoesNotQueueRefund() throws Exception {
        var store = new TagItemStore(file);
        store.replace(uuid, "prefix", item(Material.NAME_TAG));
        Path temporary = directory.resolve("tag-items.yml.tmp");
        Files.createDirectory(temporary);
        assertThrows(IOException.class, () -> store.replace(uuid, "prefix", item(Material.PAPER)));
        Files.delete(temporary);
        store.replace(uuid, "prefix", null);
        assertEquals(1, saved().getList(refunds()).size());
        assertEquals(Material.NAME_TAG, ((ItemStack) saved().getList(refunds()).get(0)).getType());
    }

    @Test void failedRefundSaveDoesNotLeaveAnExtraRefundInMemory() throws Exception {
        var store = new TagItemStore(file);
        Path temporary = directory.resolve("tag-items.yml.tmp");
        Files.createDirectory(temporary);
        assertThrows(IOException.class, () -> store.refund(uuid, item(Material.PAPER)));
        Files.delete(temporary);
        store.refund(uuid, item(Material.PAPER));
        assertEquals(1, saved().getList(refunds()).size());
    }
}

