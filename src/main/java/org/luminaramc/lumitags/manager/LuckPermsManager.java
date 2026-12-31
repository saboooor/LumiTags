package org.luminaramc.lumitags.manager;

import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.ChatMetaNode;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.node.types.SuffixNode;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.luminaramc.lumitags.LumiTags;
import org.luminaramc.lumitags.item.TagItemStore.CommandKind;
import org.luminaramc.lumitags.text.TagPreset;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public class LuckPermsManager {
    private final LumiTags plugin;
    private final Map<UUID, Change> pending = new HashMap<>();
    private volatile boolean stopping;

    public LuckPermsManager(LumiTags plugin) { this.plugin = plugin; }

    /** Server tasks may already be cancelled when the plugin stops. Release item reservations now. */
    public void shutdown() {
        stopping = true;
        for (Change change : List.copyOf(pending.values())) change.cancel();
    }

    /** Runs on the server thread, after Bukkit has refreshed effective permissions. */
    public void enforceCustomTagPermission(Player player) {
        UUID uuid = player.getUniqueId();
        if (stopping || !player.isOnline() || pending.containsKey(uuid)) return;
        boolean custom = player.hasPermission(plugin.getConfig().getString("permissions.use", "lumitags.use"));
        boolean presets = player.hasPermission(plugin.getConfig().getString("permissions.presets", "lumitags.presets"));
        if (custom && presets) return;
        var user = plugin.getLuckPerms().getUserManager().getUser(uuid);
        if (user == null) return; // LuckPerms may still be loading a joining player.
        var nodes = user.data().toCollection();
        for (boolean suffix : new boolean[] {false, true}) {
            String type = suffix ? "suffix" : "prefix";
            var selected = nodes.stream().filter(tagNodes(suffix, priority(suffix))).toList();
            if (selected.isEmpty()) continue;
            if (plugin.getTagItemStore().hasActiveItem(uuid, type)) continue;
            CommandKind kind = plugin.getTagItemStore().commandKind(uuid, type);
            boolean preset = kind == CommandKind.PRESET || kind == null && selected.stream().allMatch(node -> legacyPreset(suffix, node));
            if (preset ? presets : custom) continue;
            // Use the same lock and rollback as commands/items. Check the other slot next poll.
            finishCommand(uuid, change(uuid, suffix, null, null, null), null, null);
            return;
        }
    }

    private boolean legacyPreset(boolean suffix, Node node) {
        if (!(node instanceof ChatMetaNode<?, ?> tag)) return false;
        return TagPreset.all(plugin.getConfig()).anyMatch(preset ->
                preset.suffix() == suffix && preset.text().equals(tag.getMetaValue()));
    }

    private int priority(boolean suffix) {
        return plugin.getConfig().getInt(suffix ? "suffix-weight" : "prefix-weight", 500);
    }

    private Predicate<Node> tagNodes(boolean suffix, int priority) {
        return suffix ? NodeType.SUFFIX.predicate(node -> node.getPriority() == priority)
                : NodeType.PREFIX.predicate(node -> node.getPriority() == priority);
    }

    public void setLumiTag(UUID uuid, String rankName, Runnable onSuccess) {
        setLumiTag(uuid, rankName, null, onSuccess);
    }

    public void setLumiTag(UUID uuid, String rankName, CommandSender sender, Runnable onSuccess) {
        var preset = TagPreset.find(plugin.getConfig(), rankName);
        var save = preset != null
                ? change(uuid, preset.suffix(), preset.text(), null, CommandKind.PRESET)
                : setFormattedLumiTag(uuid, plugin.applyTransformations(rankName));
        finishCommand(uuid, save, sender, onSuccess);
    }

    public CompletableFuture<Void> setFormattedLumiTag(UUID uuid, String prefix) {
        return change(uuid, false, prefix, null, CommandKind.CUSTOM);
    }

    public CompletableFuture<Void> setFormattedSuffix(UUID uuid, String suffix) {
        return change(uuid, true, suffix, null, CommandKind.CUSTOM);
    }

    public CompletableFuture<Void> applyItem(UUID uuid, boolean suffix, String text, ItemStack item) {
        return change(uuid, suffix, text, item, null);
    }

    public void removeLumiTag(UUID uuid, Runnable onSuccess) {
        removeLumiTag(uuid, "prefix", onSuccess);
    }

    public void removeLumiTag(UUID uuid, String type, Runnable onSuccess) {
        removeLumiTag(uuid, type, null, onSuccess);
    }

    public void removeLumiTag(UUID uuid, String type, CommandSender sender, Runnable onSuccess) {
        finishCommand(uuid, change(uuid, type.equals("suffix"), null, null, null), sender, onSuccess);
    }

    private void finishCommand(UUID uuid, CompletableFuture<Void> save, CommandSender sender, Runnable onSuccess) {
        save.whenComplete((ignored, error) -> {
            if (error == null) {
                if (onSuccess != null) onSuccess.run();
            } else if (!stopping) {
                var recipient = sender != null ? sender : Bukkit.getPlayer(uuid);
                if (error instanceof BusyException) {
                    if (recipient != null) recipient.sendMessage("Another tag change is in progress. Please try again.");
                } else {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "Could not change LumiTag for " + uuid, error);
                    if (recipient != null) recipient.sendMessage(sender == null
                            ? "Could not change your tag. Please try again."
                            : "Could not change that player's tag. Please try again.");
                }
            }
        });
    }

    private static final class BusyException extends IllegalStateException {
        BusyException() { super("A tag change is already pending"); }
    }

    /** All entry points run on the server thread; the lock covers commands and items alike. */
    private CompletableFuture<Void> change(UUID uuid, boolean suffix, String text, ItemStack sourceItem, CommandKind kind) {
        if (stopping) return CompletableFuture.failedFuture(new CancellationException("LumiTags disabled"));
        if (pending.containsKey(uuid)) {
            return CompletableFuture.failedFuture(new BusyException());
        }
        Change change;
        try {
            change = new Change(uuid, suffix, text, sourceItem, kind);
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
        pending.put(uuid, change);
        change.start();
        return change.result;
    }

    /** Keep the original nodes until both LuckPerms and the local ownership file have committed. */
    private final class Change {
        final UUID uuid;
        final boolean suffix;
        final int weight;
        final Predicate<Node> matches;
        final Node replacement;
        final ItemStack item;
        final CommandKind kind;
        final UserManager users = plugin.getLuckPerms().getUserManager();
        final CompletableFuture<Void> result = new CompletableFuture<>();
        User user;
        List<Node> previous;
        CompletableFuture<Void> write;
        boolean restoring;

        Change(UUID uuid, boolean suffix, String text, ItemStack source, CommandKind kind) {
            this.uuid = uuid;
            this.suffix = suffix;
            this.kind = kind;
            weight = priority(suffix);
            matches = tagNodes(suffix, weight);
            replacement = text == null ? null : suffix ? SuffixNode.builder(text, weight).build()
                    : PrefixNode.builder(text, weight).build();
            item = source == null ? null : source.clone();
            if (item != null) item.setAmount(1);
        }

        void start() {
            try {
                // In particular, act on a permission revocation before another asynchronous load
                // can race a permission grant, disconnect or profile change.
                User cached = users.getUser(uuid);
                if (cached != null) apply(cached, null);
                else onServer(users.loadUser(uuid), this::apply);
            } catch (RuntimeException error) {
                finish(error);
            }
        }

        void apply(User loaded, Throwable error) {
            if (error != null) {
                finish(error);
                return;
            }
            try {
                checkWeight();
                user = loaded;
                previous = user.data().toCollection().stream().filter(matches).toList();
                user.data().clear(matches);
                if (replacement != null && !user.data().add(replacement).wasSuccessful()) {
                    throw new IllegalStateException("LuckPerms rejected the new tag");
                }
                write = users.saveUser(user);
                onServer(write, this::commit);
            } catch (RuntimeException failure) {
                rollback(failure);
            }
        }

        void commit(Void ignored, Throwable error) {
            if (error != null) {
                rollback(error);
                return;
            }
            try {
                checkWeight();
                String type = suffix ? "suffix" : "prefix";
                if (kind != null) plugin.getTagItemStore().replaceCommand(uuid, type, kind);
                else plugin.getTagItemStore().replace(uuid, type, item);
            } catch (Exception failure) {
                rollback(failure);
                return;
            }
            finish(null);
        }

        void checkWeight() {
            if (priority(suffix) != weight) throw new IllegalStateException("Tag weight changed during save");
        }

        void rollback(Throwable failure) {
            if (previous == null) {
                finish(failure);
                return;
            }
            try {
                restoreNodes();
                write = users.saveUser(user);
                restoring = true;
                onServer(write, (ignored, error) -> finishRollback(failure, error));
            } catch (RuntimeException error) {
                finishRollback(failure, error);
            }
        }

        void restoreNodes() {
            user.data().clear(matches);
            for (Node node : previous) {
                if (!user.data().add(node).wasSuccessful()) {
                    throw new IllegalStateException("LuckPerms rejected the original tag");
                }
            }
        }

        void cancel() {
            var logger = plugin.getLogger();
            var reason = new CancellationException("LumiTags disabled");
            if (previous != null) {
                // The first save may still be writing. Restore the live user immediately,
                // then persist in order without blocking shutdown or scheduling Bukkit work.
                try {
                    if (!restoring) {
                        restoreNodes();
                        write = write == null ? users.saveUser(user)
                                : write.handle((ignored, error) -> null).thenCompose(ignored -> users.saveUser(user));
                    }
                    write.whenComplete((ignored, error) -> {
                        if (error != null) logger.log(java.util.logging.Level.SEVERE, "Could not restore tag for " + uuid, error);
                    });
                } catch (RuntimeException error) {
                    logger.log(java.util.logging.Level.SEVERE, "Could not restore tag for " + uuid, error);
                    reason.addSuppressed(error);
                }
            }
            finish(reason);
        }

        void finishRollback(Throwable failure, Throwable rollbackError) {
            if (rollbackError != null && rollbackError != failure) failure.addSuppressed(rollbackError);
            finish(failure);
        }

        void finish(Throwable failure) {
            pending.remove(uuid, this);
            if (failure == null) result.complete(null);
            else result.completeExceptionally(failure);
        }

        <T> void onServer(CompletableFuture<T> future, BiConsumer<T, Throwable> callback) {
            future.whenComplete((value, error) -> {
                if (stopping) return;
                Runnable task = () -> {
                    if (!stopping && !result.isDone()) callback.accept(value, error);
                };
                if (Bukkit.isPrimaryThread()) task.run();
                else Bukkit.getScheduler().runTask(plugin, task);
            });
        }
    }
}
