package ac.grim.grimac.utils.data;

import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.util.Vector3d;
import lombok.Getter;

// This is to keep all the packet data out of the main player class
// Helps clean up the player class and makes devs aware they are sync'd to the netty thread
public class PacketStateData {
    public boolean packetPlayerOnGround = false;
    public boolean lastElytraStartWasDuplicate;
    public boolean lastElytraStartWasContinuation;
    public boolean packetCriticalRise, packetCriticalDenied;
    public volatile boolean resetPacketCriticalPair;
    private long packetCriticalTime;
    private long packetCriticalBudget;
    private int criticalRate, criticalBurst;

    public boolean allowPacketCritical(long now, int rate, int burst) {
        long period = 1_000_000_000L / rate;
        long capacity = period * burst;
        if (criticalRate != rate || criticalBurst != burst) {
            criticalRate = rate;
            criticalBurst = burst;
            packetCriticalBudget = capacity;
        }
        long elapsed = now - packetCriticalTime;
        packetCriticalTime = now;
        if (elapsed > 0) packetCriticalBudget += Math.min(elapsed, capacity - packetCriticalBudget);
        if (packetCriticalBudget < period) return false;
        packetCriticalBudget -= period;
        return true;
    }
    public boolean lastPacketWasTeleport = false;
    public boolean cancelDuplicatePacket, lastPacketWasOnePointSeventeenDuplicate = false;
    public boolean lastTransactionPacketWasValid = false;
    public int lastSlotSelected;
    public InteractionHand itemInUseHand = InteractionHand.MAIN_HAND;
    public long lastRiptide = 0;
    public boolean tryingToRiptide = false;
    public int slowedByUsingItemTransaction = Integer.MIN_VALUE;
    public boolean receivedSteerVehicle = false;
    // This works on 1.8 only
    public boolean didLastLastMovementIncludePosition = false;
    public boolean didLastMovementIncludePosition = false;
    // This works on 1.21.2+ only
    public boolean didSendMovementBeforeTickEnd = false;
    public KnownInput knownInput = KnownInput.DEFAULT;
    public Vector3d lastClaimedPosition = new Vector3d(0, 0, 0);
    public float lastHealth, lastSaturation;
    public int lastFood;
    public boolean lastServerTransWasValid = false;
    @Getter
    private int slowedByUsingItemSlot = Integer.MIN_VALUE;
    private InteractionHand riptideUseHand;
    private int riptideUseSlot = Integer.MIN_VALUE;
    private int riptideUseTicks;
    // A trident needs ten use ticks. Allow two ticks for packet ordering and translation.
    private static final int MIN_RIPTIDE_USE_TICKS = 8;
    public boolean sendingBundlePacket;
    public boolean showsDeathScreen = true;

    // If true, the player's rotation was forced to the horse's rotation only on 1.13-
    public boolean horseInteractCausedForcedRotation = false;

    public void setSlowedByUsingItem(boolean slowedByUsingItem) {
        slowedByUsingItemSlot = slowedByUsingItem ? lastSlotSelected : Integer.MIN_VALUE;
    }

    public void trackRiptideUse(InteractionHand hand, boolean eligible) {
        cancelRiptideUse();
        if (eligible) {
            riptideUseHand = hand;
            riptideUseSlot = lastSlotSelected;
        }
    }

    public void onRiptideUseTick() {
        if (riptideUseHand != null && riptideUseTicks < MIN_RIPTIDE_USE_TICKS) riptideUseTicks++;
    }

    public void cancelRiptideUse() {
        riptideUseHand = null;
        riptideUseSlot = Integer.MIN_VALUE;
        riptideUseTicks = 0;
    }

    public void onRiptideSlotChange(int slot) {
        if (riptideUseHand == InteractionHand.MAIN_HAND && slot != riptideUseSlot) cancelRiptideUse();
    }

    public InteractionHand releaseRiptideUse() {
        InteractionHand hand = riptideUseHand;
        boolean valid = hand != null
                && (hand == InteractionHand.OFF_HAND || riptideUseSlot == lastSlotSelected)
                && riptideUseTicks >= MIN_RIPTIDE_USE_TICKS;
        cancelRiptideUse();
        return valid ? hand : null;
    }

    public boolean isSlowedByUsingItem() {
        return slowedByUsingItemSlot != Integer.MIN_VALUE;
    }
}
