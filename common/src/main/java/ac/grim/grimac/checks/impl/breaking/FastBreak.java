package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.checks.type.BlockBreakListener;
import ac.grim.grimac.checks.type.PreViaPacketReceiveListener;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.math.GrimMath;
import ac.grim.grimac.utils.nmsutil.BlockBreakSpeed;
import ac.grim.grimac.utils.viaversion.ViaVersionUtil;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

import java.util.Set;

// Based loosely off of Hawk BlockBreakSpeedSurvival
// Also based loosely off of NoCheatPlus FastBreak
// Also based off minecraft wiki: https://minecraft.wiki/w/Breaking#Instant_breaking
@CheckData(name = "FastBreak", stableKey = "grim.breaking.fast_break", description = "Breaking blocks too quickly")
public class FastBreak extends Check implements BlockBreakListener, PreViaPacketReceiveListener {
    private static final Verbose V =
            Verbose.of("[delay={ulong}ms|diff={f64:%.1f}ms, balance={f64:%.1f}ms], type={block}");

    // For some reason these states flag and I don't know why.
    // Better to just exempt to not annoy legit players.
    private static final Set<StateType> EXEMPT_STATES = Set.of();
    private final boolean clientOlderThanServer = PacketEvents.getAPI().getServerManager().getVersion().getProtocolVersion() > player.getClientVersion().getProtocolVersion();

    public FastBreak(GrimPlayer player) {
        super(player);
    }

    // The block the player is currently breaking
    Vector3i targetBlockPosition = null;
    // The maximum amount of damage the player deals to the block
    //
    double maximumBlockDamage = 0;
    // The last time a finish digging packet was sent, to enforce 0.3-second delay after non-instabreak
    long lastFinishBreak = 0;
    // The time the player started to break the block, to know how long the player waited until they finished breaking the block
    long startBreak = 0;

    // The buffer to this check
    double blockBreakBalance = 0;
    double blockDelayBalance = 0;

    private Vector3i rebreakPosition;
    private StateType rebreakBlock;
    private boolean finishedBreak;

    public void resetMiningState() {
        targetBlockPosition = rebreakPosition = null;
        rebreakBlock = null;
        finishedBreak = false;
        maximumBlockDamage = 0;
        startBreak = lastFinishBreak = 0;
    }

    private static boolean allowsRebreak(StateType type) {
        return type.getHardness() >= 0 && type.getHardness() < StateTypes.OBSIDIAN.getHardness();
    }

    private StateType rebreakType(BlockBreak blockBreak) {
        StateType predicted = blockBreak.block.getType();
        if (!allowsRebreak(predicted)) return predicted;
        StateType server = player.compensatedWorld.getServerBlock(blockBreak.position).getType();
        if (!server.isAir()) return server;
        return predicted.isAir() && rebreakBlock != null ? rebreakBlock : predicted;
    }

    private boolean isRebreak(BlockBreak blockBreak) {
        return blockBreak.action == DiggingAction.FINISHED_DIGGING && rebreakBlock != null
                && blockBreak.position.equals(rebreakPosition);
    }

    public boolean isInvalidRebreak(BlockBreak blockBreak) {
        return isRebreak(blockBreak) && !allowsRebreak(rebreakType(blockBreak));
    }

