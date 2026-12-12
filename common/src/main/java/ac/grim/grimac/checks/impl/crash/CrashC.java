package ac.grim.grimac.checks.impl.crash;

import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.type.PrePredictionPacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

@CheckData(name = "CrashC", stableKey = "grim.crash.nan_position", description = "Sent invalid position or rotation")
public class CrashC extends Check implements PrePredictionPacketReceiveListener {
    private static final float MAX_ABS_ROTATION = 10_000_000.0f;
    private static final Verbose V =
            Verbose.of("xyzYP={f64}, {f64}, {f64}, {f32}, {f32}");

    public CrashC(GrimPlayer player) {
        super(player);
    }

    @Override
    public void onPrePredictionPacketReceive(PacketReceiveEvent event) {
        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            WrapperPlayClientPlayerFlying flying = new WrapperPlayClientPlayerFlying(event);
            if (flying.hasPositionChanged() || flying.hasRotationChanged()) {
                Location pos = flying.getLocation();
                boolean invalidPosition = flying.hasPositionChanged()
                        && (!Double.isFinite(pos.getX()) || !Double.isFinite(pos.getY()) || !Double.isFinite(pos.getZ()));
                if (invalidPosition || flying.hasRotationChanged() && invalidRotation(pos.getYaw(), pos.getPitch())) {
                    flag(V.write(verbose()).f64(pos.getX()).f64(pos.getY()).f64(pos.getZ()).f32(pos.getYaw()).f32(pos.getPitch()));
                    executeViolationSetback();
                    event.setCancelled(true);
                    player.onPacketCancel();
                }
            }
        }
    }

    static boolean invalidRotation(float yaw, float pitch) {
        return !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || Math.abs(yaw) > MAX_ABS_ROTATION || Math.abs(pitch) > MAX_ABS_ROTATION;
    }
}
