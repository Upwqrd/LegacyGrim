package ac.grim.grimac.platform.bukkit.events;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.platform.api.Platform;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class MovingCrystalGuard implements Listener {
    private record Push(Block head, Vector direction, double start) {
        boolean moving(EnderCrystal crystal) {
            if (head.getWorld() != crystal.getWorld() || crystal.getLocation().toVector().dot(direction) <= start) return false;
            if (GrimAPI.INSTANCE.getPlatform() == Platform.FOLIA && !Bukkit.isOwnedByCurrentRegion(head)) return false;
            if (head.getType() != Material.MOVING_PISTON) return false;
            // MOVING_PISTON survives one tick after the head reaches the front face.
            var front = new BoundingBox(.4, .4, .4, .6, .6, .6).shift(direction.clone().multiply(.375));
            return !head.getCollisionShape().overlaps(front);
        }
    }

    private final Map<UUID, Push> pushes = new ConcurrentHashMap<>();
    private final Plugin plugin;
    private record Placement(UUID player, int tick) {}
    private final Map<Block, Placement> placements = new ConcurrentHashMap<>();
    private final Map<UUID, Object> cooldowns = new ConcurrentHashMap<>();

    public MovingCrystalGuard(Plugin plugin) {
        this.plugin = plugin;
    }

    private static boolean piston(Block block) {
        return block.getType() == Material.PISTON || block.getType() == Material.STICKY_PISTON;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (LegacySettings.get().pistonCooldownTicks > 0 && !cooldowns.isEmpty()
                && piston(event.getBlockPlaced()) && cooldowns.containsKey(event.getPlayer().getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remember(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (LegacySettings.get().pistonCooldownTicks == 0 || !event.canBuild() || !piston(block)) return;
        var owner = new Placement(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        placements.put(block, owner);
        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, task -> placements.remove(block, owner), 100);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!placements.isEmpty()) placements.remove(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        var settings = LegacySettings.get();
        int ticks = settings.pistonCooldownTicks;
        var owner = ticks == 0 ? null : placements.get(event.getBlock());
        if (!settings.protectMovingCrystals && owner == null) return;
        var head = event.getBlock().getRelative(event.getDirection());
        var direction = event.getDirection().getDirection();
        for (var entity : head.getWorld().getNearbyEntities(BoundingBox.of(head), e -> e instanceof EnderCrystal)) {
            if (GrimAPI.INSTANCE.getPlatform() == Platform.FOLIA && !Bukkit.isOwnedByCurrentRegion(entity)) continue;
            var id = entity.getUniqueId();
            var push = new Push(head, direction, entity.getLocation().toVector().dot(direction));
            if (owner != null) {
                entity.getScheduler().execute(plugin, () -> {
                    if (entity.getWorld() != head.getWorld() || entity.getLocation().toVector().dot(direction) <= push.start()) return;
                    Object token = new Object();
                    cooldowns.put(owner.player(), token);
                    // Region tasks run before entity tasks. Count full ticks after confirmation.
                    Bukkit.getRegionScheduler().runDelayed(plugin, head.getLocation(),
                            task -> cooldowns.remove(owner.player(), token), ticks + 1L);
                }, null, 1);
            }
            if (!settings.protectMovingCrystals) continue;
            pushes.put(id, push);
            Bukkit.getRegionScheduler().runDelayed(plugin, head.getLocation(), task -> pushes.remove(id, push), 3);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        if (!LegacySettings.get().protectMovingCrystals || !(event.getAttacked() instanceof EnderCrystal crystal)) return;
        var push = pushes.get(crystal.getUniqueId());
        if (push != null && push.moving(crystal)) event.setCancelled(true);
    }
}
