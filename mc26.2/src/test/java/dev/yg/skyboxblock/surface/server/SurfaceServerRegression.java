package dev.yg.skyboxblock.surface.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.yg.skyboxblock.surface.SurfaceRepository;
import dev.yg.skyboxblock.surface.network.SurfaceRequestPayload;
import dev.yg.skyboxblock.surface.network.SurfaceResultPayload;
import dev.yg.skyboxblock.surface.network.SurfaceSyncPayload;
import dev.yg.skyboxblock.surface.network.SurfaceWire;
import io.netty.buffer.Unpooled;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Real Javac/Brigadier/netty regression; no server or client process is started. */
public final class SurfaceServerRegression {
    private static int checks;

    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
    private static void bad(Runnable operation, String label) {
        try { operation.run(); }
        catch (IllegalArgumentException expected) { check(true, label); return; }
        throw new AssertionError(label);
    }
    public static void main(String[] args) throws Exception {
        wire();
        admission();
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        command();
        System.out.println("SurfaceServerRegression: " + checks + " checks OK");
    }

    private static void wire() {
        String emoji = new String(Character.toChars(0x1F303));
        String cjk = String.valueOf((char) 0x5929);
        String source = "A".repeat(SurfaceWire.MAX_CHUNK_CHARS - 1) + emoji + cjk.repeat(16100);
        var chunks = SurfaceWire.chunks(source);
        check(chunks.size() == 3 && String.join("", chunks).equals(source), "Unicode multi-part transfer");
        check(chunks.get(0).length() == 15999 && chunks.get(1).startsWith(emoji), "surrogate pair preserved at cut");
        check(chunks.stream().allMatch(s -> s.length() <= 16000 && SurfaceWire.utf8Length(s) > 0), "chunk budgets");
        check(SurfaceWire.utf8Length("a" + emoji + cjk) == 8, "UTF-8 budget is bytes, not chars");
        bad(() -> SurfaceWire.chunks(cjk.repeat(SurfaceWire.MAX_TRANSFER_BYTES / 3 + 1)), "UTF8 transfer cap");
        bad(() -> SurfaceWire.requestValues("update", "a", "{\"x\":1}"), "numeric property rejected");
        bad(() -> SurfaceWire.requestValues("update", "a", "{\"x\":\"1\",\"x\":\"2\"}"), "duplicate property rejected");
        bad(() -> SurfaceWire.requestValues("update", "a", "{\"x\":null}"), "null property rejected");
        bad(() -> SurfaceWire.requestValues("update", "a", "{} {}"), "trailing data rejected");
        bad(() -> SurfaceWire.requestValues("update", "a", "{x:'1'}"), "lenient JSON rejected");
        bad(() -> SurfaceWire.requestValues("update", cjk.repeat(12000), "{}"), "combined request byte cap");
        check(SurfaceWire.requestValues("resync", "", "{}").isEmpty(), "empty parameter map");
        check(SurfaceWire.requestValues("update", "a", "{\"x\":\"1.5\"}").equals(Map.of("x", "1.5")), "typed string map");
        roundTrip(SurfaceRequestPayload.CODEC, new SurfaceRequestPayload(17, 391, "update", cjk, "{\"x\":\"1\"}"));
        for (int i = 0; i < chunks.size(); i++) roundTrip(SurfaceSyncPayload.CODEC, new SurfaceSyncPayload(99, i, chunks.size(), chunks.get(i)));
        roundTrip(SurfaceResultPayload.CODEC, new SurfaceResultPayload(17, false, "revision conflict"));
    }

