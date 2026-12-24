package ac.grim.grimac.legacygrim.movement;

import ac.grim.grimac.api.config.ConfigManager;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.predictionengine.predictions.PredictionEngineElytra;
import ac.grim.grimac.utils.data.VectorData;
import ac.grim.grimac.utils.math.Vector3dm;
import ac.grim.grimac.utils.nmsutil.ReachUtils;
import ac.grim.grimac.utils.nmsutil.StuckSpeed;

import java.util.List;

public final class ElytraControlAllowance {
    private record Limits(boolean enabled, double horizontal, double vertical, double rise, double acceleration) { }
    private volatile Limits limits = new Limits(true, 100 / 72.0, 10 / 72.0, 10, 0.11);
    private double controlSpeed;
    private double acceptedControlSpeed;
    private int coastPackets;
    private int coastTransaction;
    private long coastStarted;
    private int controlTicks;
    private int landingTicks;
    private double landingSpeed;
    private double relaunchSpeed;
    private int relaunchTicks;
    private double startY = Double.NaN;

    public void reload(ConfigManager config) {
        limits = new Limits(config.getBooleanElse("legacygrim.elytra-control.enabled", config.getBooleanElse("elytra-control.enabled", true)),
                setting(config, "horizontal-speed-kmh", 100, 0) / 72,
                setting(config, "vertical-speed-kmh", 10, 0) / 72,
                setting(config, "max-rise-blocks", 10, -1),
                setting(config, "acceleration", 0.11, 0));
    }

    private static double setting(ConfigManager config, String key, double fallback, double minimum) {
        double value = config.getDoubleElse("legacygrim.elytra-control." + key, config.getDoubleElse("elytra-control." + key, fallback));
        return Double.isFinite(value) && (value >= 0 || value == minimum) ? value : fallback;
    }

    public boolean hasAcceptedControl() {
        return limits.enabled && acceptedControlSpeed > 0;
    }

    public void reset() {
        controlSpeed = 0;
        controlTicks = landingTicks = 0;
        acceptedControlSpeed = relaunchSpeed = 0;
        coastPackets = 0;
        relaunchTicks = 0;
        startY = Double.NaN;
    }

    public void update(boolean gliding, double y) {
        if (relaunchTicks > 0) relaunchTicks--;
        if (landingTicks > 0) landingTicks--;
        if (!gliding) {
            controlSpeed = 0;
            startY = Double.NaN;
        }
        else if (Double.isNaN(startY)) startY = y;
    }

    public void finish(GrimPlayer p, boolean accepted) {
        if (!accepted || p.inVehicle() || p.isFlying || p.wasTouchingWater || p.wasTouchingLava) {
            controlTicks = landingTicks = 0;
            acceptedControlSpeed = relaunchSpeed = 0;
            relaunchTicks = 0;
            return;
        }
        if (p.onGround) {
            if (p.verticalCollision && p.actualMovement.getY() < 0 && landingTicks > 0) {
                relaunchSpeed = landingSpeed;
                relaunchTicks = 12;
            }
            landingTicks = 0;
        } else if (p.isGliding && p.predictedVelocity.lastVector != null
                && p.predictedVelocity.lastVector.vectorType == VectorData.VectorType.ElytraControl) {
            acceptedControlSpeed = Math.min(controlSpeed, Math.hypot(p.predictedVelocity.vector.getX(), p.predictedVelocity.vector.getZ()));
            // Carry earned speed through the fall after a chest swap, once per confirmed landing.
            controlTicks++;
            landingSpeed = Math.min(0.82, acceptedControlSpeed);
            if (controlTicks >= 10 && acceptedControlSpeed >= limits.horizontal - limits.acceleration)
                landingSpeed = acceptedControlSpeed + limits.acceleration;
            landingTicks = 40;
            return;
        }
        controlTicks = 0;
        acceptedControlSpeed = 0;
    }

