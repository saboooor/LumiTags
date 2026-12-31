package org.luminaramc.lumitags.manager;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.data.DataMutateResult;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.PrefixNode;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.*;
import org.luminaramc.lumitags.LumiTags;
import org.luminaramc.lumitags.item.TagItemStore;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LuckPermsManagerTest {
    final UUID uuid = UUID.randomUUID();
    LumiTags plugin;
    UserManager users;
    User user;
    TagItemStore store;
    LuckPermsManager manager;
    MockedStatic<Bukkit> bukkit;
    MockedStatic<PrefixNode> prefixNodes;
    MockedStatic<net.luckperms.api.node.types.SuffixNode> suffixNodes;

    @BeforeEach void setup() {
        plugin = mock(LumiTags.class);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));
        LuckPerms luckPerms = mock(LuckPerms.class);
        users = mock(UserManager.class);
        user = mock(User.class, RETURNS_DEEP_STUBS);
        store = mock(TagItemStore.class);
        when(plugin.getLuckPerms()).thenReturn(luckPerms);
        when(luckPerms.getUserManager()).thenReturn(users);
        when(plugin.getTagItemStore()).thenReturn(store);
        when(users.loadUser(uuid)).thenReturn(CompletableFuture.completedFuture(user));
        when(user.data().toCollection()).thenReturn(List.of());
        when(user.data().add(any(Node.class))).thenReturn(DataMutateResult.SUCCESS);
        when(users.saveUser(user)).thenReturn(CompletableFuture.completedFuture(null));
        bukkit = mockStatic(Bukkit.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        when(scheduler.runTask(eq(plugin), any(Runnable.class))).thenAnswer(call -> {
            ((Runnable) call.getArgument(1)).run();
            return null;
        });
        prefixNodes = mockStatic(PrefixNode.class);
        var prefixBuilder = mock(PrefixNode.Builder.class);
        when(prefixBuilder.build()).thenReturn(mock(PrefixNode.class));
        prefixNodes.when(() -> PrefixNode.builder(anyString(), anyInt())).thenReturn(prefixBuilder);
        suffixNodes = mockStatic(net.luckperms.api.node.types.SuffixNode.class);
        var suffixBuilder = mock(net.luckperms.api.node.types.SuffixNode.Builder.class);
        when(suffixBuilder.build()).thenReturn(mock(net.luckperms.api.node.types.SuffixNode.class));
        suffixNodes.when(() -> net.luckperms.api.node.types.SuffixNode.builder(anyString(), anyInt())).thenReturn(suffixBuilder);
        manager = new LuckPermsManager(plugin);
        when(plugin.getLuckPermsManager()).thenReturn(manager);
        doCallRealMethod().when(plugin).onDisable();
    }

    @AfterEach void close() { suffixNodes.close(); prefixNodes.close(); bukkit.close(); }

    PrefixNode oldPrefix() {
        PrefixNode old = mock(PrefixNode.class);
        when(old.getPriority()).thenReturn(500);
        when(old.getType()).thenReturn(net.luckperms.api.node.NodeType.PREFIX);
        return old;
    }

    Player onlinePlayer() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.isOnline()).thenReturn(true);
        when(users.getUser(uuid)).thenReturn(user);
        return player;
    }

    @Test void presetPermissionAloneKeepsLegacyPresetPrefixesAndSuffixes() {
        Player player = onlinePlayer();
        when(player.hasPermission("lumitags.presets")).thenReturn(true);
        plugin.getConfig().set("presets.coffee.prefix", "<gold>Coffee");
        plugin.getConfig().set("presets.wave.suffix", "Wave");
        PrefixNode coffee = oldPrefix();
        when(coffee.getMetaValue()).thenReturn("<gold>Coffee");
        var wave = mock(net.luckperms.api.node.types.SuffixNode.class);
        when(wave.getPriority()).thenReturn(500);
        when(wave.getType()).thenReturn(net.luckperms.api.node.NodeType.SUFFIX);
        when(wave.getMetaValue()).thenReturn("Wave");
        when(user.data().toCollection()).thenReturn(List.of(coffee, wave));
        manager.enforceCustomTagPermission(player);
        verify(users, never()).saveUser(any());
    }

    @Test void customPermissionDoesNotRetainARevokedPreset() throws Exception {
        Player player = onlinePlayer();
        when(player.hasPermission("lumitags.use")).thenReturn(true);
        plugin.getConfig().set("presets.coffee.prefix", "<gold>Coffee");
        PrefixNode coffee = oldPrefix();
        when(coffee.getMetaValue()).thenReturn("<gold>Coffee");
        when(user.data().toCollection()).thenReturn(List.of(coffee));
        manager.enforceCustomTagPermission(player);
        verify(users).saveUser(user);
        verify(store).replace(uuid, "prefix", null);
    }

    @Test void mixedCasePresetUsesConfiguredSuffixFormattingAndWeight() throws Exception {
        plugin.getConfig().set("presets.EveningWave.suffix", "<gold>Wave");
        plugin.getConfig().set("suffix-weight", 900);
        manager.setLumiTag(uuid, "eveningwave", null);
        suffixNodes.verify(() -> net.luckperms.api.node.types.SuffixNode.builder("<gold>Wave", 900));
        verify(store).replaceCommand(uuid, "suffix", TagItemStore.CommandKind.PRESET);
        verify(plugin, never()).applyTransformations(anyString());
    }

    @Test void offlineSelectionUsesReloadedPresetPermissionEvenAfterAFormattingChange(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        doReturn(new TagItemStore(plugin)).when(plugin).getTagItemStore();
        plugin.getConfig().set("presets.coffee.prefix", "<gold>Coffee");
        manager.setLumiTag(uuid, "CoFfEe", null);
        verify(users).saveUser(user);
        clearInvocations(users);
        // Simulate a restart and an edited configuration before the recipient logs in.
        doReturn(new TagItemStore(plugin)).when(plugin).getTagItemStore();
        plugin.getConfig().set("presets.coffee.prefix", "<white>Coffee");
        plugin.getConfig().set("permissions.presets", "server.reward");
        Player player = onlinePlayer();
        when(player.hasPermission("server.reward")).thenReturn(true);
        PrefixNode coffee = oldPrefix();
        when(coffee.getMetaValue()).thenReturn("<gold>Coffee");
        when(user.data().toCollection()).thenReturn(List.of(coffee));
        manager.enforceCustomTagPermission(player);
        verify(users, never()).saveUser(any());
        when(player.hasPermission("server.reward")).thenReturn(false);
        when(player.hasPermission("lumitags.use")).thenReturn(true);
        manager.enforceCustomTagPermission(player);
        verify(users).saveUser(user);
    }

    @Test void aNewPresetWithMatchingTextCannotTurnACustomTagIntoAReward(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        doReturn(new TagItemStore(plugin)).when(plugin).getTagItemStore();
        when(plugin.applyTransformations("Coffee")).thenReturn("Coffee");
        manager.setLumiTag(uuid, "Coffee", null);
        clearInvocations(users);
        doReturn(new TagItemStore(plugin)).when(plugin).getTagItemStore();
        plugin.getConfig().set("presets.drink.prefix", "Coffee");
        Player player = onlinePlayer();
        when(player.hasPermission("lumitags.presets")).thenReturn(true);
        PrefixNode coffee = oldPrefix();
        when(coffee.getMetaValue()).thenReturn("Coffee");
        when(user.data().toCollection()).thenReturn(List.of(coffee));
        manager.enforceCustomTagPermission(player);
        verify(users).saveUser(user);
    }

    @Test void revokedPermissionRemovesExistingCustomTag() throws Exception {
        Player player = onlinePlayer();
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix));
        manager.enforceCustomTagPermission(player);
        verify(users, never()).loadUser(uuid);
        verify(users).saveUser(user);
        verify(store).replace(uuid, "prefix", null);
        verify(user.data(), never()).add(any());
    }

    @Test void configuredPermissionKeepsCustomTag() {
        Player player = onlinePlayer();
        plugin.getConfig().set("permissions.use", "server.customtag");
        when(player.hasPermission("server.customtag")).thenReturn(true);
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix));
        manager.enforceCustomTagPermission(player);
        verify(users, never()).saveUser(any());
        verify(store).commandKind(uuid, "prefix");
    }

    @Test void itemPrefixSurvivesWhileCustomSuffixIsRemoved() throws Exception {
        Player player = onlinePlayer();
        var suffix = mock(net.luckperms.api.node.types.SuffixNode.class);
        when(suffix.getPriority()).thenReturn(500);
        when(suffix.getType()).thenReturn(net.luckperms.api.node.NodeType.SUFFIX);
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix, suffix));
        when(store.hasActiveItem(uuid, "prefix")).thenReturn(true);
        manager.enforceCustomTagPermission(player);
        verify(store).replace(uuid, "suffix", null);
        verify(store, never()).replace(eq(uuid), eq("prefix"), any());
        org.mockito.ArgumentCaptor<java.util.function.Predicate<Node>> predicate =
                org.mockito.ArgumentCaptor.forClass(java.util.function.Predicate.class);
        verify(user.data()).clear(predicate.capture());
        assertFalse(predicate.getValue().test(oldPrefix()));
        assertTrue(predicate.getValue().test(suffix));
    }

    @Test void itemTagsAndOtherLuckPermsWeightsSurvive() {
        Player player = onlinePlayer();
        PrefixNode other = oldPrefix();
        when(other.getPriority()).thenReturn(100);
        when(user.data().toCollection()).thenReturn(List.of(other));
        manager.enforceCustomTagPermission(player);
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix));
        when(store.hasActiveItem(uuid, "prefix")).thenReturn(true);
        manager.enforceCustomTagPermission(player);
        verify(users, never()).saveUser(any());
    }

    @Test void permissionCheckWaitsForPendingItemSave() {
        Player player = onlinePlayer();
        CompletableFuture<Void> save = new CompletableFuture<>();
        when(users.saveUser(user)).thenReturn(save);
        var applying = manager.applyItem(uuid, false, "coffee", new ItemStack(Material.NAME_TAG));
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix));
        manager.enforceCustomTagPermission(player);
        verify(users, times(1)).saveUser(user);
        verifyNoInteractions(store);
        save.complete(null);
        applying.join();
    }

    @Test void missingUserIsRetriedOnLaterPoll() throws Exception {
        Player player = onlinePlayer();
        when(users.getUser(uuid)).thenReturn(null, user);
        PrefixNode prefix = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(prefix));
        manager.enforceCustomTagPermission(player);
        verify(users, never()).saveUser(any());
        manager.enforceCustomTagPermission(player);
        verify(store).replace(uuid, "prefix", null);
    }

    @Test void commandsCannotReplaceItemWhileItsSaveIsPending() throws Exception {
        CompletableFuture<Void> save = new CompletableFuture<>();
        when(users.saveUser(user)).thenReturn(save);
        ItemStack item = new ItemStack(Material.NAME_TAG, 3);
        var applying = manager.applyItem(uuid, false, "coffee", item);
        assertFalse(applying.isDone());
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> manager.setFormattedLumiTag(uuid, "custom").join());
        verifyNoInteractions(store);
        save.complete(null);
        applying.join();
        var returned = org.mockito.ArgumentCaptor.forClass(ItemStack.class);
        verify(store).replace(eq(uuid), eq("prefix"), returned.capture());
        assertEquals(1, returned.getValue().getAmount());
        assertEquals(3, item.getAmount());
        manager.setFormattedLumiTag(uuid, "custom").join();
        verify(store).replaceCommand(uuid, "prefix", TagItemStore.CommandKind.CUSTOM);
    }

    @Test void failedLuckPermsSaveDoesNotChangeOwnershipAndReleasesLock() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        when(users.saveUser(user)).thenReturn(CompletableFuture.failedFuture(new IOException("save failed")),
                CompletableFuture.completedFuture(null));
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> manager.applyItem(uuid, false, "coffee", new ItemStack(Material.NAME_TAG)).join());
        verifyNoInteractions(store);
        verify(user.data()).add(old);
        manager.setFormattedSuffix(uuid, "wave").join();
        assertDoesNotThrow(() -> verify(store).replaceCommand(uuid, "suffix", TagItemStore.CommandKind.CUSTOM));
    }

    @Test void failedOwnershipSaveRollsBackLuckPerms() throws Exception {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        doThrow(new IOException("disk full")).when(store).replace(eq(uuid), eq("prefix"), any(ItemStack.class));
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> manager.applyItem(uuid, false, "coffee", new ItemStack(Material.NAME_TAG)).join());
        verify(user.data()).add(old);
        verify(users, times(2)).saveUser(user);
    }

    @Test void immediateLoadFailureReturnsAFailedRedemptionAndAllowsRetry() {
        var failure = new IllegalStateException("load rejected");
        when(users.loadUser(uuid)).thenThrow(failure).thenReturn(CompletableFuture.completedFuture(user));
        var redemption = assertDoesNotThrow(() -> manager.applyItem(uuid, false, "new", new ItemStack(Material.PAPER)));
        assertTrue(redemption.isDone());
        assertSame(failure, assertThrows(CompletionException.class, redemption::join).getCause());
        verifyNoInteractions(store);
        manager.setFormattedSuffix(uuid, "next").join();
    }

    @Test void immediateSaveFailureRestoresOriginalNodeBeforeRetry() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        var failure = new IllegalStateException("save rejected");
        when(users.saveUser(user)).thenThrow(failure).thenReturn(CompletableFuture.completedFuture(null));
        var change = manager.setFormattedLumiTag(uuid, "new");
        assertTrue(change.isDone());
        assertSame(failure, assertThrows(CompletionException.class, change::join).getCause());
        verify(user.data()).add(old);
        verify(users, times(2)).saveUser(user);
        verifyNoInteractions(store);
        manager.setFormattedSuffix(uuid, "next").join();
    }

    @Test void rejectedNodeDoesNotEraseOldTagOrConsumeItem() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        when(user.data().add(any())).thenReturn(DataMutateResult.FAIL, DataMutateResult.SUCCESS);
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.NAME_TAG));
        assertTrue(applying.isCompletedExceptionally());
        verify(user.data()).add(old);
        verifyNoInteractions(store);
    }

    @Test void immediateRollbackFailurePreservesOriginalErrorAndReleasesLock() {
        var failure = new IOException("save failed");
        var rollbackFailure = new IllegalStateException("rollback rejected");
        when(users.saveUser(user)).thenReturn(CompletableFuture.failedFuture(failure))
                .thenThrow(rollbackFailure).thenReturn(CompletableFuture.completedFuture(null));
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.NAME_TAG));
        assertTrue(applying.isDone());
        var error = assertThrows(CompletionException.class, applying::join).getCause();
        assertSame(failure, error);
        assertArrayEquals(new Throwable[]{rollbackFailure}, error.getSuppressed());
        verifyNoInteractions(store);
        manager.setFormattedSuffix(uuid, "next").join();
    }

    @Test void priorityChangedDuringOfflineLoadDoesNotWriteAStaleTag() {
        var loading = new CompletableFuture<User>();
        when(users.loadUser(uuid)).thenReturn(loading);
        var change = manager.setFormattedLumiTag(uuid, "new");
        plugin.getConfig().set("prefix-weight", 700);
        loading.complete(user);
        assertTrue(change.isCompletedExceptionally());
        verify(users, never()).saveUser(any());
        verify(user.data(), never()).clear(any(java.util.function.Predicate.class));
        verifyNoInteractions(store);
        manager.setFormattedLumiTag(uuid, "retry").join();
        prefixNodes.verify(() -> PrefixNode.builder("retry", 700));
    }

    @Test void priorityChangedDuringSaveRollsBackAndKeepsLockUntilRestoreCompletes() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        var save = new CompletableFuture<Void>();
        var rollback = new CompletableFuture<Void>();
        when(users.saveUser(user)).thenReturn(save, rollback, CompletableFuture.completedFuture(null));
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.NAME_TAG));
        plugin.getConfig().set("prefix-weight", 700);
        save.complete(null);
        verify(user.data()).add(old);
        assertFalse(applying.isDone());
        assertTrue(manager.setFormattedLumiTag(uuid, "overlap").isCompletedExceptionally());
        verifyNoInteractions(store);
        rollback.complete(null);
        assertTrue(applying.isCompletedExceptionally());
        manager.setFormattedLumiTag(uuid, "retry").join();
    }

    @Test void asyncLoadAndSaveWaitForServerThreadBeforeMutationAndOwnershipCommit() throws Exception {
        var tasks = new java.util.ArrayDeque<Runnable>();
        var scheduler = Bukkit.getScheduler();
        doAnswer(call -> {
            tasks.add(call.getArgument(1));
            return null;
        }).when(scheduler).runTask(eq(plugin), any(Runnable.class));
        var loading = new CompletableFuture<User>();
        var saving = new CompletableFuture<Void>();
        when(users.loadUser(uuid)).thenReturn(loading);
        when(users.saveUser(user)).thenReturn(saving);
        var change = manager.setFormattedSuffix(uuid, "new");
        loading.complete(user);
        verify(users, never()).saveUser(any());
        tasks.remove().run();
        verify(users).saveUser(user);
        saving.complete(null);
        assertFalse(change.isDone());
        verifyNoInteractions(store);
        tasks.remove().run();
        change.join();
        verify(store).replaceCommand(uuid, "suffix", TagItemStore.CommandKind.CUSTOM);
        assertTrue(tasks.isEmpty());
    }

    @Test void disableReleasesReservationAndDiscardsQueuedLoadCallback() {
        var tasks = new java.util.ArrayDeque<Runnable>();
        var scheduler = Bukkit.getScheduler();
        doAnswer(call -> {
            tasks.add(call.getArgument(1));
            return null;
        }).when(scheduler).runTask(eq(plugin), any(Runnable.class));
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.NAME_TAG));
        assertFalse(applying.isDone());
        plugin.onDisable();
        assertTrue(applying.isCompletedExceptionally());
        tasks.remove().run();
        verify(users, never()).saveUser(any());
        verifyNoInteractions(store);
        assertTrue(manager.setFormattedLumiTag(uuid, "late").isCompletedExceptionally());
    }

    @Test void disableRestoresOriginalTagAndOrdersTheRestoreAfterThePendingSave() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        var save = new CompletableFuture<Void>();
        when(users.saveUser(user)).thenReturn(save, CompletableFuture.completedFuture(null));
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.PAPER));
        plugin.onDisable();
        plugin.onDisable();
        assertTrue(applying.isCompletedExceptionally());
        verify(user.data()).add(old);
        verify(users).saveUser(user);
        clearInvocations(Bukkit.getScheduler());
        save.complete(null);
        verify(users, times(2)).saveUser(user);
        verifyNoInteractions(store, Bukkit.getScheduler());
    }

    @Test void disableWhileRollingBackDoesNotRestoreTwice() {
        Node old = oldPrefix();
        when(user.data().toCollection()).thenReturn(List.of(old));
        var rollback = new CompletableFuture<Void>();
        when(users.saveUser(user)).thenReturn(CompletableFuture.failedFuture(new IOException("disk unavailable")), rollback);
        var applying = manager.applyItem(uuid, false, "new", new ItemStack(Material.PAPER));
        assertFalse(applying.isDone());
        plugin.onDisable();
        assertTrue(applying.isCompletedExceptionally());
        rollback.complete(null);
        verify(user.data()).add(old);
        verify(users, times(2)).saveUser(user);
        verifyNoInteractions(store);
    }

    @Test void staffReceiveOfflineSaveAndBusyErrorsWithoutRunningSuccessHooks() {
        var sender = mock(org.bukkit.command.CommandSender.class);
        when(sender.hasPermission("group.moderator")).thenReturn(true);
        var offline = mock(org.bukkit.OfflinePlayer.class);
        when(offline.getUniqueId()).thenReturn(uuid);
        when(offline.getName()).thenReturn("Steve");
        bukkit.when(() -> Bukkit.getOfflinePlayerIfCached("Steve")).thenReturn(offline);
        plugin.getConfig().set("commands.on-set", List.of("changed %player% %rank%"));
        plugin.getConfig().set("commands.on-off", List.of("removed %player%"));
        var loading = new CompletableFuture<User>();
        when(users.loadUser(uuid)).thenReturn(loading);
        var command = new org.luminaramc.lumitags.command.LumiTagCommand(plugin);
        command.onCommand(sender, null, "lumitags", new String[]{"Steve", "custom"});
        command.onCommand(sender, null, "lumitags", new String[]{"Steve", "unset"});
        verify(sender).sendMessage("Another tag change is in progress. Please try again.");
        loading.completeExceptionally(new IOException("load failed"));
        verify(sender).sendMessage("Could not change that player's tag. Please try again.");
        bukkit.verify(() -> Bukkit.dispatchCommand(any(), anyString()), never());
        verifyNoInteractions(store);
    }

    @Test void successfulOfflineChangeUsesRequestedNameWhenProfileNameIsUnavailable() {
        var sender = mock(org.bukkit.command.CommandSender.class);
        when(sender.hasPermission("group.moderator")).thenReturn(true);
        var offline = mock(org.bukkit.OfflinePlayer.class);
        when(offline.getUniqueId()).thenReturn(uuid);
        bukkit.when(() -> Bukkit.getOfflinePlayerIfCached("Steve")).thenReturn(offline);
        when(plugin.applyTransformations("custom")).thenReturn("custom");
        plugin.getConfig().set("commands.on-set", List.of("changed %player% %rank%"));
        plugin.getConfig().set("commands.on-off", List.of("removed %player%"));
        var command = new org.luminaramc.lumitags.command.LumiTagCommand(plugin);
        command.onCommand(sender, null, "lumitags", new String[]{"Steve", "custom"});
        command.onCommand(sender, null, "lumitags", new String[]{"Steve", "unset"});
        bukkit.verify(() -> Bukkit.dispatchCommand(null, "changed Steve custom"));
        bukkit.verify(() -> Bukkit.dispatchCommand(null, "removed Steve"));
    }
}

