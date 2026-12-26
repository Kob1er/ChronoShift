package dev.chronoshift.client;

import dev.chronoshift.ChronoShift;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public final class ChronoShiftClient implements ClientModInitializer {
    private static boolean itemsPaused;
    private int held = ChronoShift.NORMAL;

    public static boolean areItemsPaused() {
        return itemsPaused;
    }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(
                ChronoShift.PAUSE_STATE,
                (client, handler, buf, responseSender) -> {
                    if (buf.readableBytes() != 1) return;
                    boolean paused = buf.readBoolean();

                    client.execute(() -> {
                        if (client.getNetworkHandler() == handler) {
                            itemsPaused = paused;
                        }
                    });
                }
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            itemsPaused = false;
            held = ChronoShift.NORMAL;
        });

        KeyBinding pause = bind("pause", GLFW.GLFW_KEY_KP_0);
        KeyBinding slow = bind("slow", GLFW.GLFW_KEY_KP_1);
        KeyBinding fast = bind("fast", GLFW.GLFW_KEY_KP_2);
        KeyBinding back = bind("back", GLFW.GLFW_KEY_KP_4);
        KeyBinding normal = bind("normal", GLFW.GLFW_KEY_KP_5);
        KeyBinding forward = bind("forward", GLFW.GLFW_KEY_KP_6);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || !ClientPlayNetworking.canSend(ChronoShift.CONTROL)) {
                held = ChronoShift.NORMAL;
                return;
            }

            if (client.currentScreen != null) {
                updateHeld(ChronoShift.NORMAL);
                return;
            }

            drain(pause, ChronoShift.PAUSE);
            drain(slow, ChronoShift.SLOW);
            drain(fast, ChronoShift.FAST);
            drain(normal, ChronoShift.NORMAL);

            while (back.wasPressed()) { }
            while (forward.wasPressed()) { }

            int desired = back.isPressed() ? ChronoShift.BACK
                    : forward.isPressed() ? ChronoShift.FORWARD
                    : ChronoShift.NORMAL;

            updateHeld(desired);
        });
    }

    private static KeyBinding bind(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chronoshift." + name,
                InputUtil.Type.KEYSYM,
                key,
                "category.chronoshift"
        ));
    }

    private void drain(KeyBinding binding, int action) {
        if (!binding.wasPressed()) {
            return;
        }

        while (binding.wasPressed()) { }
        send(action);
        held = ChronoShift.NORMAL;
    }

    private void updateHeld(int desired) {
        if (held == desired) {
            return;
        }

        send(desired == ChronoShift.NORMAL ? ChronoShift.RELEASE : desired);
        held = desired;
    }

    private static void send(int action) {
        var buf = PacketByteBufs.create();
        buf.writeByte(action);
        ClientPlayNetworking.send(ChronoShift.CONTROL, buf);
    }
}
