package com.example.autofriend;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class AutoFriendMod implements ClientModInitializer {
    public static final String MOD_ID = "autofriend";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** Valid Minecraft usernames only (skips NPCs / fake tab entries like "§8Shop"). */
    private static final Pattern VALID_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final int JOIN_GRACE_TICKS = 100; // wait 5s after joining before scanning
    private static final int SCAN_INTERVAL_TICKS = 40;

    private AutoFriendConfig config;
    private final Deque<String> queue = new ArrayDeque<>();
    private final Set<String> queued = new HashSet<>();
    private int scanTimer = 0;
    private int sendTimer = 0;

    @Override
    public void onInitializeClient() {
        config = AutoFriendConfig.load();

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> resetState(-JOIN_GRACE_TICKS));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> resetState(0));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> registerCommands(dispatcher));
    }

    private void resetState(int scanStart) {
        queue.clear();
        queued.clear();
        scanTimer = scanStart;
        sendTimer = 0;
    }

    private String serverKey(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        return server != null ? server.ip.toLowerCase(Locale.ROOT) : "singleplayer";
    }

    private void onTick(Minecraft mc) {
        if (!config.enabled || mc.player == null) return;
        ClientPacketListener conn = mc.getConnection();
        if (conn == null) return;

        if (++scanTimer >= SCAN_INTERVAL_TICKS) {
            scanTimer = 0;
            scan(mc, conn);
        }

        int delayTicks = config.delaySeconds * 20;
        if (sendTimer < delayTicks) sendTimer++;
        if (sendTimer >= delayTicks && !queue.isEmpty()) {
            String name = queue.poll();
            queued.remove(name.toLowerCase(Locale.ROOT));
            conn.sendCommand("friends add " + name);
            config.handledFor(serverKey(mc)).add(name.toLowerCase(Locale.ROOT));
            config.save();
            sendTimer = 0;
        }
    }

    private void scan(Minecraft mc, ClientPacketListener conn) {
        String self = mc.getUser().getName();
        Set<String> handled = config.handledFor(serverKey(mc));

        for (PlayerInfo info : conn.getOnlinePlayers()) {
            String name = info.getProfile().name();
            if (name == null || !VALID_NAME.matcher(name).matches()) continue;
            if (name.equalsIgnoreCase(self)) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (handled.contains(lower) || queued.contains(lower)) continue;
            queue.add(name);
            queued.add(lower);
        }
    }

    private void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommandManager.literal("autofriend")
            .executes(ctx -> {
                status(ctx.getSource());
                return 1;
            })
            .then(ClientCommandManager.literal("on").executes(ctx -> {
                config.enabled = true;
                config.save();
                ctx.getSource().sendFeedback(Component.literal("[AutoFriend] Enabled"));
                return 1;
            }))
            .then(ClientCommandManager.literal("off").executes(ctx -> {
                config.enabled = false;
                config.save();
                queue.clear();
                queued.clear();
                ctx.getSource().sendFeedback(Component.literal("[AutoFriend] Disabled"));
                return 1;
            }))
            .then(ClientCommandManager.literal("delay")
                .then(ClientCommandManager.argument("seconds", IntegerArgumentType.integer(1, 120))
                    .executes(ctx -> {
                        config.delaySeconds = IntegerArgumentType.getInteger(ctx, "seconds");
                        config.save();
                        ctx.getSource().sendFeedback(Component.literal(
                            "[AutoFriend] Delay set to " + config.delaySeconds + "s"));
                        return 1;
                    })))
            .then(ClientCommandManager.literal("reset").executes(ctx -> {
                config.handledFor(serverKey(Minecraft.getInstance())).clear();
                config.save();
                ctx.getSource().sendFeedback(Component.literal(
                    "[AutoFriend] Cleared the sent list for this server"));
                return 1;
            })));
    }

    private void status(FabricClientCommandSource src) {
        Minecraft mc = Minecraft.getInstance();
        src.sendFeedback(Component.literal(String.format(
            "[AutoFriend] %s | delay %ds | queued %d | sent on this server %d",
            config.enabled ? "ON" : "OFF",
            config.delaySeconds,
            queue.size(),
            config.handledFor(serverKey(mc)).size())));
        src.sendFeedback(Component.literal("Usage: /autofriend [on|off|delay <s>|reset]"));
    }
}
