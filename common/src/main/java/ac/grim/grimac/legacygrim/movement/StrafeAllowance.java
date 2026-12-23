package ac.grim.grimac.legacygrim.movement;

import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.data.VectorData;
import ac.grim.grimac.utils.math.Vector3dm;
import ac.grim.grimac.utils.nmsutil.BlockProperties;
import ac.grim.grimac.utils.nmsutil.Collisions;
import ac.grim.grimac.utils.nmsutil.JumpPower;
import ac.grim.grimac.utils.nmsutil.StuckSpeed;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.util.Vector3d;

import java.util.List;

public final class StrafeAllowance {
    private static final double FLAT_Y_TOLERANCE = 0.001;
    private int flatTicks;
    private int airSlowTicks;
    private double resumeSpeed;
    private boolean afterDescent, previousHop, enabled, hopping, onIce, landed, grounded, creditEnabled, glideLanding;
    private double jumpDrop, webMultiplier, previousSpeed, previousJumpSpeed, limit, iceSpeed;
    private double speedCredit, profileLimit, burstCeiling, carryCeiling, creditCeiling;
    private Vector3dm glideStep;
    private boolean verticalDrop, missedPosition;
    private double takeoffLimit, splitLimit;

    public void onTimerCancel() {
        missedPosition = verticalDrop;
    }

    public void reset() {
        reset(false);
    }

    public void reset(boolean setback) {
        // A correction during sustained ground movement must not grant another startup burst.
        flatTicks = setback && flatTicks >= 5 ? 7 : 0;
        airSlowTicks = 0;
        resumeSpeed = 0;
        glideStep = null;
        verticalDrop = missedPosition = false;
        takeoffLimit = splitLimit = 0;
        afterDescent = previousHop = enabled = landed = glideLanding = false;
        jumpDrop = 0;
        previousSpeed = previousJumpSpeed = iceSpeed = speedCredit = 0;
    }

