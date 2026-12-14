package dev.yg.skyboxblock.surface.server;

import dev.yg.skyboxblock.surface.SurfaceItems;
import dev.yg.skyboxblock.surface.SurfaceRepository;
import dev.yg.skyboxblock.surface.network.SurfaceRequestPayload;
import dev.yg.skyboxblock.surface.network.SurfaceResultPayload;
import dev.yg.skyboxblock.surface.network.SurfaceSyncPayload;
import dev.yg.skyboxblock.surface.network.SurfaceWire;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Owns one lazily opened surface document per running server. All session work is server-thread confined. */
public final class SurfaceServer {
    static final Logger LOGGER = LoggerFactory.getLogger("skyboxblock/surfaces");
    static final String PERMISSION = "Surface editing requires permission level 2";
    private static final Map<MinecraftServer, Session> SESSIONS = java.util.Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Set<String> ACTIONS = Set.of("create", "update", "delete", "duplicate", "array",
            "transform", "template_save", "template_place", "undo", "redo");
    private static boolean registered;
    private SurfaceServer() {}

    public static synchronized void register() {
        if (registered) return;
        SurfaceItems.register();
        PayloadTypeRegistry.serverboundPlay().register(SurfaceRequestPayload.TYPE, SurfaceRequestPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SurfaceSyncPayload.TYPE, SurfaceSyncPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SurfaceResultPayload.TYPE, SurfaceResultPayload.CODEC);
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> SurfaceCommands.buildTree(dispatcher));
        ServerLifecycleEvents.SERVER_STOPPED.register(SESSIONS::remove);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> join(server, handler));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session session = SESSIONS.get(server);
            if (session != null) session.gates.remove(handler);
        });
        ServerPlayNetworking.registerGlobalReceiver(SurfaceRequestPayload.TYPE, (payload, context) -> {
            var server = context.server();
            var player = context.player();
            var connection = player.connection;
            server.execute(() -> receive(server, player, connection, payload));
        });
        registered = true;
    }

    static boolean canEdit(CommandSourceStack source) { return net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(source.permissions()); }

    private static final class Session {
        final Map<ServerGamePacketListenerImpl, SurfaceRequestGate> gates = new IdentityHashMap<>();
        SurfaceRepository repository;
        IOException loadFailure;
        long lastTransferId;
        long snapshotRevision = -1;
        List<String> snapshot;

        SurfaceRepository repository(MinecraftServer server) throws IOException {
            if (loadFailure != null) throw loadFailure;
            if (repository == null) {
                var path = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig/skyboxblock-surfaces.json");
                try { repository = new SurfaceRepository(path); }
                catch (IOException ex) {
                    LOGGER.error("Failed to open surface document {}; it will not be replaced", path, ex);
                    loadFailure = new IOException("Surface document could not be loaded: " + message(ex), ex);
                    throw loadFailure;
                }
            }
            return repository;
        }

        List<String> snapshot(MinecraftServer server) throws IOException {
            var repo = repository(server);
            if (snapshot == null || snapshotRevision != repo.revision()) {
                snapshot = SurfaceWire.chunks(repo.snapshotJson());
                snapshotRevision = repo.revision();
            }
            return snapshot;
        }
    }

    private static Session session(MinecraftServer server) {
        return SESSIONS.computeIfAbsent(server, ignored -> new Session());
    }

    static SurfaceRepository repository(MinecraftServer server) throws IOException {
        return session(server).repository(server);
    }

    static String message(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private static boolean current(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl handler) {
        return handler != null && player.connection == handler && handler.getPlayer() == player
                && handler.isAcceptingMessages() && server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static void join(MinecraftServer server, ServerGamePacketListenerImpl handler) {
        var player = handler.getPlayer();
        if (!handler.isAcceptingMessages() || !ServerPlayNetworking.canSend(player, SurfaceSyncPayload.TYPE)) return;
        var session = session(server);
        try {
            if (!sendTransfer(player, ++session.lastTransferId, session.snapshot(server)))
                result(player, 0, false, "Could not send surface snapshot");
        } catch (IOException | RuntimeException error) {
            if (error != session.loadFailure) LOGGER.error("Surface JOIN snapshot failed for {}", player.getUUID(), error);
            result(player, 0, false, message(error));
        }
    }

    private static void receive(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl handler,
                                SurfaceRequestPayload payload) {
        if (server.isStopped() || !current(server, player, handler)) return;
        if (!ServerPlayNetworking.canSend(player, SurfaceResultPayload.TYPE)
                || !ServerPlayNetworking.canSend(player, SurfaceSyncPayload.TYPE)) return;
        var session = session(server);
        long now = System.nanoTime();
        var gate = session.gates.computeIfAbsent(handler, ignored -> new SurfaceRequestGate(now));
        String admissionError = gate.admit(payload.requestId(), now);
        if (admissionError != null) {
            refreshAfterRejection(server, player, session, gate, now, false);
            result(player, payload.requestId(), false, admissionError);
            return;
        }
        try {
            String action = payload.action(), target = payload.target();
            boolean resync = "resync".equals(action);
            if (!resync && !canEdit(player.createCommandSourceStack())) throw new IllegalArgumentException(PERMISSION);
            var values = SurfaceWire.requestValues(action, target, payload.json());
            if (resync) {
                if (!target.isEmpty() || !values.isEmpty()) throw new IllegalArgumentException("resync takes no target or properties");
                if (!gate.canResync(now)) {
                    result(player, payload.requestId(), false, "Surface snapshot was just sent; retry shortly");
                    return;
                }
                if (!sendTransfer(player, ++session.lastTransferId, session.snapshot(server))) {
                    result(player, payload.requestId(), false, "Could not send surface snapshot");
                    return;
                }
                gate.onSnapshot(now);
                result(player, payload.requestId(), true, "Surface snapshot sent");
                return;
            }
            if (payload.expectedRevision() < 0) throw new IllegalArgumentException("GUI actions require a document revision");
            var repo = session.repository(server);
            if (payload.expectedRevision() != repo.revision())
                throw new IllegalArgumentException("Surface revision conflict: expected " + payload.expectedRevision()
                        + ", current " + repo.revision());
            String feedback;
            if ("give_editor".equals(action) || "template_card".equals(action)) {
                boolean editor = "give_editor".equals(action);
                if (!values.isEmpty() || (editor && !target.isEmpty()) || (!editor && target.isEmpty()))
                    throw new IllegalArgumentException("Invalid surface item request");
                give(server, player, editor ? null : target);
                feedback = editor ? "Surface editor given" : "Surface template card given: " + target;
            } else {
                if ("template_place".equals(action) && !values.containsKey("dimension")) {
                    values = new java.util.LinkedHashMap<>(values);
                    values.put("dimension", player.createCommandSourceStack().getLevel().dimension().identifier().toString());
                }
                feedback = apply(server, player.getUUID().toString(), action, target, values, payload.expectedRevision()).message();
            }
            result(player, payload.requestId(), true, feedback);
        } catch (IOException | RuntimeException error) {
            if (!(error instanceof IllegalArgumentException) && error != session.loadFailure)
                LOGGER.error("Surface request {} failed for {}", payload.requestId(), player.getUUID(), error);
            refreshAfterRejection(server, player, session, gate, now, true);
            result(player, payload.requestId(), false, message(error));
        }
    }

    private static void refreshAfterRejection(MinecraftServer server, ServerPlayer player, Session session,
                                              SurfaceRequestGate gate, long now, boolean admitted) {
        if (!admitted && !gate.canResync(now)) return;
        try {
            if (sendTransfer(player, ++session.lastTransferId, session.snapshot(server))) gate.onSnapshot(now);
        } catch (IOException | RuntimeException error) {
            if (error != session.loadFailure) LOGGER.error("Surface recovery snapshot failed for {}", player.getUUID(), error);
        }
    }

    static SurfaceRepository.Change apply(MinecraftServer server, String actor, String action, String target,
                                          Map<String, String> values, long expectedRevision) throws IOException {
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("Unknown surface action: " + action);
        if (values.containsKey("id") || values.containsKey("revision"))
            throw new IllegalArgumentException("Surface ID and revision are assigned by the server");
        if ((action.equals("create") || action.equals("undo") || action.equals("redo"))
                && !target.isEmpty()) throw new IllegalArgumentException(action + " takes no target");
        if ((action.equals("delete") || action.equals("undo") || action.equals("redo")) && !values.isEmpty())
            throw new IllegalArgumentException(action + " takes no properties");
        var session = session(server);
        var change = session.repository(server).apply(actor, action, target, values, expectedRevision);
        // Delivery errors cannot turn a durable success into a reported transaction failure.
        try {
            var chunks = SurfaceWire.chunks(change.json());
            long transferId = ++session.lastTransferId;
            for (var player : server.getPlayerList().getPlayers()) {
                if (current(server, player, player.connection)) sendTransfer(player, transferId, chunks);
            }
        } catch (RuntimeException error) {
            LOGGER.error("Committed surface revision {} could not be broadcast", change.revision(), error);
        }
        return change;
    }

    static void give(MinecraftServer server, ServerPlayer player, String template) throws IOException {
        ItemStack stack;
        if (template == null) stack = new ItemStack(SurfaceItems.EDITOR);
        else {
            if (!repository(server).templates().containsKey(template))
                throw new IllegalArgumentException("Unknown surface template: " + template);
            stack = SurfaceItems.templateStack(template);
        }
        if (!player.getInventory().add(stack) || !stack.isEmpty())
            throw new IllegalArgumentException("Inventory is full for " + player.getScoreboardName());
    }

    private static boolean sendTransfer(ServerPlayer player, long transferId, List<String> chunks) {
        try {
            if (!ServerPlayNetworking.canSend(player, SurfaceSyncPayload.TYPE)) return false;
            for (int i = 0; i < chunks.size(); i++)
                ServerPlayNetworking.send(player, new SurfaceSyncPayload(transferId, i, chunks.size(), chunks.get(i)));
            return true;
        } catch (RuntimeException error) {
            LOGGER.warn("Surface transfer {} failed for {}", transferId, player.getUUID(), error);
            return false;
        }
    }

    private static void result(ServerPlayer player, long id, boolean success, String message) {
        try {
            if (ServerPlayNetworking.canSend(player, SurfaceResultPayload.TYPE))
                ServerPlayNetworking.send(player, new SurfaceResultPayload(id, success, SurfaceWire.resultText(message)));
            else if (!success) player.sendSystemMessage(Component.literal(SurfaceWire.resultText(message)));
        } catch (RuntimeException error) {
            LOGGER.warn("Surface result {} failed for {}", id, player.getUUID(), error);
        }
    }
}