    public void onUnequip(GrimPlayer p, List<VectorData> candidates) {
        int buffered = coastPackets;
        coastPackets = 0;
        double priorLimit = controlSpeed;
        controlSpeed = 0;
        if (!limits.enabled || !p.wasGliding || p.lastOnGround || p.onGround || p.inVehicle() || p.isFlying
                || p.wasTouchingWater || p.wasTouchingLava || StuckSpeed.isCobweb(p.stuckSpeedMultiplier)) return;
        var previous = p.predictedVelocity;
        if (previous == null || previous.lastVector == null
                || previous.isKnockback() || previous.isExplosion() || previous.isTrident()) return;
        // The inventory prediction can precede the glide metadata by several packets.
        boolean first = previous.lastVector.vectorType == VectorData.VectorType.ElytraControl;
        if (!p.isGliding && p.trigHandler != null && p.compensatedEntities != null
                && p.compensatedEntities.self != null) {
            // Equipment and the glide flag can reach prediction on different ticks.
            Vector3dm glide = PredictionEngineElytra.getElytraMovement(p, p.clientVelocity.clone(),
                    ReachUtils.getLook(p, p.yaw, p.pitch)).multiply(0.99F, 0.98F, 0.99F);
            if (first) candidates.add(new VectorData(glide, VectorData.VectorType.Normal));
            // The final glide step can be followed by forward input before the next position update.
            if (Math.abs(glide.getY() - p.actualMovement.getY()) < 1e-6) {
                var forward = ReachUtils.getLook(p, p.yaw, 0);
                for (double input : new double[]{0.015, 0.0195}) {
                    var step = glide.clone().add(forward.clone().multiply(input * 0.98F));
                    if (step.distanceSquared(p.actualMovement) < 1e-8)
                        candidates.add(new VectorData(step, VectorData.VectorType.Normal));
                }
            }
        }
        if (!first && (!p.isGliding || previous.lastVector.vectorType != VectorData.VectorType.ElytraCoast)) return;
        Vector3dm stop = new Vector3dm(0, -0.08 * 0.98F, 0);
        if (p.actualMovement.distanceSquared(stop) < 1e-12 && Math.abs(previous.vector.getY()) < 0.001)
            candidates.add(new VectorData(stop, VectorData.VectorType.Normal));
        else if ((previous.vector.getY() == 0 || previous.vector.getY() > 0
                && previous.vector.getY() <= limits.vertical && (p.actualMovement.getY() == 0 || (first || buffered == 1) && previous.vector.getY() == p.actualMovement.getY()
                && (!p.isGliding || limits.rise < 0 || p.lastY + p.actualMovement.getY() <= startY + limits.rise)))
                && Math.hypot(previous.vector.getX(), previous.vector.getZ()) > 0.1) {
            Vector3dm coast = previous.vector.clone();
            if (p.actualMovement.getY() == 0) coast.setY(0);
            // The use packet precedes the last client glide step during acceleration.
            if (first && p.isGliding && priorLimit > 0 && limits.acceleration > 0) {
                double speed = Math.hypot(coast.getX(), coast.getZ());
                double next = Math.hypot(p.actualMovement.getX(), p.actualMovement.getZ());
                if (next <= Math.min(priorLimit, speed) + limits.acceleration && next <= limits.horizontal
                        && Math.abs(next - speed) <= limits.acceleration)
                    coast.setX(coast.getX() * next / speed).setZ(coast.getZ() * next / speed);
            }
            boolean unchanged = coast.distanceSquared(p.actualMovement) <= 1e-12;
            if (!unchanged && buffered > 2) return;
            if (!unchanged) {
                double turn = Math.IEEEremainder(p.yaw - p.lastYaw, 360);
                if (Math.abs(turn) > (first && hasAcceptedControl() ? 10 : 2)) return;
                double sin = Math.sin(Math.toRadians(turn)), cos = Math.cos(Math.toRadians(turn));
                double x = coast.getX(), z = coast.getZ();
                coast.setX(x * cos - z * sin).setZ(x * sin + z * cos);
            }
            if (coast.distanceSquared(p.actualMovement) < 1e-12) {
                if (first && p.isGliding && hasAcceptedControl()) {
                    coastPackets = 1;
                    coastTransaction = p.getLastTransactionSent();
                    coastStarted = System.nanoTime();
                } else if (p.isGliding && unchanged && buffered > 0) {
                    // A client stall can deliver several identical moves in one server tick.
                    if (buffered > 1 && (buffered >= 8 || p.getLastTransactionReceived() >= coastTransaction
                            || System.nanoTime() - coastStarted >= 50_000_000L)) {
                        if (buffered > 2) return;
                    } else coastPackets = buffered + 1;
                }
                boolean pending = p.isGliding && (first || coastPackets > 0);
                candidates.add(new VectorData(coast, pending ? VectorData.VectorType.ElytraCoast : VectorData.VectorType.Normal));
            }
        }
    }

    public void addCandidates(GrimPlayer p, List<VectorData> candidates) {
        if (!limits.enabled || !p.isGliding || p.inVehicle() || p.isFlying || p.wasTouchingWater || p.wasTouchingLava
                || StuckSpeed.isCobweb(p.stuckSpeedMultiplier) || !p.canGlide()) return;
        double step = limits.acceleration;
        double nextSpeed = (controlSpeed == 0 ? 0.2 : controlSpeed) + step;
        if (relaunchTicks > 0 && !p.onGround) {
            nextSpeed = Math.max(nextSpeed, relaunchSpeed);
            landingTicks = 0;
            relaunchTicks = 0;
        }
        controlSpeed = step == 0 ? limits.horizontal : Math.min(limits.horizontal, nextSpeed);
        Vector3dm movement = bound(p.actualMovement, p.lastY, controlSpeed);
        if (movement == null) return;
        for (var source : List.copyOf(candidates)) {
            if (source.isKnockback() || source.isFirstBreadKb() || source.isExplosion() || source.isFirstBreadExplosion()
                    || source.isTrident() || source.isZeroPointZeroThree() || source.isJump() || source.isSwimHop()
                    || source.stuckSpeedMultiplier != StuckSpeed.NONE) continue;
            candidates.add(source.returnNewModified(movement.clone(), VectorData.VectorType.ElytraControl));
        }
    }

    public Vector3dm bound(Vector3dm requested, double y) {
        return bound(requested, y, limits.horizontal);
    }

    private Vector3dm bound(Vector3dm requested, double y, double speed) {
        Limits cap = limits;
        if (!cap.enabled || !Double.isFinite(startY) || !Double.isFinite(y)
                || !Double.isFinite(requested.lengthSquared())) return null;
        double ceiling = cap.rise < 0 ? Double.POSITIVE_INFINITY : startY + cap.rise - y;
        if (ceiling < -1e-7) return null;
        double horizontal = Math.hypot(requested.getX(), requested.getZ());
        double scale = horizontal > speed ? speed / horizontal : 1;
        return new Vector3dm(requested.getX() * scale,
                Math.max(-cap.vertical, Math.min(Math.min(cap.vertical, Math.max(0, ceiling)), requested.getY())),
                requested.getZ() * scale);
    }
}