    public void addCandidates(GrimPlayer player, List<VectorData> candidates, boolean normalMovement) {
        LegacySettings settings = LegacySettings.get();
        webMultiplier = settings.webMultiplier;
        enabled = settings.strafe && normalMovement && !player.inVehicle() && !player.isFlying && !player.isGliding
                && !player.wasFlying && !player.isClimbing
                && (!player.isSwimming || player.wasTouchingWater)
                && (!player.isSneaking || StuckSpeed.isCobweb(player.stuckSpeedMultiplier))
                && player.hasGravity
                && !player.uncertaintyHandler.influencedByBouncyBlock()
                && !player.packetStateData.tryingToRiptide
                && !player.compensatedEntities.hasPotionEffect(PotionTypes.LEVITATION)
                && finite(player.actualMovement);
        if (!enabled) {
            reset();
            // Only a downward landing followed by a non-accelerating step can seed the exit.
            if (player.isGliding && player.lastOnGround && !player.inVehicle() && !player.isFlying
                    && player.predictedVelocity != null && player.predictedVelocity.vector.getY() < 0
                    && !player.predictedVelocity.isKnockback() && !player.predictedVelocity.isExplosion()
                    && !player.predictedVelocity.isTrident() && player.actualMovement.getY() >= 0
                    && Collisions.getHorizontalDistanceSqr(player.actualMovement)
                    <= Collisions.getHorizontalDistanceSqr(player.predictedVelocity.vector))
                glideStep = player.actualMovement.clone();
            return;
        }
        glideLanding = player.wasGliding;
        double base = settings.strafeBase;
        var speed = player.compensatedEntities.getPotionLevelForPlayer(PotionTypes.SPEED);
        var slowness = player.compensatedEntities.getPotionLevelForPlayer(PotionTypes.SLOWNESS);
        if (speed.isPresent()) base *= 1 + 0.2 * (speed.getAsInt() + 1);
        if (slowness.isPresent()) base *= Math.max(0, 1 - 0.15 * (slowness.getAsInt() + 1));
        double exitLimit = glideLanding ? glideExitLimit(player, base) : 0;
        glideStep = null;
        if (glideLanding && exitLimit <= 0) {
            reset();
            return;
        }
        onIce = player.lastOnGround && BlockProperties.getFriction(player, player.mainSupportingBlockData,
                new Vector3d(player.lastX, player.lastY, player.lastZ)) >= 0.98F;
        burstCeiling = airSpeed(base, groundSpeed(base, true), true);
        carryCeiling = base * (0.615615 / 0.2873);
        creditCeiling = Math.max(0, burstCeiling - base);
        creditEnabled = !glideLanding && !onIce && !player.wasTouchingWater && !player.wasTouchingLava
                && !StuckSpeed.isCobweb(player.stuckSpeedMultiplier);
        speedCredit = creditEnabled ? Math.min(speedCredit, creditCeiling) : 0;
        jumpDrop = 0;
        // A drop and a jump may arrive as a single displacement. Require the exact takeoff surface.
        if (settings.reverseStep && creditEnabled && player.lastOnGround && !player.onGround
                && player.actualMovement.getY() < 0 && !player.compensatedEntities.hasPotionEffect(PotionTypes.SLOW_FALLING)
                && !player.compensatedEntities.hasPotionEffect(PotionTypes.JUMP_BOOST)) {
            double drop = player.actualMovement.getY() - 0.42F;
            if (drop >= -player.getAllowedStepHeight() - 1e-7
                    && Math.abs(Collisions.collide(player, 0, drop - 0.001, 0).getY() - drop) < 1e-6)
                jumpDrop = drop;
        }
        hopping = jumpDrop != 0 || !player.wasTouchingWater && !player.wasTouchingLava
                && player.lastOnGround && !player.onGround && player.actualMovement.getY() > 0;
        if (hopping || glideLanding) iceSpeed = 0;
        else if (iceSpeed > 0) iceSpeed = previousHop ? airSpeed(base, iceSpeed, true) : iceSpeed * (158.0 / 159.0);
        if (hopping && (Math.abs(JumpPower.getJumpPower(player) - 0.42F) > 1e-6
                || jumpDrop == 0 && !landed && Collisions.isEmpty(player, player.boundingBox.copy().offset(0, -0.03, 0)))) {
            reset();
            return;
        }
        limit = Math.max(iceSpeed, player.lastOnGround ? groundSpeed(base, hopping) : airSpeed(base, previousSpeed, previousHop));
        if (player.lastOnGround)
            limit = Math.max(limit, hopping ? Math.min(previousJumpSpeed * 1.535, base * (0.615615 / 0.2873)) : airSpeed(base, previousSpeed, previousHop));
        if (jumpDrop != 0 || afterDescent && player.lastOnGround && creditEnabled && !hopping && settings.reverseStep) {
            double carry = Math.min(base, previousSpeed) * 0.91F + Math.min(player.speed, base * (0.13 / 0.2873));
            limit = Math.max(limit, Math.min(carryCeiling, carry + (jumpDrop != 0 ? 0.2 : 0)));
        }
        if (glideLanding) limit = exitLimit;
        profileLimit = limit;
        grounded = creditEnabled && player.onGround && !Collisions.isEmpty(player, player.boundingBox.copy().offset(
                player.actualMovement.getX(), player.actualMovement.getY() - 0.03, player.actualMovement.getZ()));
        if (creditEnabled) limit = Math.max(limit, Math.min(hopping ? carryCeiling : burstCeiling, limit + speedCredit));
        if (creditEnabled && !player.lastOnGround && airSlowTicks >= 3 && airSlowTicks <= 10)
            limit = Math.max(limit, resumeSpeed);
        // Keep the first five flat steps for Strafe startup, then taper over three ticks.
        if (flatTicks >= 5 && grounded && player.lastOnGround && Math.abs(player.actualMovement.getY()) <= FLAT_Y_TOLERANCE) {
            // 21.5 km/h at the default base, scaled with the configured speed and effects.
            double steady = base * (21.5 / 72.0 / 0.2873);
            double cap = steady + (groundSpeed(base, false) - steady) * (7 - flatTicks) / 3.0;
            limit = Math.max(iceSpeed, Math.min(limit, cap));
            profileLimit = Math.min(profileLimit, limit);
            // A slower run can pay for one Strafe startup step before takeoff.
            if (previousSpeed <= base + 1e-4 && limit < groundSpeed(base, false))
                limit = Math.min(groundSpeed(base, false), limit + speedCredit);
        }
        // Recorded low hop, clipped hop and full step. Collisions still have to resolve the actual rise.
        double rise = player.actualMovement.getY();
        takeoffLimit = hopping && creditEnabled && (Math.abs(rise - 0.4F) < 1e-7
                || Math.abs(rise - 0.2) < 1e-7 || rise == 1 && player.getAllowedStepHeight() >= 1)
                ? carryCeiling : 0;
        // A cancelled position can combine two horizontal steps after a purely vertical drop.
        splitLimit = missedPosition && settings.reverseStep && grounded && player.lastOnGround
                && player.actualMovement.getY() == 0 && !Collisions.isEmpty(player, player.boundingBox.copy().offset(0, -0.03, 0))
                ? 2 * groundSpeed(base, false) : 0;
        verticalDrop = missedPosition = false;
        boolean reverseStep = settings.reverseStep && player.lastOnGround && !player.onGround && creditEnabled
                && player.getAllowedStepHeight() > 0 && player.actualMovement.getY() < 0;
        if (reverseStep) {
            var below = player.boundingBox.copy().offset(player.actualMovement.getX(), 0, player.actualMovement.getZ());
            below.maxY = below.minY;
            reverseStep = !Collisions.isEmpty(player, below.expandToCoordinate(0, -player.getAllowedStepHeight() - 2e-7, 0));
        }
        int count = candidates.size();
        for (int i = 0; i < count; i++) {
            VectorData vanilla = candidates.get(i);
            if (player.isSneaking && !StuckSpeed.isCobweb(vanilla.stuckSpeedMultiplier)) continue;
            if (vanilla.isTrident() || vanilla.isZeroPointZeroThree() || vanilla.isSwimHop() && !player.wasTouchingLava
                    || vanilla.isFlipSneaking() || !finite(vanilla.vector)
                    || vanilla.input == null
                    || vanilla.input.lengthSquared() == 0 && !player.supportsEndTickPreVia()) continue;
            if (glideLanding && (vanilla.isKnockback() || vanilla.isExplosion() || vanilla.isJump() || onIce)) continue;
            if (onIce && !vanilla.isKnockback() && !vanilla.isExplosion())
                limit = Math.max(limit, Math.hypot(vanilla.vector.getX(), vanilla.vector.getZ()));
            Vector3dm movement = vanilla.vector.clone();
            VectorData source = vanilla;
            // Web candidates already carry the correct jump or fall speed. Only adjust their horizontal motion.
            if (hopping && !StuckSpeed.isCobweb(vanilla.stuckSpeedMultiplier) && !vanilla.isKnockback() && !vanilla.isExplosion()) {
                var jump = player.compensatedEntities.getPotionLevelForPlayer(PotionTypes.JUMP_BOOST);
                double boost = jump.isPresent() ? (jump.getAsInt() + 1) * 0.1F : 0;
                double stuckY = vanilla.stuckSpeedMultiplier.getY();
                movement.setY(Math.max((0.4 + boost) * stuckY,
                        Math.min((0.42F + boost) * stuckY, player.actualMovement.getY() - jumpDrop)));
                source = vanilla.returnNewModified(movement, VectorData.VectorType.Jump);
                if (vanilla.isJump()) candidates.add(source);
            }
            candidates.add(source.returnNewModified(movement, VectorData.VectorType.Strafe));
            if (reverseStep && !source.isJump() && !source.isKnockback() && !source.isExplosion()
                    && source.stuckSpeedMultiplier.getY() >= 1 && movement.getY() <= 0
                    && movement.getY() > -player.getAllowedStepHeight() && player.actualMovement.getY() < movement.getY())
                candidates.add(source.returnNewModified(movement.clone().setY(Math.max(-player.getAllowedStepHeight(),
                        player.actualMovement.getY())), VectorData.VectorType.Strafe));
        }
    }

