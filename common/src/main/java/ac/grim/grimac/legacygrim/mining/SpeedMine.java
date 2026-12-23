package ac.grim.grimac.legacygrim.mining;

import ac.grim.grimac.legacygrim.LegacySettings;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.update.BlockBreak;
import ac.grim.grimac.utils.nmsutil.BlockBreakSpeed;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;

import java.util.concurrent.TimeUnit;

// One mining session per player. Called on the same thread as the compensated world.
public final class SpeedMine {
    private final GrimPlayer player;

    public SpeedMine(GrimPlayer player) {
        this.player = player;
    }

    private static final long HARD_BREAK_GRACE_MS = 100;
    private static final long MAX_JITTER_MS = 250;
    private HardBlockProgress primaryHardBlock, secondaryHardBlock;

    private final class HardBlockProgress {
        final Vector3i position;
        final int blockId;
        long startedAt;
        long transactionClock;
        boolean paused;
        double maximumDamage;

        HardBlockProgress(Vector3i position, WrappedBlockState block) {
            this.position = position;
            blockId = block.getGlobalId();
            restart(block);
        }

        void restart(WrappedBlockState block) {
            startedAt = System.currentTimeMillis() - 50;
            transactionClock = player.getPlayerClockAtLeast();
            maximumDamage = damage(block.getType());
            paused = false;
        }

        void updateDamage(WrappedBlockState block) {
            if (block.getGlobalId() != blockId) return;
            if (paused) restart(block);
            else maximumDamage = Math.max(maximumDamage, damage(block.getType()));
        }
    }

    private Vector3i rebreakPosition;
    private StateType rebreakBlock;
    private boolean finishedBreak;
    private boolean instantStart;

    public void resetMiningState() {
        instantStart = false;
        primaryHardBlock = secondaryHardBlock = null;
        rebreakPosition = null;
        rebreakBlock = null;
        finishedBreak = false;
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
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            return blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight();
        }
        if (player.gamemode != GameMode.CREATIVE && finishedBreak && isRebreak(blockBreak))
            return !allowsRebreak(rebreakType(blockBreak));
        return requiresHardBlockProgress(blockBreak) && !hasHardBlockProgress(blockBreak);
    }

    public boolean onAcceptedBreak(BlockBreak blockBreak) {
        if (blockBreak.action == DiggingAction.START_DIGGING) {
            instantStart = false;
            WrappedBlockState serverBlock = player.compensatedWorld.getServerBlock(blockBreak.position);
            StateType server = serverBlock.getType();
            if (blockBreak.position.y < player.compensatedWorld.getMinHeight()
                    || blockBreak.position.y >= player.compensatedWorld.getMaxHeight()
                    || server.getHardness() < 0 || server.isAir() && blockBreak.block.getType().isAir()) return false;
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
        } else if (blockBreak.action == DiggingAction.CANCELLED_DIGGING) {
            HardBlockProgress progress = hardBlockAt(blockBreak.position);
            if (progress != null) progress.paused = true;
        } else if (blockBreak.action == DiggingAction.FINISHED_DIGGING) {
            boolean hard = forgetHardBlock(blockBreak.position);
            if (blockBreak.position.equals(rebreakPosition)) {
                rebreakBlock = rebreakType(blockBreak);
                finishedBreak = true;
            }
            return hard;
        }
        return false;
    }

    public boolean needsInstantStart(BlockBreak blockBreak) {
        if (blockBreak.action != DiggingAction.FINISHED_DIGGING || !instantStart || !blockBreak.position.equals(rebreakPosition) || player.gamemode != GameMode.SURVIVAL) return false;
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

    public boolean hasHardBlockProgress(BlockBreak blockBreak) {
        HardBlockProgress progress = hardBlockAt(blockBreak.position);
        return progress != null && !progress.paused && (progress == primaryHardBlock || LegacySettings.get().speedMine)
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

    public boolean handlesFinish(BlockBreak blockBreak) {
        if (rebreakPosition == null) return false;
        return requiresHardBlockProgress(blockBreak)
                || finishedBreak && isRebreak(blockBreak) && allowsRebreak(rebreakType(blockBreak));
    }

    public void updateDamage(Vector3i target) {
        HardBlockProgress progress = hardBlockAt(target);
        if (progress != null)
            progress.updateDamage(player.compensatedWorld.getServerBlock(target));
    }

    public double damage(StateType type) {
        return BlockBreakSpeed.getBlockDamage(player, player.inventory.getHeldItem(), type, LegacySettings.get().speedMine);
    }

    public double earlyFinishMillis(BlockBreak blockBreak) {
        if (!requiresHardBlockProgress(blockBreak) || !hasHardBlockProgress(blockBreak)) return 0;
        HardBlockProgress progress = hardBlockAt(blockBreak.position);
        WrappedBlockState server = player.compensatedWorld.getServerBlock(blockBreak.position);
        if (LegacySettings.get().speedMine && server.getGlobalId() == progress.blockId)
            progress.maximumDamage = Math.max(progress.maximumDamage, damage(server.getType()));
        long elapsed = System.currentTimeMillis() - progress.startedAt;
        // Only compensate for jitter observed on the acknowledged transaction clock.
        long transactionElapsed = TimeUnit.NANOSECONDS.toMillis(player.getPlayerClockAtLeast() - progress.transactionClock);
        long jitter = Math.max(0, Math.min(transactionElapsed - elapsed, MAX_JITTER_MS));
        double diff = Math.ceil(1 / progress.maximumDamage) * 50 - (elapsed + jitter);
        return diff > HARD_BREAK_GRACE_MS ? Math.min(diff, Integer.MAX_VALUE) : 0;
    }
}