    private static <T> void roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T expected) {
        var raw = Unpooled.buffer();
        try {
            var buf = new RegistryFriendlyByteBuf(raw, RegistryAccess.EMPTY);
            codec.encode(buf, expected);
            check(expected.equals(codec.decode(buf)) && buf.readableBytes() == 0, "native payload round trip for " + expected.getClass().getSimpleName());
        } finally { raw.release(); }
    }

    private static void admission() {
        var gate = new SurfaceRequestGate(0);
        check(gate.admit(0, 0) != null, "reject non-positive request");
        for (int i = 1; i <= 8; i++) check(gate.admit(i, 0) == null, "admit burst " + i);
        check(gate.admit(9, 0) != null, "burst capped");
        check(gate.admit(9, 250_000_000) != null, "rejected request identifier cannot be replayed");
        check(gate.admit(10, 250_000_000) == null, "one token replenished");
        check(gate.canResync(0), "first snapshot unthrottled");
        gate.onSnapshot(0);
        check(!gate.canResync(999_999_999) && gate.canResync(1_000_000_000), "independent snapshot throttle");
        check(new SurfaceRequestGate(0).admit(1, 0) == null, "new connection fresh namespace");
    }

    private static final class Capture implements CommandSource {
        final List<String> feedback = new ArrayList<>();
        @Override public void sendSystemMessage(Component message) { feedback.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
    private static CommandSourceStack stack(Capture capture, int level) {
        return new CommandSourceStack(capture, Vec3.ZERO, Vec2.ZERO, null, net.minecraft.server.permissions.LevelBasedPermissionSet.forLevel(net.minecraft.server.permissions.PermissionLevel.byId(level)), "regression", Component.literal("regression"), null, null);
    }

    private static void command() throws Exception {
        var dir = Files.createTempDirectory("q1-surface-server-regression");
        var file = dir.resolve("surfaces.json");
        try {
            var repo = new SurfaceRepository(file);
            var writes = new long[1];
            var fail = new boolean[1];
            var commands = new SurfaceCommands(new SurfaceCommands.Backend() {
                @Override public SurfaceRepository repo(CommandSourceStack source) { return repo; }
                @Override public String dimension(CommandSourceStack source) { return "minecraft:overworld"; }
                @Override public SurfaceRepository.Change apply(CommandSourceStack source, String action, String target, Map<String, String> values) throws IOException {
                    if (fail[0]) throw new IOException("injected write error");
                    var change = repo.apply("console", action, target, values, -1);
                    writes[0]++;
                    return change;
                }
            });
            var c = new CommandDispatcher<CommandSourceStack>();
            c.register(Commands.literal("skyboxblock").executes(ctx -> 42).then(Commands.literal("sentinel").executes(ctx -> 43)));
            commands.register(c);
            var capture = new Capture();
            var op = stack(capture, 2);
            var viewer = stack(capture, 0);
            check(c.execute("skyboxblock", viewer) == 42 && c.execute("skyboxblock sentinel", viewer) == 43, "root merge preserves sibling routes");
            check(c.execute("skyboxblock surface list", viewer) > 0, "read without edit permission");
            try { c.execute("skyboxblock plane create plane denied", viewer); throw new AssertionError("permission"); }
            catch (CommandSyntaxException expected) { check(writes[0] == 0, "permission applies to alias"); }
            check(c.execute("skyboxblock surface create plane \"sky wall\" size 12 7 rotation 12 3 4", op) == 1, "typed create plane");
            check(c.execute("skyboxblock plane create cylinder tube size 5 3 180", op) == 1, "typed create cylinder alias");
            check(c.execute("skyboxsurface create sphere ball size 8 270 -75 40", op) == 1, "typed create sphere alias");
            check(c.execute("skyboxsurface create plane positioned at -12.25 141.62 3.5 size 10 8 rotation 20 3 4",op)==1
                    && repo.find("positioned").x()==-12.25 && repo.find("positioned").width()==10 && repo.find("positioned").yaw()==20,
                    "position subtree retains size and rotation branches after Brigadier build");
            check(c.execute("skyboxsurface create cylinder placed_tube at 4 5 6 size 7 9 120",op)==1
                    && repo.find("placed_tube").z()==6 && repo.find("placed_tube").arc()==120,
                    "positioned cylinder accepts dimensions");
            check(c.execute("skyboxsurface create sphere placed_ball at 9 8 7 size 4 360 -90 90",op)==1
                    && repo.find("placed_ball").y()==8 && repo.find("placed_ball").latitudeMin()==-90,
                    "positioned sphere accepts dimensions");
            check(c.execute("skyboxsurface set ball enabled false", op) == 1 && !repo.find("ball").enabled(), "typed bool");
            check(c.execute("skyboxsurface set ball frontStyle skyboxblock:dusk_sky_block", op) == 1, "typed identifier");
            check(c.execute("skyboxsurface group set ball dome", op) == 1, "group assignment");
            check(c.execute("skyboxsurface transform \"#dome\" move 1 -3 5", op) == 1 && repo.find("ball").y() == -3, "quoted bulk selector and numeric transform");
            long beforeTransform = repo.revision();
            check(c.execute("skyboxsurface transform ball move 2 0 0 rotate 30 0 0 around 0 0 0", op) == 1
                    && repo.revision() == beforeTransform + 1 && Math.abs(repo.find("ball").yaw() - 30) < 1E-6,
                    "typed transform rotation and translation are one revision");
            check(c.execute("skyboxsurface duplicate tube offset 0 15 0 as Tube2", op) == 1 && repo.find("Tube2").y() == 15, "typed duplicate");
            check(c.execute("skyboxsurface array tube 2 1 1 10 0 0", op) == 1, "typed array counts and gaps");
            check(c.execute("skyboxsurface template save \"#dome\" stencil", op) > 0, "template save");
            check(c.execute("skyboxsurface template place stencil 40 65 90 group second", op) == 1, "template place: " + capture.feedback);
            check(c.execute("skyboxsurface undo", op) > 0 && c.execute("skyboxsurface redo", op) > 0, "undo and redo");
            check(c.execute("skyboxsurface show \"sky wall\"", viewer) == 1, "quoted show target");
            check(suggestions(c, op, "skyboxsurface set sky").contains("\"sky wall\""), "target tab completion quotes spaces");
            check(suggestions(c, op, "skyboxsurface set ball sides " ).containsAll(List.of("front", "back", "both")), "typed enum suggestions");
            check(suggestions(c, op, "skyboxsurface template place st" ).contains("stencil"), "template tab completion");
            long revision = repo.revision();
            check(c.execute("skyboxsurface set ball width -1", op) == 0 && repo.revision() == revision, "invalid mutation is atomic");
            fail[0] = true;
            check(c.execute("skyboxsurface delete ball", op) == 0 && repo.revision() == revision && repo.find("ball") != null, "IO failure is not success");
            check(capture.feedback.stream().anyMatch(s -> s.contains("injected write error")), "IO error reaches command source");
            check(new SurfaceRepository(file).revision() == revision, "document revision persisted");
        } finally {
            try (var files = Files.list(dir)) { for (Path p : files.toList()) Files.deleteIfExists(p); }
            Files.deleteIfExists(dir);
        }
    }

    private static List<String> suggestions(CommandDispatcher<CommandSourceStack> commands, CommandSourceStack src, String text) {
        return commands.getCompletionSuggestions(commands.parse(text, src)).join().getList().stream().map(s -> s.getText()).toList();
    }
}