    private double glideExitLimit(GrimPlayer player, double base) {
        if (player.wasTouchingWater || player.wasTouchingLava || StuckSpeed.isCobweb(player.stuckSpeedMultiplier)) return 0;
        // Check only the soles: contact with a wall is not a landing.
        var feet = player.boundingBox.copy();
        feet.maxY = feet.minY;
        feet.minY -= 0.001;
        double y = player.actualMovement.getY();
        boolean walking = y == 0 && (player.lastOnGround || player.onGround);
        if (walking && (Collisions.isEmpty(player, feet) || Collisions.isEmpty(player,
                feet.copy().offset(player.actualMovement.getX(), 0, player.actualMovement.getZ())))) return 0;
        double floor = walking ? groundSpeed(base, false) : 0;
        // A jump can start one tick before the glide flag clears. Keep vanilla Y.
        if (!walking && (player.lastOnGround || player.onGround || y <= 0 || y > 0.420001)) return 0;
        if (glideStep == null || Math.abs(y - glideStep.getY()) > 1e-6) return floor;
        double speed = Math.hypot(glideStep.getX(), glideStep.getZ());
        if (speed > groundSpeed(base, true) || Collisions.isEmpty(player,
                feet.offset(-glideStep.getX(), -glideStep.getY(), -glideStep.getZ()))) return floor;
        return Math.max(floor, speed * (158.0 / 159.0));
    }

