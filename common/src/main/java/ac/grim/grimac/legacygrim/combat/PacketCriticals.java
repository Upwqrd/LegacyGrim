package ac.grim.grimac.legacygrim.combat;

import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.nmsutil.Collisions;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

// Per-player state. Only the reset request may come from another thread.
public final class PacketCriticals {
    private boolean risePending, denied;
    private Vector3d risePosition;
    private boolean riseHorizontalCollision;
    private volatile boolean resetRequested;
    private long lastRefill;
    private long budget;
    private int criticalRate, criticalBurst;

    public boolean tryConsume(long now, int rate, int burst) {
        long period = 1_000_000_000L / rate;
        long capacity = period * burst;
        if (criticalRate != rate || criticalBurst != burst) {
            criticalRate = rate;
            criticalBurst = burst;
            budget = capacity;
        }
        long elapsed = now - lastRefill;
        lastRefill = now;
        if (elapsed > 0) budget += Math.min(elapsed, capacity - budget);
        if (budget < period) return false;
        budget -= period;
        return true;
    }

    public void requestReset() {
        resetRequested = true;
    }

    public boolean isDenied() {
        return denied;
    }

    public boolean isRisePending() {
        return risePending;
    }

    public WrapperPlayClientPlayerFlying risePacket() {
        return new WrapperPlayClientPlayerFlying(true, false, false, riseHorizontalCollision,
                new Location(risePosition.x, risePosition.y, risePosition.z, 0, 0));
    }

    public boolean matches(GrimPlayer player, WrapperPlayClientPlayerFlying flying) {
        if (resetRequested) {
            resetRequested = false;
            risePending = false;
        }
        boolean rise = risePending;
        risePending = false;
        LegacySettings settings = LegacySettings.get();
        if (settings.criticalRate == 0) return false;
        if (!flying.hasPositionChanged() || flying.hasRotationChanged() || flying.isOnGround()
                || player.packetStateData.lastPacketWasTeleport || !grounded(player) || !player.hasGravity
                || player.inVehicle() || player.isFlying || player.isGliding || player.isClimbing || player.isSwimming
                || player.wasTouchingWater || player.wasTouchingLava || player.packetStateData.tryingToRiptide
                || player.clientVelocity.getY() > 0 || player.compensatedEntities.hasPotionEffect(PotionTypes.LEVITATION)
                || player.compensatedEntities.hasPotionEffect(PotionTypes.SLOW_FALLING)
                || player.getSetbackTeleportUtil().shouldBlockMovement()) return false;
        Vector3d position = flying.getLocation().getPosition();
        if (position.getX() != player.x || position.getZ() != player.z) return false;
        if (rise && position.getY() == player.y) {
            if (settings.criticalOnlyStanding && player.packetStateData.knownInput.moving()) denied = true;
            return true;
        }
        if (rise || !(position.getY() >= player.y + 0.0625 && position.getY() <= player.y + 0.0626)
                || Collisions.isEmpty(player, new SimpleCollisionBox(player.boundingBox.minX, player.y - 1.0E-5, player.boundingBox.minZ,
                player.boundingBox.maxX, player.y, player.boundingBox.maxZ))
                || !Collisions.isEmpty(player, player.boundingBox.copy().expandToCoordinate(0, 0.0626, 0).expand(-Collisions.COLLISION_EPSILON))) return false;
        boolean moved = player.packetStateData.didLastMovementIncludePosition && (player.x != player.lastX || player.z != player.lastZ);
        denied = (settings.criticalOnlyStanding && (moved || player.packetStateData.knownInput.moving()))
                || !tryConsume(System.nanoTime(), settings.criticalRate, settings.criticalBurst);
        risePosition = position;
        riseHorizontalCollision = flying.isHorizontalCollision();
        risePending = true;
        return true;
    }

    private static boolean grounded(GrimPlayer player) {
        // A ground-only update after teleport can precede the next position prediction.
        // The rise still requires a solid surface directly under the player's feet.
        return player.onGround || player.lastOnGround && player.clientClaimsLastOnGround
                && player.packetStateData.packetPlayerOnGround && player.uncertaintyHandler.onGroundUncertain;
    }
}
