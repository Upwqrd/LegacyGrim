package ac.grim.grimac.platform.bukkit.events;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Piston;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.util.Vector;

public final class PistonPlacement implements Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        var block = event.getBlockPlaced();
        if (!event.canBuild() || (block.getType() != Material.PISTON && block.getType() != Material.STICKY_PISTON)) return;
        if (!(block.getBlockData() instanceof Piston piston) || piston.isExtended()) return;

        var eyes = event.getPlayer().getEyeLocation().toVector();
        var against = event.getBlockAgainst();
        if (against == null) return;
        var support = against.getLocation().toVector().add(new Vector(.5, .5, .5));
        var facing = piston.getFacing();
        // Any click in the support cube can shift two axis projections by 0.5 each.
        var offset = eyes.subtract(support);
        if (offset.dot(facing.getDirection()) + 1.1 >= offset.dot(nearest(offset).getDirection())) return;

        // Aim at the shared face, or the block center for a replaceable block.
        var face = against.getFace(block);
        if (face == null) return;
        piston.setFacing(nearest(offset.subtract(face.getDirection().multiply(.5))));
        block.setBlockData(piston, false);
    }

    static BlockFace nearest(Vector v) {
        double x = v.getX(), y = v.getY(), z = v.getZ();
        if (Math.abs(y) > Math.max(Math.abs(x), Math.abs(z))) return y > 0 ? BlockFace.UP : BlockFace.DOWN;
        if (Math.abs(x) > Math.abs(z)) return x > 0 ? BlockFace.EAST : BlockFace.WEST;
        return z > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }
}
