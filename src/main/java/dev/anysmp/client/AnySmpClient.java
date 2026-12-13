package dev.anysmp.client;

import dev.anysmp.Protocol;
import dev.anysmp.net.Payloads;
import net.fabricmc.api.ClientModInitializer;
import dev.anysmp.client.gui.AnySmpScreen;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AnySmpClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("anysmp-client");
    /** Latest server state; the GUI (stage 4) renders from this. */
    public static volatile boolean authorized;
    public static volatile String configJson = "{}";

    @Override
    public void onInitializeClient() {
        Payloads.register();
        // Category constant changed in 1.21.9+; verify against your mappings if this line fails.
        KeyBinding open = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, KeyBinding.Category.MISC));
        // G: with the Totem Of Null in the main hand, a Null throws Strength II / Speed I / Fire Resistance I at you
        KeyBinding nullBuff = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.null_buff", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, KeyBinding.Category.MISC));
        // H: a Null mends your armor
        KeyBinding nullMend = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.null_mend", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, KeyBinding.Category.MISC));
        // Y: with the Totem Of Null in the offhand, a Null comes over and throws Turtle Master at you
        KeyBinding nullTurtle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.null_turtle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Y, KeyBinding.Category.MISC));
        // K: toggle calm, every bot stops fighting and just walks around (Nulls stay near you)
        KeyBinding nullCalm = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.null_calm", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, KeyBinding.Category.MISC));
        // J: toggle formation, your Nulls form a ring around you with shields up
        KeyBinding nullFormation = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.anysmp.null_formation", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, KeyBinding.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (nullCalm.wasPressed())
                if (mc.currentScreen == null && mc.player != null && ClientPlayNetworking.canSend(Payloads.NullCalmC2S.ID))
                    ClientPlayNetworking.send(new Payloads.NullCalmC2S());
            while (nullFormation.wasPressed())
                if (mc.currentScreen == null && mc.player != null && ClientPlayNetworking.canSend(Payloads.NullFormationC2S.ID))
                    ClientPlayNetworking.send(new Payloads.NullFormationC2S());
            while (open.wasPressed()) if (mc.currentScreen == null && mc.player != null) mc.setScreen(new AnySmpScreen());
            while (nullBuff.wasPressed())
                if (mc.currentScreen == null && mc.player != null && ClientPlayNetworking.canSend(Payloads.NullBuffC2S.ID))
                    ClientPlayNetworking.send(new Payloads.NullBuffC2S());
            while (nullTurtle.wasPressed())
                if (mc.currentScreen == null && mc.player != null && ClientPlayNetworking.canSend(Payloads.NullTurtleC2S.ID))
                    ClientPlayNetworking.send(new Payloads.NullTurtleC2S());
            while (nullMend.wasPressed())
                if (mc.currentScreen == null && mc.player != null && ClientPlayNetworking.canSend(Payloads.NullMendC2S.ID))
                    ClientPlayNetworking.send(new Payloads.NullMendC2S());
        });
        ClientPlayNetworking.registerGlobalReceiver(Payloads.HandshakeS2C.ID, (p, ctx) -> {
            authorized = p.authorized();
            LOG.info("Admin handshake: authorized={} ({})", p.authorized(), p.message());
        });
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ConfigSnapshotS2C.ID, (p, ctx) -> configJson = p.json());
        ClientPlayConnectionEvents.JOIN.register((h, s, c) -> {
            authorized = false;
            // Vanilla servers don't have the channel; only send when the server advertises it.
            if (ClientPlayNetworking.canSend(Payloads.HandshakeC2S.ID))
                ClientPlayNetworking.send(new Payloads.HandshakeC2S(Protocol.VERSION));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> { authorized = false; configJson = "{}"; });
    }
}
