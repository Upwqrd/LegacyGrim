package ac.grim.grimac.legacygrim.combat;

import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.data.packetentity.PacketEntity;
import ac.grim.grimac.utils.math.VectorUtils;
import ac.grim.grimac.utils.nmsutil.ReachUtils;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Vector3d;

public final class LegacyReach {
    private LegacyReach() {}

    public static double limit(PacketEntity entity, double range, LegacySettings settings) {
        return entity.getType() == EntityTypes.END_CRYSTAL ? Math.max(range, settings.crystalReach) : range;
    }

    public static boolean ignoreRotation(PacketEntity entity, LegacySettings settings) {
        return entity.getType() == EntityTypes.END_CRYSTAL
                ? settings.crystalNoRotate : entity.isLivingEntity && settings.livingNoRotate;
    }

    public static Vector3d intercept(SimpleCollisionBox box, Vector3d eye, Vector3d end, boolean ignoreRotation) {
        return ignoreRotation ? VectorUtils.cutBoxToVector(eye.getX(), eye.getY(), eye.getZ(), box).toVector3d()
                : ReachUtils.calculateIntercept(box, eye, end).first();
    }
}
