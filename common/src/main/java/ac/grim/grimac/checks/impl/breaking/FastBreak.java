package ac.grim.grimac.checks.impl.breaking;

import ac.grim.grimac.api.storage.verbose.Verbose;
import ac.grim.grimac.checks.Check;
import ac.grim.grimac.checks.CheckData;
import ac.grim.grimac.checks.impl.verbose.VerboseCodecs;
import ac.grim.grimac.checks.type.BlockBreakListener;
import ac.grim.grimac.checks.type.PreViaPacketReceiveListener;
import ac.grim.grimac.manager.config.LegacySettings;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.math.GrimMath;
import ac.grim.grimac.utils.nmsutil.BlockBreakSpeed;
import ac.grim.grimac.utils.viaversion.ViaVersionUtil;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;

import java.util.Set;
import java.util.concurrent.TimeUnit;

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

    private static final long HARD_BREAK_GRACE_MS = 100;
    private static final long MAX_JITTER_MS = 250;
    private HardBlockProgress primaryHardBlock, secondaryHardBlock;

    private final class HardBlockProgress {
        final Vector3i position;
        final int blockId;
        final long startedAt = System.currentTimeMillis() - 50;
        final long transactionClock = player.getPlayerClockAtLeast();
        double maximumDamage;

        HardBlockProgress(Vector3i position, WrappedBlockState block) {
            this.position = position;
            blockId = block.getGlobalId();
            maximumDamage = BlockBreakSpeed.getBlockDamage(player, block);
        }

        void updateDamage(WrappedBlockState block) {
            if (block.getGlobalId() == blockId)
                maximumDamage = Math.max(maximumDamage, BlockBreakSpeed.getBlockDamage(player, block));
        }
    }

    private Vector3i rebreakPosition;
    private StateType rebreakBlock;
    private boolean finishedBreak;
    private boolean instantStart;

    public void resetMiningState() {
        instantStart = false;
        primaryHardBlock = secondaryHardBlock = null;
        targetBlockPosition = rebreakPosition = null;
        rebreakBlock = null;
        finishedBreak = false;
        maximumBlockDamage = 0;
        startBreak = lastFinishBreak = 0;
    }

    private static boolean softerThanObsidian(StateType type) {
        return type.getHardness() >= 0 && type.getHardness() < StateTypes.OBSIDIAN.getHardness();
    }

    private static boolean allowsRebreak(StateType type) {
        LegacySettings settings = LegacySettings.get();
        return settings.instantRebreak && softerThanObsidian(type) && type.getHardness() < settings.rebreakHardness;
    }

    private StateType rebreakType(BlockBreak blockBreak) {
        StateType predicted = blockBreak.block.getType();
        if (!softerThanObsidian(predicted)) return predicted;
        StateType server = player.compensatedWorld.getServerBlock(blockBreak.position).getType();
        if (!server.isAir()) return server;
        return predicted.isAir() && isRebreak(blockBreak) ? rebreakBlock : predicted;
    }

    private boolean isRebreak(BlockBreak blockBreak) {
        return blockBreak.action == DiggingAction.FINISHED_DIGGING && rebreakBlock != null
                && blockBreak.position.equals(rebreakPosition);
    }

    public boolean isInvalidRebreak(BlockBreak blockBreak) {
        if (player.gamemode != GameMode.CREATIVE && finishedBreak && isRebreak(blockBreak))
            return !allowsRebreak(rebreakType(blockBreak));
        return requiresHardBlockProgress(blockBreak) && !hasHardBlockProgress(blockBreak);
    }

    public void onAcceptedBreak(BlockBreak blockBreak) {
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            instantStart = false;
            WrappedBlockState serverBlock = player.compensatedWorld.getServerBlock(blockBreak.position);
            StateType server = serverBlock.getType();
            if (blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight()
                    || server.getHardness() < 0 || server.isAir() && blockBreak.block.getType().isAir()) return;
            rebreakPosition = blockBreak.position;
            rebreakBlock = null;
            finishedBreak = false;
            // A predicted placement must be confirmed before finishing.
            WrappedBlockState miningBlock = server.isAir() ? blockBreak.block : serverBlock;
            if (miningBlock.getType().getHardness() >= StateTypes.OBSIDIAN.getHardness() && player.gamemode != GameMode.CREATIVE) {
                if (primaryHardBlock != null && !primaryHardBlock.position.equals(blockBreak.position))
                    secondaryHardBlock = LegacySettings.get().speedMine ? primaryHardBlock : null;
                primaryHardBlock = new HardBlockProgress(blockBreak.position, miningBlock);
            }
        } else if (blockBreak.action == DiggingAction.FINISHED_DIGGING) {
            if (forgetHardBlock(blockBreak.position)) lastFinishBreak = System.currentTimeMillis();
            if (blockBreak.position.equals(rebreakPosition)) {
                rebreakBlock = rebreakType(blockBreak);
                finishedBreak = true;
            }
        }
    }

    public boolean needsInstantStart(BlockBreak blockBreak) {
        if (!instantStart || !blockBreak.position.equals(rebreakPosition) || player.gamemode != GameMode.SURVIVAL
                || !shouldModifyPackets()) return false;
        StateType type = blockBreak.block.getType();
        // The server evaluates the actual tool on START, including a same-tick slot swap.
        return !type.isAir() && allowsRebreak(type)
                && player.compensatedWorld.getServerBlock(blockBreak.position).getType() == type;
    }

    public void onBlockUpdate(Vector3i position, int blockId) {
        HardBlockProgress progress = hardBlockAt(position);
        if (progress != null && progress.blockId != blockId) forgetHardBlock(position);
        if (position.equals(rebreakPosition)) {
            // Only authoritative updates reach this hook. Air before STOP indicates a break on START.
            if (blockId == 0) {
                if (!finishedBreak) instantStart = true;
                return;
            }
            StateType type = WrappedBlockState.getByGlobalId(blockId).getType();
            if (player.compensatedWorld.getBlock(position).getType() != type) rebreakBlock = type;
        }
    }

    private boolean requiresHardBlockProgress(BlockBreak blockBreak) {
        if (blockBreak.action != DiggingAction.FINISHED_DIGGING || player.gamemode == GameMode.CREATIVE) return false;
        StateType type = rebreakType(blockBreak);
        return !type.isAir() && !softerThanObsidian(type);
    }

    boolean hasHardBlockProgress(BlockBreak blockBreak) {
        HardBlockProgress progress = hardBlockAt(blockBreak.position);
        return progress != null && (progress == primaryHardBlock || LegacySettings.get().speedMine)
                && progress.blockId == player.compensatedWorld.getServerBlock(blockBreak.position).getGlobalId()
                && (blockBreak.block.getType().isAir() || progress.blockId == blockBreak.block.getGlobalId());
    }

    private HardBlockProgress hardBlockAt(Vector3i position) {
        if (primaryHardBlock != null && primaryHardBlock.position.equals(position)) return primaryHardBlock;
        return secondaryHardBlock != null && secondaryHardBlock.position.equals(position) ? secondaryHardBlock : null;
    }

    private boolean forgetHardBlock(Vector3i position) {
        HardBlockProgress progress = hardBlockAt(position);
        if (progress == null) return false;
        if (progress == primaryHardBlock) primaryHardBlock = secondaryHardBlock;
        secondaryHardBlock = null;
        return true;
    }

    private void checkHardBlockFinish(BlockBreak blockBreak) {
        if (!hasHardBlockProgress(blockBreak)) return;
        HardBlockProgress progress = hardBlockAt(blockBreak.position);
        WrappedBlockState server = player.compensatedWorld.getServerBlock(blockBreak.position);
        if (LegacySettings.get().speedMine) progress.updateDamage(server);
        long elapsed = System.currentTimeMillis() - progress.startedAt;
        // Only compensate for jitter observed on the acknowledged transaction clock.
        long transactionElapsed = TimeUnit.NANOSECONDS.toMillis(player.getPlayerClockAtLeast() - progress.transactionClock);
        long jitter = Math.max(0, Math.min(transactionElapsed - elapsed, MAX_JITTER_MS));
        double diff = Math.ceil(1 / progress.maximumDamage) * 50 - (elapsed + jitter);
        if (diff <= HARD_BREAK_GRACE_MS) return;

        int block = VerboseCodecs.block(server.getType(), player.getClientVersion());
        flag(V.write(verbose()).bool(false).ulong(0).f64(Math.min(diff, Integer.MAX_VALUE)).f64(blockBreakBalance).sint(block));
        if (shouldModifyPackets()) blockBreak.cancel();
    }

    @Override
    public void onBlockBreak(BlockBreak blockBreak) {
        if (blockBreak.isCancelled()) return;
        if (requiresHardBlockProgress(blockBreak)) {
            checkHardBlockFinish(blockBreak);
            return;
        }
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
            if (LegacySettings.get().speedMine && blockBreak.position.equals(targetBlockPosition)) {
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
            if (primaryHardBlock != null && primaryHardBlock.position.equals(targetBlockPosition)) {
                primaryHardBlock.updateDamage(player.compensatedWorld.getServerBlock(targetBlockPosition));
            }
        }
    }

    private void clampBalance() {
        double balance = Math.max(1000, (player.getTransactionPing()));
        blockBreakBalance = GrimMath.clamp(blockBreakBalance, -balance, balance); // Clamp not Math.max in case other logic changes
        blockDelayBalance = GrimMath.clamp(blockDelayBalance, -balance, balance);
    }
}