    public void onAcceptedBreak(BlockBreak blockBreak) {
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            StateType server = player.compensatedWorld.getServerBlock(blockBreak.position).getType();
            if (blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight()
                    || server.getHardness() < 0 || server.isAir() && blockBreak.block.getType().isAir()) return;
            rebreakPosition = blockBreak.position;
            rebreakBlock = null;
            finishedBreak = false;
        } else if (blockBreak.action == DiggingAction.FINISHED_DIGGING && blockBreak.position.equals(rebreakPosition)) {
            rebreakBlock = rebreakType(blockBreak);
            finishedBreak = true;
        }
    }

    public void onBlockUpdate(Vector3i position, int blockId) {
        if (position.equals(rebreakPosition) && blockId != 0) {
            StateType type = WrappedBlockState.getByGlobalId(blockId).getType();
            if (player.compensatedWorld.getBlock(position).getType() != type) rebreakBlock = type;
        }
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        if (finishedBreak && isRebreak(blockBreak) && allowsRebreak(rebreakType(blockBreak))) return;
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            if (blockBreak.isCancelled() || blockBreak.block.getType().isAir()
                    || blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight()) return;
            if (!ViaVersionUtil.isAvailable) {
                // Exempt all blocks that do not exist in the player version
                final WrappedBlockState defaultState = WrappedBlockState.getDefaultState(player.getClientVersion(), blockBreak.block.getType());
                if (defaultState.getType() == StateTypes.AIR || EXEMPT_STATES.contains(defaultState.getType())) {
                    return;
                }
            }
            // If client is older than the server, fetch block client actually sees from via
            // otherwise just return the server-side block (since if client is >= server version the block is guaranteed to exist in client version)
            // TODO this lazy loads PacketEvents mappings for older versions for clients on versions older than the servers, increasing memory usage
            //  * its the only thing we use non-native mappings for behind ViaVersion
            //  * can we translate back "up" to server version and run check against server version to avoid loading older registries?
            WrappedBlockState block = clientOlderThanServer ? WrappedBlockState.getByGlobalId(player.getClientVersion(), player.getViaTranslatedClientBlockID(blockBreak.block.getGlobalId())) : blockBreak.block;

            startBreak = System.currentTimeMillis() - (targetBlockPosition == null ? 50 : 0); // ???
            targetBlockPosition = blockBreak.position;

            // FIXME: getBlockDamage might not return the correct value if the player switched slots before this
            maximumBlockDamage = BlockBreakSpeed.getBlockDamage(player, block);

            double breakDelay = System.currentTimeMillis() - lastFinishBreak;

            if (breakDelay >= 275) { // Reduce buffer if "close enough"
                blockDelayBalance *= 0.9;
            } else { // Otherwise, increase buffer
                blockDelayBalance += 300 - breakDelay;
            }

            if (blockDelayBalance > 1000) { // If more than a second of advantage
                int type = VerboseCodecs.block(blockBreak.block.getType(), player.getClientVersion());
                if (flag(V.write(verbose()).bool(true).ulong((long) breakDelay).f64(0).f64(0).sint(type)) && shouldModifyPackets()) {
                    blockBreak.cancel();
                }
            }

            clampBalance();
        }

        if (blockBreak.action == DiggingAction.FINISHED_DIGGING && targetBlockPosition != null) {
            if (blockBreak.position.equals(targetBlockPosition)) {
                maximumBlockDamage = Math.max(maximumBlockDamage, BlockBreakSpeed.getBlockDamage(player,
                        player.inventory.getHeldItem(), rebreakType(blockBreak)));
            }
            double predictedTime = Math.ceil(1 / maximumBlockDamage) * 50;
            double realTime = System.currentTimeMillis() - startBreak;
            double diff = predictedTime - realTime;

            clampBalance();

            if (diff < 25) {  // Reduce buffer if "close enough"
                blockBreakBalance *= 0.9;
            } else { // Otherwise, increase buffer
                blockBreakBalance += diff;
            }

            if (blockBreakBalance > 1000) { // If more than a second of advantage
                int type = VerboseCodecs.block(blockBreak.block.getType(), player.getClientVersion());
                if (flag(V.write(verbose()).bool(false).ulong(0).f64(diff).f64(blockBreakBalance).sint(type)) && shouldModifyPackets()) {
                    blockBreak.cancel();
                }
            }

            // also set start time because the breaking netcode is fucked on 1.14.4+
            if (!blockBreak.isCancelled()) lastFinishBreak = startBreak = System.currentTimeMillis();
        }
    }

    @Override
    public void onPreViaPacketReceive(PacketReceiveEvent event) {
        // Find the most optimal block damage using the animation packet, which is sent at least once a tick when breaking blocks
        // On 1.8 clients, via screws with this packet meaning we must fall back to the 1.8 idle flying packet
        //
        // listen for flying packets because some block breaks can happen before the next animation (somehow???), causing onGround desync
        boolean flying = WrapperPlayClientPlayerFlying.isFlying(event.getPacketType());
        if ((flying || player.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_9) && isAnimation(event.getPacketType())) && targetBlockPosition != null) {
            maximumBlockDamage = Math.max(maximumBlockDamage, BlockBreakSpeed.getBlockDamage(player, player.compensatedWorld.getBlock(targetBlockPosition)));
        }
    }

    private void clampBalance() {
        double balance = Math.max(1000, (player.getTransactionPing()));
        blockBreakBalance = GrimMath.clamp(blockBreakBalance, -balance, balance); // Clamp not Math.max in case other logic changes
        blockDelayBalance = GrimMath.clamp(blockDelayBalance, -balance, balance);
    }
}