    public double jumpDrop(VectorData candidate) {
        return candidate.isJump() && !candidate.isKnockback() && !candidate.isExplosion() ? jumpDrop : 0;
    }

    public Vector3dm movement(VectorData candidate, Vector3dm physics, Vector3dm requested) {
        double candidateLimit = candidate.isKnockback() || candidate.isExplosion()
                || candidate.stuckSpeedMultiplier.getX() < 1 || candidate.stuckSpeedMultiplier.getZ() < 1 ? profileLimit : limit;
        double slowdown = Math.min(candidate.stuckSpeedMultiplier.getX(), candidate.stuckSpeedMultiplier.getZ());
        if (candidate.lastVector != null && candidate.lastVector.vectorType == VectorData.VectorType.FastWeb)
            slowdown = webMultiplier;
        if (!candidate.isKnockback() && !candidate.isExplosion() && slowdown >= 1)
            candidateLimit = Math.max(candidateLimit, candidate.isJump() ? takeoffLimit : splitLimit);
        double cap = candidateLimit * Math.max(0, Math.min(1, slowdown));
        if (!glideLanding && !candidate.isKnockback() && !candidate.isExplosion())
            cap = Math.max(cap, Math.hypot(physics.getX(), physics.getZ()));
        return boundedMovement(physics, requested, cap);
    }

