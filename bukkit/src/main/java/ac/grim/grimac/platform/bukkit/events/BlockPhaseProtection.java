package ac.grim.grimac.platform.bukkit.events;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.manager.config.LegacySettings;
import ac.grim.grimac.platform.api.Platform;
import ac.grim.grimac.platform.api.scheduler.TaskHandle;
import ac.grim.grimac.platform.bukkit.GrimACBukkitLoaderPlugin;
import ac.grim.grimac.platform.bukkit.entity.BukkitGrimEntity;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.math.Vector3dm;
import ac.grim.grimac.utils.nmsutil.Collisions;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import ac.grim.grimac.platform.bukkit.utils.reflection.PaperUtils;
import io.papermc.paper.event.player.PlayerFailMoveEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BlockPhaseProtection implements Listener {
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    private static final class State {
        volatile TaskHandle task;
        long teleport;
        volatile boolean pending;
    }

    public static void start() {
        if (PacketEvents.getAPI().getServerManager().getVersion().isOlderThan(ServerVersion.V_1_17)) return;
        BlockPhaseProtection protection = new BlockPhaseProtection();
        Bukkit.getPluginManager().registerEvents(protection, GrimACBukkitLoaderPlugin.LOADER);
        Bukkit.getPluginManager().registerEvents(new EmbeddedInteractionGuard(), GrimACBukkitLoaderPlugin.LOADER);
        Bukkit.getOnlinePlayers().forEach(protection::watch);
    }

    public void watch(Player player) {
        State state = new State();
        if (states.putIfAbsent(player.getUniqueId(), state) != null) return;
        state.task = GrimAPI.INSTANCE.getScheduler().getEntityScheduler().runAtFixedRate(new BukkitGrimEntity(player),
                GrimAPI.INSTANCE.getGrimPlugin(), () -> check(player, false), null, 1, 5);
        if (state.task == null) states.remove(player.getUniqueId(), state);
        else if (states.get(player.getUniqueId()) != state) state.task.cancel();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        watch(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        State state = states.remove(event.getPlayer().getUniqueId());
        if (state != null && state.task != null) state.task.cancel();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.useItemInHand() == Event.Result.DENY || event.getItem() == null || event.getItem().getType() != Material.ENDER_PEARL
                || event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !LegacySettings.get().pearlProtection) return;
        if (closeToWall(event.getPlayer(), event.getPlayer().getEyeLocation().getDirection()))
            event.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof EnderPearl pearl && pearl.getShooter() instanceof Player player
                && LegacySettings.get().pearlProtection && closeToWall(player, pearl.getVelocity())) event.setCancelled(true);
    }

    private static boolean closeToWall(Player player, Vector direction) {
        return direction.lengthSquared() > 0 && obstructions(player, player.getLocation(), direction) == 2;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        boolean pearl = event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL && LegacySettings.get().pearlProtection;
        if (!pearl && !LegacySettings.get().pushOut) return;
        Player player = event.getPlayer();
        State state = states.get(player.getUniqueId());
        if (state == null || state.pending) return;
        long teleport = ++state.teleport;
        GrimAPI.INSTANCE.getScheduler().getEntityScheduler().execute(new BukkitGrimEntity(player), GrimAPI.INSTANCE.getGrimPlugin(),
                () -> { if (state.teleport == teleport) check(player, pearl); }, null, 1);
    }

    void check(Player player, boolean pearl) {
        LegacySettings settings = LegacySettings.get();
        State state = states.get(player.getUniqueId());
        if (state == null || state.pending || !player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !(pearl ? settings.pearlProtection : settings.pushOut)) return;
        Location current = player.getLocation();
        int obstruction = obstructions(player, current);
        if (obstruction != 2) return;
        Location exit = null;
        int maxHeight = current.getWorld().getMaxHeight();
        for (int up = 1; up <= settings.pushHeight; up++) {
            double exitY = Math.floor(current.getY()) + up;
            if (exitY >= maxHeight) break;
            Location candidate = current.clone();
            candidate.setY(exitY);
            if (obstructions(player, candidate) == 0) { exit = candidate; break; }
        }
        if (exit == null) return;
        state.pending = true;
        PaperUtils.teleportAsync(player, exit).whenComplete((success, failure) -> state.pending = false);
    }

    private static boolean readable(Location location) {
        World world = location.getWorld();
        int x = location.getBlockX() >> 4, z = location.getBlockZ() >> 4;
        return world.isChunkLoaded(x, z) && (GrimAPI.INSTANCE.getPlatform() != Platform.FOLIA || Bukkit.isOwnedByCurrentRegion(world, x, z));
    }

    static int obstructions(Player player, Location location) {
        return obstructions(player, location, null);
    }

    private static int obstructions(Player player, Location location, Vector direction) {
        Location current = player.getLocation();
        BoundingBox body = player.getBoundingBox().clone().shift(location.getX() - current.getX(),
                location.getY() - current.getY(), location.getZ() - current.getZ())
                .expand(-1.0E-5);
        if (direction != null) body.expand(0.85, 0.25, 0.85, 0.85, 0.25, 0.85);
        Vector origin = direction == null ? null : player.getEyeLocation().add(0, -0.1F, 0).toVector();
        World world = location.getWorld();
        int result = 0;
        double closest = Double.POSITIVE_INFINITY;
        for (int x = (int) Math.floor(body.getMinX()); x <= Math.floor(body.getMaxX()); x++) {
            for (int z = (int) Math.floor(body.getMinZ()); z <= Math.floor(body.getMaxZ()); z++) {
                if (!readable(new Location(world, x, location.getY(), z))) return 2;
                for (int y = Math.max(world.getMinHeight(), (int) Math.floor(body.getMinY()) - 1);
                     y <= Math.min(world.getMaxHeight() - 1, Math.floor(body.getMaxY())); y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.isEmpty() || block.isLiquid() || direction != null && block.getType().hasGravity()) continue;
                    var shapes = block.getCollisionShape().getBoundingBoxes();
                    boolean solid = !block.getType().hasGravity() && shapes.size() == 1
                            && shapes.iterator().next().equals(new BoundingBox(0, 0, 0, 1, 1, 1));
                    for (BoundingBox shape : shapes) {
                        shape = shape.clone().shift(x, y, z);
                        if (!body.overlaps(shape)) continue;
                        if (direction != null) {
                            var hit = shape.expand(direction.getY() > 0 ? 0 : 0.125).rayTrace(origin, direction, 2.0);
                            if (hit == null) continue;
                            double distance = hit.getHitPosition().distanceSquared(origin);
                            if (distance > closest || distance == closest && result == 2) continue;
                            closest = distance;
                        } else if (solid) return 2;
                        result = solid ? 2 : 1;
                    }
                }
            }
        }
        return result;
    }

    @EventHandler
    public void onWebFailure(PlayerFailMoveEvent event) {
        if (!LegacySettings.get().fastWeb || event.getFailReason() != PlayerFailMoveEvent.FailReason.MOVED_WRONGLY) return;
        var grim = GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(event.getPlayer().getUniqueId());
        if (event.getPlayer().isGliding() || grim == null || grim.disableGrim || grim.noSetbackPermission
                || grim.getSetbackTeleportUtil().shouldBlockMovement()) return;
        var from = event.getFrom();
        var to = event.getTo();
        if (from.getWorld() == null || !from.getWorld().equals(to.getWorld())) return;
        var verified = grim.movementCheckRunner.getVerifiedMove();
        if (verified == null || !matches(from, verified.getFrom()) || !matches(to, verified.getTo())) return;
        var movement = new Vector3dm(to.getX() - from.getX(), to.getY() - from.getY(), to.getZ() - from.getZ());
        if (!Double.isFinite(movement.lengthSquared())
                || Math.hypot(movement.getX(), movement.getZ()) > 1.0
                || Math.abs(movement.getY()) > 1) return;
        double half = event.getPlayer().getWidth() / 2;
        var body = new SimpleCollisionBox(from.getX() - half, from.getY(), from.getZ() - half,
                from.getX() + half, from.getY() + event.getPlayer().getHeight(), from.getZ() + half);
        var destination = body.copy().offset(movement.getX(), movement.getY(), movement.getZ());
        var swept = body.copy().expandToCoordinate(movement.getX(), movement.getY(), movement.getZ());
        var boxes = new ArrayList<SimpleCollisionBox>();
        boolean web = false;
        for (int x = (int) Math.floor(swept.minX); x <= Math.floor(swept.maxX); x++)
            for (int y = Math.max(from.getWorld().getMinHeight(), (int) Math.floor(swept.minY) - 1);
                 y <= Math.min(from.getWorld().getMaxHeight() - 1, Math.floor(swept.maxY)); y++)
                for (int z = (int) Math.floor(swept.minZ); z <= Math.floor(swept.maxZ); z++) {
                    if (!from.getWorld().isChunkLoaded(x >> 4, z >> 4)
                            || GrimAPI.INSTANCE.getPlatform() == Platform.FOLIA
                            && !Bukkit.isOwnedByCurrentRegion(from.getWorld(), x >> 4, z >> 4)) return;
                    var block = from.getWorld().getBlockAt(x, y, z);
                    if (block.getType() == Material.COBWEB) {
                        var webBox = new SimpleCollisionBox(x, y, z);
                        web |= webBox.isIntersected(body) || webBox.isIntersected(destination);
                    }
                    for (var box : block.getCollisionShape().getBoundingBoxes())
                        boxes.add(new SimpleCollisionBox(box.getMinX() + x, box.getMinY() + y, box.getMinZ() + z,
                                box.getMaxX() + x, box.getMaxY() + y, box.getMaxZ() + z));
                }
        var order = Math.abs(movement.getX()) < Math.abs(movement.getZ())
                ? List.of(Collisions.Axis.Y, Collisions.Axis.Z, Collisions.Axis.X)
                : List.of(Collisions.Axis.Y, Collisions.Axis.X, Collisions.Axis.Z);
        if (web && Collisions.collideBoundingBoxLegacy(movement, body, boxes, order).distanceSquared(movement) < 1e-12) {
            event.setAllowed(true);
            event.setLogWarning(false);
        }
    }

    private static boolean matches(Location location, com.github.retrooper.packetevents.util.Vector3d position) {
        return Math.abs(location.getX() - position.x) < 1e-6
                && Math.abs(location.getY() - position.y) < 1e-6
                && Math.abs(location.getZ() - position.z) < 1e-6;
    }
}
