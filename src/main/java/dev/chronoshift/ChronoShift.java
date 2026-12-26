package dev.chronoshift;
 
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
 
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameRules;
 
public final class ChronoShift implements ModInitializer {
    public static final Identifier CONTROL = new Identifier("chronoshift", "control");
    public static final Identifier PAUSE_STATE = new Identifier("chronoshift", "pause_state");
 
    public static final int NORMAL = 0, PAUSE = 1, SLOW = 2, FAST = 3;
    public static final int BACK = 4, FORWARD = 5, RELEASE = 6;
 
    private static final int MAX_FRAMES = 200;
    private static final int MAX_CHANGES_PER_FRAME = 512;
    private static final int REPLAY_STEPS = 4;
 
    private static final Map<MinecraftServer, Controls> CONTROLS = new WeakHashMap<>();
    private static final Map<ServerWorld, Timeline> TIMELINES = new WeakHashMap<>();
 
    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(ChronoShift::syncClients);
 
        ServerPlayNetworking.registerGlobalReceiver(
                CONTROL, (server, player, handler, buf, responseSender) -> {
                    if (buf.readableBytes() != 1) return;
                    int action = buf.readUnsignedByte();
                    if (action > RELEASE) return;
 
                    server.execute(() -> {
                        if (player.isRemoved()) return;
                        if (!player.hasPermissionLevel(2)
                                && !server.isHost(player.getGameProfile())) return;
 
                        Controls controls = CONTROLS.computeIfAbsent(
                                server, key -> new Controls());
 
                        switch (action) {
                            case NORMAL, SLOW, FAST -> {
                                controls.base = action;
                                controls.held = NORMAL;
                                controls.holder = null;
                            }
                            case PAUSE -> {
                                controls.base = controls.base == PAUSE ? NORMAL : PAUSE;
                                controls.held = NORMAL;
                                controls.holder = null;
                            }
                            case BACK, FORWARD -> {
                                controls.base = PAUSE;
                                controls.held = action;
                                controls.holder = player;
                            }
                            case RELEASE -> {
                                if (controls.holder == player) {
                                    controls.held = NORMAL;
                                    controls.holder = null;
                                }
                            }
                            default -> { }
                        }
                    });
                }
        );
    }
 
    private static void syncClients(MinecraftServer server) {
        Controls controls = CONTROLS.get(server);
        boolean manualClock = controls != null
                && (controls.base != NORMAL || controls.held != NORMAL);
        boolean itemsPaused = controls != null
                && controls.base == PAUSE
                && controls.held != FORWARD;
 
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (!ServerPlayNetworking.canSend(player, PAUSE_STATE)) {
                continue;
            }
 
            var buf = PacketByteBufs.create();
            buf.writeBoolean(itemsPaused);
            ServerPlayNetworking.send(player, PAUSE_STATE, buf);
 
            ServerWorld world = player.getServerWorld();
            boolean clientDaylightCycle = !manualClock
                    && world.getGameRules().getBoolean(GameRules.DO_DAYLIGHT_CYCLE);
 
            player.networkHandler.sendPacket(new WorldTimeUpdateS2CPacket(
                    world.getTime(),
                    world.getTimeOfDay(),
                    clientDaylightCycle
            ));
        }
    }
 
    public static void tickWorld(ServerWorld world, BooleanSupplier keepTicking) {
        Controls controls = CONTROLS.computeIfAbsent(world.getServer(), key -> new Controls());
        Timeline timeline = TIMELINES.computeIfAbsent(world, key -> new Timeline());
 
        if (controls.holder != null
                && world.getServer().getPlayerManager()
                        .getPlayer(controls.holder.getUuid()) != controls.holder) {
            controls.holder = null;
            controls.held = NORMAL;
        }
 
        if (controls.held == BACK || controls.held == FORWARD) {
            boolean backwards = controls.held == BACK;
 
            for (int i = 0; i < REPLAY_STEPS; i++) {
                if (timeline.move(world, backwards)) continue;
                if (backwards) break;
                timeline.simulate(world, keepTicking);
            }
 
            return;
        }
 
        int steps = switch (controls.base) {
            case PAUSE -> 0;
            case FAST -> 4;
            case SLOW -> (++timeline.slowCounter % 4 == 0) ? 1 : 0;
            default -> 1;
        };
 
        for (int i = 0; i < steps; i++) {
            timeline.simulate(world, keepTicking);
        }
    }
 
    public static void rememberBlock(ServerWorld world, BlockPos pos, BlockState previous) {
        Timeline timeline = TIMELINES.get(world);
        if (timeline == null || timeline.pending == null || timeline.overflow) return;
 
        if (timeline.pending.containsKey(pos)) return;
        if (timeline.pending.size() >= MAX_CHANGES_PER_FRAME) {
            timeline.overflow = true;
            return;
        }
 
        timeline.pending.put(pos.toImmutable(), previous);
    }
 
    private static final class Controls {
        int base = NORMAL;
        int held = NORMAL;
        ServerPlayerEntity holder;
    }
 
    private record Change(BlockState before, BlockState after) { }
 
    private record Frame(long beforeTime, long afterTime, Map<BlockPos, Change> changes) { }
 
    private static final class Timeline {
        final Deque<Frame> past = new ArrayDeque<>();
        final Deque<Frame> future = new ArrayDeque<>();
 
        Map<BlockPos, BlockState> pending;
        boolean overflow;
        int slowCounter;
 
        void simulate(ServerWorld world, BooleanSupplier keepTicking) {
            future.clear();
            long beforeTime = world.getTimeOfDay();
 
            pending = new LinkedHashMap<>();
            overflow = false;
            Map<BlockPos, BlockState> before = pending;
 
            try {
                world.tick(keepTicking);
            } finally {
                pending = null;
            }
 
            if (overflow) {
                past.clear();
                return;
            }
 
            Map<BlockPos, Change> changes = new LinkedHashMap<>();
 
            for (var entry : before.entrySet()) {
                BlockState oldState = entry.getValue();
                BlockState newState = world.getBlockState(entry.getKey());
 
                if (oldState != newState
                        && !oldState.hasBlockEntity() && !newState.hasBlockEntity()) {
                    changes.put(entry.getKey(), new Change(oldState, newState));
                }
            }
 
            past.addLast(new Frame(beforeTime, world.getTimeOfDay(), changes));
            if (past.size() > MAX_FRAMES) {
                past.removeFirst();
            }
        }
 
        boolean move(ServerWorld world, boolean backwards) {
            Deque<Frame> source = backwards ? past : future;
            Deque<Frame> destination = backwards ? future : past;
            Frame frame = source.pollLast();
 
            if (frame == null) {
                return false;
            }
 
            world.setTimeOfDay(backwards ? frame.beforeTime() : frame.afterTime());
 
            for (var entry : frame.changes().entrySet()) {
                BlockPos pos = entry.getKey();
                Change change = entry.getValue();
                BlockState expected = backwards ? change.after() : change.before();
                BlockState target = backwards ? change.before() : change.after();
 
                if (!world.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)
                        || world.getBlockState(pos) != expected) {
                    continue;
                }
 
                world.setBlockState(
                        pos,
                        target,
                        Block.NOTIFY_LISTENERS | Block.FORCE_STATE | Block.SKIP_DROPS
                );
            }
 
            destination.addLast(frame);
            return true;
        }
    }
}