    public void finish(GrimPlayer player) {
        if (!enabled) {
            if (glideStep != null && (player.predictedVelocity.isKnockback() || player.predictedVelocity.isExplosion()
                    || player.predictedVelocity.isTrident() || player.predictedVelocity.vector.distanceSquared(glideStep) > 1e-12))
                glideStep = null;
            return;
        }
        landed = player.onGround && player.verticalCollision && player.predictedVelocity.lastVector != null
                && player.predictedVelocity.lastVector.vector.getY() < 0;
        double predictedSpeed = Math.hypot(player.predictedVelocity.vector.getX(), player.predictedVelocity.vector.getZ());
        if (splitLimit > 0 && predictedSpeed > limit && predictedSpeed <= splitLimit + 1e-7
                && player.predictedVelocity.lastVector != null && player.predictedVelocity.lastVector.vectorType == VectorData.VectorType.Strafe
                && !player.predictedVelocity.isKnockback() && !player.predictedVelocity.isExplosion()) {
            // Carry only one horizontal step into the next prediction.
            predictedSpeed *= 0.5;
            player.clientVelocity.setX(player.clientVelocity.getX() * 0.5).setZ(player.clientVelocity.getZ() * 0.5);
        }
        iceSpeed = Math.min(onIce ? limit : iceSpeed, predictedSpeed);
        boolean creditSafe = creditEnabled && !player.predictedVelocity.isKnockback() && !player.predictedVelocity.isExplosion()
                && player.predictedVelocity.stuckSpeedMultiplier.getX() >= 1 && player.predictedVelocity.stuckSpeedMultiplier.getZ() >= 1;
        // OpenZio pauses its Strafe decay while ordinary air friction slows the player.
        double airInput = predictedSpeed - previousSpeed * 0.91F;
        if (creditSafe && !player.onGround && !player.lastOnGround && iceSpeed == 0
                && predictedSpeed < previousSpeed && predictedSpeed < profileLimit
                && (previousHop || airInput >= 0 && airInput <= 0.026F)) {
            if (airSlowTicks++ == 0) resumeSpeed = profileLimit;
        } else {
            airSlowTicks = 0;
        }
        previousSpeed = Math.min(onIce ? limit : profileLimit, predictedSpeed);
        // Decay from the speed actually paid for, without reusing the spent credit.
        if (creditSafe && !player.onGround && predictedSpeed <= limit + 1e-7)
            previousSpeed = Math.min(predictedSpeed, hopping ? carryCeiling : Math.max(profileLimit, burstCeiling));
        if (grounded && player.onGround && creditSafe && predictedSpeed > limit && predictedSpeed <= carryCeiling) previousSpeed = predictedSpeed;
        previousJumpSpeed = grounded && player.onGround && creditSafe && predictedSpeed <= carryCeiling ? predictedSpeed : previousSpeed;
        double spent = predictedSpeed <= limit + 1e-7 ? Math.max(0, predictedSpeed - profileLimit) : 0;
        speedCredit = creditSafe && predictedSpeed > player.getMovementThreshold()
                ? Math.max(0, Math.min(creditCeiling, speedCredit + Math.max(0, profileLimit - predictedSpeed) - spent)) : 0;
        afterDescent = creditSafe && player.onGround && player.predictedVelocity.vector.getY() < -0.5
                && player.uncertaintyHandler.isStepMovement;
        if (takeoffLimit > 0 && creditSafe && predictedSpeed > profileLimit && predictedSpeed <= takeoffLimit + 1e-7) {
            // The higher takeoff spends any saved speed and cannot raise the subsequent air cap.
            previousSpeed = Math.min(previousSpeed, profileLimit);
            speedCredit = 0;
        }
        verticalDrop = afterDescent && grounded && predictedSpeed == 0 && player.predictedVelocity.vector.getY() == -1
                && player.actualMovement.distanceSquared(player.predictedVelocity.vector) < 1e-12;
        flatTicks = grounded && player.onGround && player.lastOnGround && (creditSafe || player.predictedVelocity.isSetbackKb(player))
                && Math.abs(player.predictedVelocity.vector.getY()) <= FLAT_Y_TOLERANCE
                && predictedSpeed > player.getMovementThreshold()
                ? Math.min(7, flatTicks + 1) : 0;
        previousHop = hopping;
    }

    static double groundSpeed(double base, boolean hopping) {
        return Math.max(base, hopping ? (1.18F * base - 0.01) * 1.63 : 1.35 * base - 0.01);
    }

    static double airSpeed(double base, double previous, boolean afterHop) {
        return Math.max(base, afterHop ? previous - 0.66 * (previous - base) : previous * (158.0 / 159.0));
    }

    static Vector3dm boundedMovement(Vector3dm physics, Vector3dm requested, double cap) {
        if (!finite(physics) || !finite(requested) || !Double.isFinite(cap) || cap < 0) return physics.clone();
        double length = Math.hypot(requested.getX(), requested.getZ());
        double scale = length > cap ? cap / length : 1;
        return new Vector3dm(requested.getX() * scale, physics.getY(), requested.getZ() * scale);
    }

    private static boolean finite(Vector3dm vector) {
        return Double.isFinite(vector.getX()) && Double.isFinite(vector.getY()) && Double.isFinite(vector.getZ());
    }
}
