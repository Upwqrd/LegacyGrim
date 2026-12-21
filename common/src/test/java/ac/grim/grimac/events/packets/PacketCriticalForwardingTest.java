package ac.grim.grimac.events.packets;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.manager.SetbackTeleportUtil;
import ac.grim.grimac.player.GrimPlayer;
import ac.grim.grimac.utils.anticheat.PlayerDataManager;
import ac.grim.grimac.utils.collisions.datatypes.SimpleCollisionBox;
import ac.grim.grimac.utils.data.PacketStateData;
import ac.grim.grimac.utils.latency.CompensatedEntities;
import ac.grim.grimac.utils.math.Vector3dm;
import ac.grim.grimac.utils.nmsutil.Collisions;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.settings.PacketEventsSettings;
import com.github.retrooper.packetevents.util.LogManager;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClientTickEnd;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PacketCriticalForwardingTest {
    private static PacketEventsAPI<?> previousApi;
    private static ServerVersion serverVersion;

    private Fixture fixture;
    private User user;
    private PacketReceiveEvent event;
    private List<PacketWrapper<?>> forwarded;

    @BeforeAll
    static void initializePackets() {
        previousApi = PacketEvents.getAPI();
        installServer(ServerVersion.V_26_3);
    }

    @AfterAll
    static void restorePackets() {
        PacketEvents.setAPI(previousApi);
    }

    private static void installServer(ServerVersion version) {
        serverVersion = version;
        PacketEventsAPI<?> api = mock(PacketEventsAPI.class);
        ServerManager server = mock(ServerManager.class);
        when(api.getServerManager()).thenReturn(server);
        when(server.getVersion()).thenReturn(version);
        when(api.getSettings()).thenReturn(new PacketEventsSettings());
        when(api.getNettyManager()).thenReturn(new io.github.retrooper.packetevents.impl.netty.NettyManagerImpl());
        when(api.getLogManager()).thenReturn(mock(LogManager.class));
        PacketEvents.setAPI(api);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws ReflectiveOperationException {
        if (serverVersion != ServerVersion.V_26_3) installServer(ServerVersion.V_26_3);
        fixture = new Fixture();
        user = mock(User.class);
        forwarded = new ArrayList<>();
        doAnswer(call -> {
            forwarded.add(call.getArgument(0));
            return null;
        }).when(user).receivePacketSilently(any(PacketWrapper.class));

        Field map = PlayerDataManager.class.getDeclaredField("playerDataMap");
        map.setAccessible(true);
        ((Map<User, GrimPlayer>) map.get(GrimAPI.INSTANCE.getPlayerDataManager())).put(user, fixture.player);

        event = mock(PacketReceiveEvent.class);
        when(event.getUser()).thenReturn(user);
        when(event.getConnectionState()).thenReturn(ConnectionState.PLAY);
        when(event.getServerVersion()).thenReturn(serverVersion);
        when(event.getPacketType()).thenReturn(PacketType.Play.Client.PLAYER_POSITION);
        when(event.getLastUsedWrapper()).thenCallRealMethod();
        doCallRealMethod().when(event).setLastUsedWrapper(any());
        doCallRealMethod().when(event).setCancelled(anyBoolean());
        when(event.isCancelled()).thenCallRealMethod();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void tearDown() throws ReflectiveOperationException {
        Field map = PlayerDataManager.class.getDeclaredField("playerDataMap");
        map.setAccessible(true);
        ((Map<User, GrimPlayer>) map.get(GrimAPI.INSTANCE.getPlayerDataManager())).remove(user);
    }

    @Test
    void criticalPairIsWrappedInClientTickBoundariesOn263() {
        try (var collisions = mockStatic(Collisions.class)) {
            fixture.floor(collisions);

            fixture.sendCritical(event, 64.0625, 30, 45);
            fixture.sendCritical(event, 64, 30, 45);

            assertEquals(6, forwarded.size());
            assertTrue(forwarded.get(0) instanceof WrapperPlayClientClientTickEnd);
            WrapperPlayClientPlayerFlying rise = assertInstanceOf(WrapperPlayClientPlayerFlying.class, forwarded.get(1));
            assertTrue(rise.hasPositionChanged());
            assertFalse(rise.hasRotationChanged());
            assertFalse(rise.isOnGround());
            assertFalse(rise.isHorizontalCollision());
            assertEquals(64.0625, rise.getLocation().getY());
            assertEquals(30, rise.getLocation().getYaw());
            assertEquals(45, rise.getLocation().getPitch());
            assertTrue(forwarded.get(2) instanceof WrapperPlayClientClientTickEnd);
            assertTrue(forwarded.get(3) instanceof WrapperPlayClientClientTickEnd);
            WrapperPlayClientPlayerFlying fall = assertInstanceOf(WrapperPlayClientPlayerFlying.class, forwarded.get(4));
            assertEquals(64, fall.getLocation().getY());
            assertTrue(forwarded.get(5) instanceof WrapperPlayClientClientTickEnd);

            // The original packets are cancelled so the server receives only the boundary-wrapped copies.
            verify(event, times(2)).setCancelled(true);
            verify(fixture.player, never()).onPacketCancel();
        }
    }

    @Test
    void deniedCriticalPairIsCancelledWithoutForwarding() {
        try (var collisions = mockStatic(Collisions.class)) {
            fixture.floor(collisions);
            long future = System.nanoTime() + 60_000_000_000L;
            for (int i = 0; i < 4; i++) fixture.player.packetStateData.criticals.tryConsume(future, 20, 4);

            fixture.sendCritical(event, 64.0625, 0, 0);
            fixture.sendCritical(event, 64, 0, 0);

            assertTrue(forwarded.isEmpty());
            verify(event, times(2)).setCancelled(true);
            verify(fixture.player, times(2)).onPacketCancel();
        }
    }

    @Test
    void olderServersKeepTheOriginalPacketPath() {
        for (var version : new ServerVersion[]{ServerVersion.V_1_21_11, ServerVersion.V_26_1, ServerVersion.V_26_2}) {
            PacketReceiveEvent oldEvent = mock(PacketReceiveEvent.class);
            when(oldEvent.getServerVersion()).thenReturn(version);
            WrapperPlayClientPlayerFlying flying = mock(WrapperPlayClientPlayerFlying.class);
            when(flying.getLocation()).thenReturn(new Location(0, 64, 0, 0, 0));

            CheckManagerListener.forwardPacketCritical(oldEvent, flying);

            verify(oldEvent, never()).setCancelled(anyBoolean());
            verify(oldEvent, never()).getUser();
        }
    }

    static class Fixture {
        final GrimPlayer player = mock(GrimPlayer.class);
        final CompensatedEntities entities = mock(CompensatedEntities.class);
        final SetbackTeleportUtil setbacks = mock(SetbackTeleportUtil.class);

        Fixture() throws ReflectiveOperationException {
            set(GrimPlayer.class, player, "packetStateData", new PacketStateData());
            set(GrimPlayer.class, player, "compensatedEntities", entities);
            when(player.getSetbackTeleportUtil()).thenReturn(setbacks);
            when(player.getClientVersion()).thenReturn(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_26_3);
            player.y = 64;
            player.onGround = true;
            player.hasGravity = true;
            player.clientVelocity = new Vector3dm(0, -.0784, 0);
            player.boundingBox = new SimpleCollisionBox(-.3, 64, -.3, .3, 65.8, .3);
        }

        static void set(Class<?> type, Object owner, String name, Object value) throws ReflectiveOperationException {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        }

        void floor(org.mockito.MockedStatic<Collisions> collisions) {
            collisions.when(() -> Collisions.isEmpty(eq(player), any()))
                    .thenAnswer(call -> ((SimpleCollisionBox) call.getArgument(1)).maxY > 64);
        }

        WrapperPlayClientPlayerFlying packet(double y, float yaw, float pitch) {
            return new WrapperPlayClientPlayerFlying(true, false, false, false,
                    new Location(0, y, 0, yaw, pitch));
        }

        void sendCritical(PacketReceiveEvent event, double y, float yaw, float pitch) {
            event.setCancelled(false);
            event.setLastUsedWrapper(packet(y, yaw, pitch));
            new CheckManagerListener().onPacketReceive(event);
        }
    }
}
