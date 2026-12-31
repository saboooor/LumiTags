package org.luminaramc.lumitags.item;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.luminaramc.lumitags.LumiTags;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Accessed only on the server thread. Stores exact items, independently for each tag type. */
public final class TagItemStore implements Listener {
    public enum CommandKind { CUSTOM, PRESET }

    private final File file;
    private final YamlConfiguration data;

    public TagItemStore(LumiTags plugin) {
        this(new File(plugin.getDataFolder(), "tag-items.yml"));
    }

    TagItemStore(File file) {
        this.file = file;
        data = new YamlConfiguration();
        if (file.exists()) {
            try {
                data.load(file);
                validate();
            }
            catch (Exception error) { throw new IllegalStateException("Could not read tag item ownership", error); }
        }
    }

    /** Never silently discard an unreadable reward on the next claim or replacement. */
    private void validate() {
        if (!data.contains("players")) return;
        var players = data.getConfigurationSection("players");
        if (players == null) throw new IllegalArgumentException("Expected a players section");
        for (String id : players.getKeys(false)) {
            UUID uuid = UUID.fromString(id);
            var player = players.getConfigurationSection(id);
            if (player == null || !uuid.toString().equals(id)) {
                throw new IllegalArgumentException("Invalid player record: " + id);
            }
            for (String section : List.of("active", "commands")) {
                if (player.contains(section) && !player.isConfigurationSection(section)) {
                    throw new IllegalArgumentException("Invalid " + section + " for " + id);
                }
            }
            for (String type : List.of("prefix", "suffix")) {
                boolean active = data.contains(active(uuid, type));
                if (active && !hasActiveItem(uuid, type)) throw new IllegalArgumentException("Invalid " + type + " for " + id);
                if (commandKind(uuid, type) != null && active) {
                    throw new IllegalArgumentException("Conflicting " + type + " ownership for " + id);
                }
            }
            if (player.contains("refunds") && (!player.isList("refunds")
                    || !player.getList("refunds").stream().allMatch(ItemStack.class::isInstance))) {
                throw new IllegalArgumentException("Invalid refunds for " + id);
            }
        }
    }

    private String active(UUID uuid, String type) { return "players." + uuid + ".active." + type; }
    private String command(UUID uuid, String type) { return "players." + uuid + ".commands." + type; }
    private String refunds(UUID uuid) { return "players." + uuid + ".refunds"; }

    public boolean hasActiveItem(UUID uuid, String type) {
        return data.getItemStack(active(uuid, type)) != null;
    }

    /** Older saves did not record which permission authorized a command selection. */
    public CommandKind commandKind(UUID uuid, String type) {
        String kind = data.getString(command(uuid, type));
        return kind == null ? null : CommandKind.valueOf(kind);
    }

    public void replaceCommand(UUID uuid, String type, CommandKind kind) throws IOException {
        replace(uuid, type, null, kind);
    }

    public void replace(UUID uuid, String type, ItemStack replacement) throws IOException {
        replace(uuid, type, replacement, null);
    }

    private void replace(UUID uuid, String type, ItemStack replacement, CommandKind kind) throws IOException {
        ItemStack previous = data.getItemStack(active(uuid, type));
        List<ItemStack> queue = queue(uuid);
        if (previous != null) queue.add(previous.clone());
        var changes = new HashMap<String, Object>();
        changes.put(active(uuid, type), replacement == null ? null : replacement.clone());
        changes.put(command(uuid, type), kind == null ? null : kind.name());
        changes.put(refunds(uuid), queue);
        commit(changes);
        tryDeliver(uuid);
    }

    public void refund(UUID uuid, ItemStack item) throws IOException {
        List<ItemStack> queue = queue(uuid);
        queue.add(item.clone());
        commit(Map.of(refunds(uuid), queue));
        tryDeliver(uuid);
    }

    // Delivery is a separate transaction. Its failure must never undo committed ownership
    // or cause the caller to issue a second copy of an already queued reward.
    private void tryDeliver(UUID uuid) {
        try { deliver(uuid); }
        catch (IOException | RuntimeException error) {
            Bukkit.getLogger().log(java.util.logging.Level.SEVERE, "Could not deliver returned tag items for " + uuid, error);
        }
    }

    private List<ItemStack> queue(UUID uuid) {
        List<ItemStack> items = new ArrayList<>();
        for (Object value : data.getList(refunds(uuid), List.of())) {
            items.add(((ItemStack) value).clone());
        }
        return items;
    }

    public void deliver(UUID uuid) throws IOException {
        List<ItemStack> queue = queue(uuid);
        if (queue.isEmpty()) return;
        var player = Bukkit.getPlayer(uuid);
        if (player == null) return;
        var inventory = player.getInventory();
        ItemStack[] before = Arrays.stream(inventory.getStorageContents())
                .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);
        List<ItemStack> remaining = new ArrayList<>();
        try {
            for (ItemStack item : queue) remaining.addAll(inventory.addItem(item).values());
            commit(Map.of(refunds(uuid), remaining));
        } catch (IOException | RuntimeException error) {
            try { inventory.setStorageContents(before); }
            catch (RuntimeException restoreError) { error.addSuppressed(restoreError); }
            throw new IOException("Could not collect queued tag items", error);
        }
        if (!remaining.isEmpty()) player.sendMessage("Make inventory space and use /lumitags claim to collect returned tag items.");
    }

    /** Callers supply fresh item and queue copies, so rollback only needs the changed paths. */
    private void commit(Map<String, Object> changes) throws IOException {
        var previous = new HashMap<String, Object>();
        for (String key : changes.keySet()) previous.put(key, data.get(key));
        try {
            changes.forEach(data::set);
            save();
        } catch (IOException | RuntimeException error) {
            previous.forEach(data::set);
            throw new IOException("Could not save tag item ownership", error);
        }
    }

    private void save() throws IOException {
        Files.createDirectories(file.toPath().getParent());
        var temporary = file.toPath().resolveSibling(file.getName() + ".tmp");
        data.save(temporary.toFile());
        try {
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException error) {
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        tryDeliver(event.getPlayer().getUniqueId());
    }
}

