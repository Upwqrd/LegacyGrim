package ac.grim.grimac.legacygrim.movement;

import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.VectorData;
import ac.grim.grimac.utils.nmsutil.StuckSpeed;

import java.util.List;

public final class FastWebAllowance {
    private FastWebAllowance() {
    }

    public static void addCandidates(GrimPlayer player, List<VectorData> candidates) {
        LegacySettings settings = LegacySettings.get();
        if (!settings.fastWeb || player.inVehicle() || player.isFlying || player.wasFlying || player.isGliding || player.wasGliding
                || player.isClimbing || player.isSwimming || player.wasTouchingWater || player.wasTouchingLava
                || player.packetStateData.tryingToRiptide || player.packetStateData.lastPacketWasTeleport) return;

        boolean alreadyInWeb = StuckSpeed.isCobweb(player.stuckSpeedMultiplier);
        int originalCount = candidates.size();
        for (int i = 0; i < originalCount; i++) {
            VectorData source = candidates.get(i);
            var stuck = source.stuckSpeedMultiplier;
            if (!StuckSpeed.isCobweb(stuck) || source.isZeroPointZeroThree() || source.isTrident()
                    || source.isSwimHop() || source.isKnockback() || source.isExplosion()) continue;

            // Scale each axis from the same pre-web motion, keeping the original candidate for vanilla movement.
            double horizontalScale = settings.webMultiplier / stuck.getX();
            double vanillaY = source.vector.getY();
            double fastY = fastVertical(vanillaY, player.actualMovement.getY(), stuck.getY(), alreadyInWeb, settings);
            boolean horizontal = horizontalScale > 1 && (source.vector.getX() != 0 || source.vector.getZ() != 0);
            boolean vertical = fastY != vanillaY;
            if (horizontal) addScaled(candidates, source, horizontalScale, vanillaY);
            if (vertical) addScaled(candidates, source, 1, fastY);
            if (horizontal && vertical) addScaled(candidates, source, horizontalScale, fastY);
        }
    }

    private static double fastVertical(double vanillaY, double requestedY, double slowdown, boolean alreadyInWeb, LegacySettings settings) {
        if (vanillaY == 0 || !Double.isFinite(requestedY)) return vanillaY;
        if (settings.webVertical == 0) return vanillaY;
        double scaledY = vanillaY * (settings.webMultiplier / slowdown);
        if (vanillaY > 0) {
            double fastestRise = alreadyInWeb ? Math.min(settings.webVertical, scaledY) : scaledY;
            return Math.max(vanillaY, Math.min(fastestRise, requestedY));
        }

        double fastestFall = alreadyInWeb ? -settings.webVertical : scaledY;
        return Math.min(vanillaY, Math.max(fastestFall, requestedY));
    }

    private static void addScaled(List<VectorData> candidates, VectorData source, double horizontal, double y) {
        var movement = source.vector.clone().multiply(horizontal, 1, horizontal).setY(y);
        candidates.add(source.returnNewModified(movement, VectorData.VectorType.FastWeb));
    }
}
