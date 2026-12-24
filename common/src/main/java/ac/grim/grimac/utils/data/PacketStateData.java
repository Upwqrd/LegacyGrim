package ac.grim.grimac.utils.data;

import ac.grim.grimac.legacygrim.combat.PacketCriticals;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.util.Vector3d;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

// This is to keep all the packet data out of the main player class
// Helps clean up the player class and makes devs aware they are sync'd to the netty thread
public class PacketStateData {
    public boolean packetPlayerOnGround = false;
    public boolean lastElytraStartWasDuplicate;
    public boolean lastElytraStartWasContinuation;
    public final PacketCriticals criticals = new PacketCriticals();
    public boolean lastPacketWasTeleport = false;
    public boolean cancelDuplicatePacket, lastPacketWasOnePointSeventeenDuplicate = false;
    public boolean lastTransactionPacketWasValid = false;
    public @Range(from = 0, to = 8) byte lastSlotSelected;
    @Getter private boolean isUsingItemInOffHand;
    public long lastRiptide = 0;
    public boolean tryingToRiptide = false;
    public final LastUseItem<ItemType> lastUseItem = new LastUseItem<>();
    // The riptide claimed is from a use only the server's word can have started (see LastUseItem)
    public boolean riptideUseUnproven;
    // The tick ends since PlayerBaseTick last ran, 2 for any more: 1 while the client's last tick was our last base tick.
    // Never 1 for a client that sends no tick end
    public byte tickEndsSinceBaseTick = 2;
    public int slowedByUsingItemTransaction = Integer.MIN_VALUE;
    // The ping the server's last gliding change was applied on. It went out in front of that packet
    public int glidingChangeTransaction = Integer.MIN_VALUE;
    public boolean receivedSteerVehicle = false;
    // This works on 1.8 only
    public boolean didLastLastMovementIncludePosition = false;
    public boolean didLastMovementIncludePosition = false;
    // This works on 1.21.2+ only
    public boolean didSendMovementBeforeTickEnd = false;
    public KnownInput knownInput = KnownInput.DEFAULT;
    public Vector3d lastClaimedPosition = Vector3d.zero();
    public boolean lastHealthUpdateWasDead;
    public byte lastFood;
    public boolean lastServerTransWasValid = false;
    @Getter
    private @Range(from = -1, to = 8) byte slowedByUsingItemSlot = -1;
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
        slowedByUsingItemSlot = slowedByUsingItem ? lastSlotSelected : -1;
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
        return slowedByUsingItemSlot != -1;
    }

    public void setItemInUseHand(@NotNull InteractionHand hand) {
        this.isUsingItemInOffHand = hand == InteractionHand.OFF_HAND;
    }

    public @NotNull InteractionHand getItemInUseHand() {
        return isUsingItemInOffHand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }
}
