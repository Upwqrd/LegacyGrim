package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.checks.type.BlockBreakListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.nmsutil.BlockBreakSpeed;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;

@CheckData(name = "WrongBreak", stableKey = "grim.breaking.wrong_break", description = "Sent block break progress for a different block than the one being mined")
public class WrongBreak extends Check implements BlockBreakListener {
    private static final Verbose V =
            Verbose.of("action={digging}, last=[({sint}, {sint}, {sint})|null], pos=({sint}, {sint}, {sint})");

    private final int exemptedY = player.getClientVersion().isOlderThan(ClientVersion.V_1_8) ? 255 : (PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_1_14) ? -1 : 4095);
    private boolean lastBlockWasInstantBreak = false;
    private Vector3i lastBlock, lastCancelledBlock, lastLastBlock = null;

    public WrongBreak(final GrimPlayer player) {
        super(player);
    }

    public void resetMiningState() {
        lastBlock = lastCancelledBlock = lastLastBlock = null;
        lastBlockWasInstantBreak = false;
    }

    // The client sometimes sends a weird cancel packet
    private boolean shouldExempt(final WrappedBlockState block, int yPos) {
        // lastLastBlock is always null when this happens, and lastBlock isn't
        if (lastLastBlock != null || lastBlock == null)
            return false;

        // on pre 1.14.4 clients, the YPos of this packet is always the same
        if (player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4) && yPos != exemptedY)
            return false;
        // and if this block is not an instant break
        return player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4)
                // getBlockDamage might not return the correct value if the player
                // switched slots before this, check all slots just to be safe
                || !BlockBreakSpeed.couldInstantlyBreakBlock(player, block.getType());
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            if (blockBreak.isCancelled() || blockBreak.block.getType().isAir()
                    || blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight()) return;
            final Vector3i pos = blockBreak.position;

            // getBlockDamage might not return the correct value if the player
            // switched slots before this, check all slots just to be safe
            lastBlockWasInstantBreak = BlockBreakSpeed.couldInstantlyBreakBlock(player, blockBreak.block.getType());
            lastCancelledBlock = null;
            lastLastBlock = lastBlock;
            lastBlock = pos;
        }

        if (blockBreak.action == DiggingAction.CANCELLED_DIGGING) {
            final Vector3i pos = blockBreak.position;

            if (!shouldExempt(blockBreak.block, pos.y) && !pos.equals(lastBlock)) {
                // https://github.com/GrimAnticheat/Grim/issues/1512
                if (player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4) || (!lastBlockWasInstantBreak && pos.equals(lastCancelledBlock))) {
                    var buf = V.write(verbose()).uint(VerboseCodecs.enumId(DiggingAction.CANCELLED_DIGGING))
                            .bool(lastBlock != null)
                            .sint(lastBlock == null ? 0 : lastBlock.x)
                            .sint(lastBlock == null ? 0 : lastBlock.y)
                            .sint(lastBlock == null ? 0 : lastBlock.z)
                            .sint(pos.x).sint(pos.y).sint(pos.z);
                    if (flag(buf)) {
                        if (shouldModifyPackets()) {
                            blockBreak.cancel();
                        }
                    }
                }
            }

            lastCancelledBlock = pos;
            lastLastBlock = null;
            lastBlock = null;
            return;
        }

        if (blockBreak.action == DiggingAction.FINISHED_DIGGING) {
            final Vector3i pos = blockBreak.position;
            boolean trackedHardBlock = player.checkManager.get(FastBreak.class).mining().hasHardBlockProgress(blockBreak);

            // when a player looks away from the mined block, they send a cancel, and if they look at it again, they don't send another start. (thanks mojang!)
            if (!trackedHardBlock && !pos.equals(lastCancelledBlock) && (!lastBlockWasInstantBreak || player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4)
                    || blockBreak.block.getType() == StateTypes.COBWEB && !BlockBreakSpeed.couldInstantlyBreakBlock(player, StateTypes.COBWEB)) && !pos.equals(lastBlock)) {
                var buf = V.write(verbose()).uint(VerboseCodecs.enumId(DiggingAction.FINISHED_DIGGING))
                        .bool(lastBlock != null)
                        .sint(lastBlock == null ? 0 : lastBlock.x)
                        .sint(lastBlock == null ? 0 : lastBlock.y)
                        .sint(lastBlock == null ? 0 : lastBlock.z)
                        .sint(pos.x).sint(pos.y).sint(pos.z);
                if (flag(buf)) {
                    if (shouldModifyPackets()) {
                        blockBreak.cancel();
                    }
                }
            }

            // 1.14.4+ clients don't send another start break in protected regions
            if (player.getClientVersion().isOlderThan(ClientVersion.V_1_14_4)) {
                lastCancelledBlock = null;
                lastLastBlock = null;
                lastBlock = null;
            }
        }
    }
}
