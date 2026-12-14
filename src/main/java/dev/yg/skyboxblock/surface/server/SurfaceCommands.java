package dev.yg.skyboxblock.surface.server;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.yg.skyboxblock.SkyStyle;
import dev.yg.skyboxblock.custom.CustomSkyRegistry;
import dev.yg.skyboxblock.surface.SurfaceModel;
import dev.yg.skyboxblock.surface.SurfaceRepository;
import dev.yg.skyboxblock.surface.network.SurfaceWire;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Vanilla-serializable argument types, with dynamic server-side suggestions. */
public final class SurfaceCommands {
    private static final int PAGE_SIZE = 12;
    private static final List<String> SHAPES = List.of("plane", "cylinder", "sphere");
    private static final List<String> SIDES = List.of("front", "back", "both");

    // A single backend for all aliases; the alternate constructor lets the headless regression use a real file.
    interface Backend {
        SurfaceRepository repo(CommandSourceStack source) throws IOException;
        SurfaceRepository.Change apply(CommandSourceStack source, String action, String target, Map<String, String> values) throws IOException;
        default String dimension(CommandSourceStack source) { return source.getLevel().dimension().location().toString(); }
        default void give(CommandSourceStack source, ServerPlayer player, String name) throws IOException {
            SurfaceServer.give(source.getServer(), player, name);
        }
    }
    private final Backend backend;
    SurfaceCommands(Backend backend) { this.backend = backend; }

    public static CommandDispatcher<CommandSourceStack> buildTree(CommandDispatcher<CommandSourceStack> dispatcher) {
        return new SurfaceCommands(new Backend() {
            @Override public SurfaceRepository repo(CommandSourceStack source) throws IOException {
                return SurfaceServer.repository(source.getServer());
            }
            @Override public SurfaceRepository.Change apply(CommandSourceStack source, String action, String target,
                                                             Map<String, String> values) throws IOException {
                var entity = source.getEntity();
                String actor = entity != null ? entity.getUUID().toString()
                        : "Server".equals(source.getTextName()) ? "console"
                        : "command:" + source.getTextName() + '@' + dimension(source) + ':' + source.getPosition();
                return SurfaceServer.apply(source.getServer(), actor, action, target, values, -1);
            }
        }).register(dispatcher);
    }

    CommandDispatcher<CommandSourceStack> register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("skyboxblock").then(root("surface")).then(root("plane")));
        dispatcher.register(root("skyboxsurface"));
        return dispatcher;
    }

    private LiteralArgumentBuilder<CommandSourceStack> root(String name) {
        return Commands.literal(name).executes(ctx -> say(ctx.getSource(),
                "surface: list/show; create/set/transform/delete/duplicate/array/group/template/undo/redo/give (permission level 2). "
                        + "Quote names with spaces, #group, tag:label, and ids:UUID,UUID.", 1))
                .then(listNode())
                .then(Commands.literal("show").then(target(false).executes(guard(c -> show(c.getSource(), str(c, "target"))))))
                .then(edit("create").then(createShape("plane")).then(createShape("cylinder")).then(createShape("sphere")))
                .then(edit("set").then(setNode()))
                .then(edit("transform").then(transformNode()))
                .then(edit("delete").then(target(true).executes(mutation("delete", "target", c -> Map.of()))))
                .then(edit("duplicate").then(duplicateNode()))
                .then(edit("array").then(target(true).then(chain(mutation("array", "target",
                        c -> merge(ints(c, "countX", "countY", "countZ"), doubles(c, "gapX", "gapY", "gapZ"))),
                        count("countX"), count("countY"), count("countZ"), number("gapX"), number("gapY"), number("gapZ")))))
                .then(groupNode()).then(templateNode())
                .then(edit("undo").executes(mutation("undo", null, c -> Map.of())))
                .then(edit("redo").executes(mutation("redo", null, c -> Map.of())))
                .then(edit("give").executes(give(null, false))
                        .then(Commands.literal("editor").executes(give(null, false))
                                .then(Commands.argument("player", EntityArgument.player()).executes(give(null, true))))
                        .then(Commands.literal("template").then(templateName().executes(give("template", false))
                                .then(Commands.argument("player", EntityArgument.player()).executes(give("template", true))))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> listNode() {
        var dimension = Commands.argument("dimension", DimensionArgument.dimension())
                .executes(guard(c -> list(c.getSource(), dimensionArgument(c), 1)))
                .then(page().executes(guard(c -> list(c.getSource(), dimensionArgument(c), page(c)))));
        return Commands.literal("list").executes(guard(c -> list(c.getSource(), null, 1)))
                .then(page().executes(guard(c -> list(c.getSource(), null, page(c)))))
                .then(Commands.literal("dimension").then(dimension));
    }

    private LiteralArgumentBuilder<CommandSourceStack> createShape(String shape) {
        var name = text("name").executes(mutation("create", null, c -> create(c, shape, c.getSource().getPosition())));
        var pos = Commands.argument("position", Vec3Argument.vec3(false))
                .executes(mutation("create", null, c -> create(c, shape, Vec3Argument.getVec3(c, "position"))));
        addCreateOptions(name, shape, c -> c.getSource().getPosition());
        addCreateOptions(pos, shape, c -> Vec3Argument.getVec3(c, "position"));
        // Brigadier then(builder) builds immediately: finish the position subtree first.
        name.then(Commands.literal("at").then(pos));
        return Commands.literal(shape).then(name);
    }

    private void addCreateOptions(ArgumentBuilder<CommandSourceStack, ?> parent, String shape,
                                  Function<CommandContext<CommandSourceStack>, Vec3> position) {
        String[] keys = switch (shape) {
            case "plane" -> new String[]{"width", "height"};
            case "cylinder" -> new String[]{"radius", "height", "arc"};
            default -> new String[]{"radius", "arc", "latitudeMin", "latitudeMax"};
        };
        var size = Commands.literal("size");
        var tail = sizeTail(keys, mutation("create", null, c -> merge(create(c, shape, position.apply(c)), doubles(c, keys))));
        tail.then(Commands.literal("rotation").then(chain(mutation("create", null, c -> merge(
                merge(create(c, shape, position.apply(c)), doubles(c, keys)), doubles(c, "yaw", "pitch", "roll"))),
                number("yaw"), number("pitch"), number("roll"))));
        ArgumentBuilder<CommandSourceStack, ?> sizeArgs = tail;
        for (int i = keys.length - 2; i >= 0; i--) sizeArgs = number(keys[i]).then(sizeArgs);
        parent.then(size.then(sizeArgs));
        parent.then(Commands.literal("rotation").then(chain(mutation("create", null, c -> merge(
                create(c, shape, position.apply(c)), doubles(c, "yaw", "pitch", "roll"))),
                number("yaw"), number("pitch"), number("roll"))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Double> sizeTail(String[] keys, Command<CommandSourceStack> run) {
        return number(keys[keys.length - 1]).executes(run);
    }

    private Map<String, String> create(CommandContext<CommandSourceStack> c, String shape, Vec3 pos) {
        return merge(Map.of("name", str(c, "name"), "shape", shape, "dimension", backend.dimension(c.getSource())), xyz(pos));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> setNode() {
        var target = target(true);
        for (String key : List.of("x", "y", "z", "yaw", "pitch", "roll", "width", "height",
                "radius", "arc", "latitudeMin", "latitudeMax"))
            target.then(Commands.literal(key).then(number(key).executes(mutation("update", "target", c -> doubles(c, key)))));
        for (String key : List.of("segments", "rings"))
            target.then(Commands.literal(key).then(count(key).executes(mutation("update", "target", c -> ints(c, key)))));
        for (String key : List.of("enabled", "locked"))
            target.then(Commands.literal(key).then(Commands.argument(key, BoolArgumentType.bool())
                    .executes(mutation("update", "target", c -> Map.of(key, Boolean.toString(BoolArgumentType.getBool(c, key)))))));
        for (String key : List.of("name", "group", "tags"))
            target.then(Commands.literal(key).then(text(key).executes(mutation("update", "target", c -> Map.of(key, str(c, key))))));
        for (String key : List.of("shape", "sides")) {
            var parent = Commands.literal(key);
            for (String value : key.equals("shape") ? SHAPES : SIDES)
                parent.then(Commands.literal(value).executes(mutation("update", "target", c -> Map.of(key, value))));
            target.then(parent);
        }
        for (String key : List.of("frontStyle", "backStyle")) {
            var style = Commands.literal(key);
            style.then(Commands.argument("style", ResourceLocationArgument.id())
                    .suggests((c, b) -> styleSuggestions(b))
                    .executes(mutation("update", "target", c -> Map.of(key, ResourceLocationArgument.getId(c, "style").toString()))));
            if (key.equals("backStyle")) style.then(Commands.literal("same").executes(mutation("update", "target", c -> Map.of(key, "same"))));
            target.then(style);
        }
        target.then(Commands.literal("dimension").then(Commands.argument("dimension", DimensionArgument.dimension())
                .executes(mutation("update", "target", c -> Map.of("dimension", dimensionArgument(c))))));
        target.then(Commands.literal("position").then(Commands.argument("position", Vec3Argument.vec3(false))
                .executes(mutation("update", "target", c -> xyz(Vec3Argument.getVec3(c, "position"))))));
        target.then(Commands.literal("json").then(Commands.argument("properties", StringArgumentType.greedyString())
                .executes(mutation("update", "target", c -> SurfaceWire.requestValues("update", str(c, "target"), str(c, "properties"))))));
        return target;
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> transformNode() {
        var dz = number("dz").executes(mutation("transform", "target", c -> doubles(c, "dx", "dy", "dz")));
        return target(true).then(Commands.literal("move").then(number("dx").then(number("dy").then(dz.then(rotation(true))))))
                .then(rotation(false));
    }

    private LiteralArgumentBuilder<CommandSourceStack> rotation(boolean includeMove) {
        Properties rotation = c -> includeMove ? doubles(c, "dx", "dy", "dz", "yaw", "pitch", "roll")
                : doubles(c, "yaw", "pitch", "roll");
        var pivot = Commands.literal("around").then(Commands.argument("pivot", Vec3Argument.vec3(false))
                .executes(mutation("transform", "target", c -> {
                    var p = Vec3Argument.getVec3(c, "pivot");
                    return merge(rotation.get(c), Map.of("pivotX", String.valueOf(p.x),
                            "pivotY", String.valueOf(p.y), "pivotZ", String.valueOf(p.z)));
                })));
        var roll = number("roll").executes(mutation("transform", "target", rotation)).then(pivot);
        return Commands.literal("rotate").then(number("yaw").then(number("pitch").then(roll)));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> duplicateNode() {
        var rename = Commands.literal("as").then(text("name").executes(mutation("duplicate", "target",
                c -> Map.of("name", str(c, "name")))));
        var offset = number("dz").executes(mutation("duplicate", "target", c -> doubles(c, "dx", "dy", "dz")))
                .then(Commands.literal("as").then(text("name").executes(mutation("duplicate", "target",
                        c -> merge(doubles(c, "dx", "dy", "dz"), Map.of("name", str(c, "name")))))));
        return target(true).executes(mutation("duplicate", "target", c -> Map.of()))
                .then(rename).then(Commands.literal("offset").then(number("dx").then(number("dy").then(offset))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> groupNode() {
        return Commands.literal("group").then(Commands.literal("list").executes(guard(c -> groups(c.getSource(), 1)))
                        .then(page().executes(guard(c -> groups(c.getSource(), page(c))))))
                .then(edit("set").then(target(true).then(text("group").suggests((c, b) -> completeRepo(c, b, this::groupNames))
                        .executes(mutation("update", "target", c -> Map.of("group", str(c, "group")))))))
                .then(edit("clear").then(target(true).executes(mutation("update", "target", c -> Map.of("group", "")))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> templateNode() {
        var pos = Commands.argument("position", Vec3Argument.vec3(false)).executes(mutation("template_place", null, this::place));
        var roll = number("roll").executes(mutation("template_place", null,
                c -> merge(place(c), doubles(c, "yaw", "pitch", "roll"))))
                .then(Commands.literal("group").then(text("group").executes(mutation("template_place", null,
                        c -> merge(merge(place(c), doubles(c, "yaw", "pitch", "roll")), Map.of("group", str(c, "group")))))));
        pos.then(Commands.literal("rotation").then(number("yaw").then(number("pitch").then(roll))));
        pos.then(Commands.literal("group").then(text("group").executes(mutation("template_place", null,
                c -> merge(place(c), Map.of("group", str(c, "group")))))));
        return Commands.literal("template").then(Commands.literal("list").executes(guard(c -> templates(c.getSource(), 1)))
                        .then(page().executes(guard(c -> templates(c.getSource(), page(c))))))
                .then(edit("save").then(target(true).then(templateName().executes(mutation("template_save", "target",
                        c -> Map.of("name", str(c, "template")))))))
                .then(edit("place").then(templateName().then(pos)))
                .then(edit("card").then(templateName().executes(give("template", false))
                        .then(Commands.argument("player", EntityArgument.player()).executes(give("template", true)))));
    }

    private Map<String, String> place(CommandContext<CommandSourceStack> c) {
        return merge(Map.of("name", str(c, "template"), "dimension", backend.dimension(c.getSource())), xyz(Vec3Argument.getVec3(c, "position")));
    }

    private Command<CommandSourceStack> give(String template, boolean explicitPlayer) {
        return guard(c -> {
            var player = explicitPlayer ? EntityArgument.getPlayer(c, "player") : c.getSource().getPlayerOrException();
            String name = template == null ? null : str(c, template);
            backend.give(c.getSource(), player, name);
            return say(c.getSource(), "Gave " + (name == null ? "surface editor" : "template card " + name)
                    + " to " + player.getScoreboardName(), 1);
        });
    }

    private Command<CommandSourceStack> mutation(String action, String target, Properties values) {
        return guard(c -> {
            var change = backend.apply(c.getSource(), action, target == null ? "" : str(c, target), values.get(c));
            return say(c.getSource(), change.message() + " (revision " + change.revision() + ")", Math.max(1, change.affected()));
        });
    }

    @FunctionalInterface private interface Properties { Map<String, String> get(CommandContext<CommandSourceStack> c) throws CommandSyntaxException; }
    @FunctionalInterface private interface Operation { int run(CommandContext<CommandSourceStack> c) throws IOException, CommandSyntaxException; }
    private static Command<CommandSourceStack> guard(Operation operation) {
        return c -> {
            try { return operation.run(c); }
            catch (IOException error) {
                SurfaceServer.LOGGER.error("Surface command failed for {}", c.getSource().getTextName(), error);
                c.getSource().sendFailure(Component.literal("Surface storage error: " + SurfaceServer.message(error)));
                return 0;
            } catch (IllegalArgumentException error) {
                c.getSource().sendFailure(Component.literal(SurfaceServer.message(error)));
                return 0;
            }
        };
    }

    private int list(CommandSourceStack source, String dimension, int page) throws IOException {
        var repo = backend.repo(source);
        var rows = repo.list().stream().filter(s -> dimension == null || s.dimension().equals(dimension)).map(SurfaceCommands::brief).toList();
        return listPage(source, "Surfaces (revision " + repo.revision() + ")", rows, page);
    }

    private int show(CommandSourceStack source, String target) throws IOException {
        var spec = backend.repo(source).find(target);
        if (spec == null) throw new IllegalArgumentException("Unknown surface: " + target);
        say(source, brief(spec), 1);
        var properties = spec.properties().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue()).toList();
        for (int i = 0; i < properties.size(); i += 4)
            say(source, String.join(" | ", properties.subList(i, Math.min(i + 4, properties.size()))), 1);
        return 1;
    }

    private int groups(CommandSourceStack source, int page) throws IOException {
        return listPage(source, "Surface groups", groupNames(backend.repo(source)), page);
    }

    private int templates(CommandSourceStack source, int page) throws IOException {
        return listPage(source, "Surface templates", backend.repo(source).templates().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + " (" + e.getValue().size() + " surfaces)").toList(), page);
    }

    private static int listPage(CommandSourceStack source, String title, List<String> rows, int page) {
        int pages = Math.max(1, (rows.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) throw new IllegalArgumentException("Page out of range (1-" + pages + ")");
        int start = (page - 1) * PAGE_SIZE;
        say(source, title + ": " + rows.size() + " | page " + page + '/' + pages, 1);
        rows.subList(start, Math.min(start + PAGE_SIZE, rows.size())).forEach(row -> say(source, row, 1));
        return Math.max(1, rows.size());
    }

    private static String brief(SurfaceModel.Spec s) {
        return s.name() + " [" + s.id() + "] " + s.shape() + " @ " + s.dimension() + " (" + s.x() + ", " + s.y() + ", " + s.z() + ")"
                + (s.group().isEmpty() ? "" : " #" + s.group()) + (s.enabled() ? "" : " [hidden]") + (s.locked() ? " [locked]" : "");
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> target(boolean bulk) {
        return text("target").suggests((c, b) -> completeRepo(c, b, repo -> {
            var choices = new LinkedHashSet<String>();
            if (bulk) choices.add("all");
            for (var s : repo.list()) {
                choices.add(s.name());
                choices.add(s.id());
                if (bulk) {
                    if (!s.group().isEmpty()) choices.add("#" + s.group());
                    s.tags().forEach(tag -> choices.add("tag:" + tag));
                }
            }
            return choices;
        }));
    }

    private List<String> groupNames(SurfaceRepository repo) {
        return repo.list().stream().map(SurfaceModel.Spec::group).filter(s -> !s.isEmpty()).distinct().sorted().toList();
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> templateName() {
        return text("template").suggests((c, b) -> completeRepo(c, b, repo -> repo.templates().keySet()));
    }

    private CompletableFuture<Suggestions> completeRepo(CommandContext<CommandSourceStack> c, SuggestionsBuilder b,
                                                         Function<SurfaceRepository, Collection<String>> choices) {
        try { return complete(b, choices.apply(backend.repo(c.getSource())), true); }
        catch (IOException error) {
            SurfaceServer.LOGGER.debug("Surface completion unavailable", error);
            return b.buildFuture();
        }
    }

    private static CompletableFuture<Suggestions> styleSuggestions(SuggestionsBuilder b) {
        var names = new ArrayList<String>();
        Arrays.stream(SkyStyle.values()).forEach(s -> names.add("skyboxblock:" + s.blockId()));
        CustomSkyRegistry.styles().forEach(s -> names.add(s.id()));
        return complete(b, names, false);
    }

    private static CompletableFuture<Suggestions> complete(SuggestionsBuilder b, Collection<String> choices, boolean quote) {
        String prefix = b.getRemaining().toLowerCase(Locale.ROOT);
        choices.stream().sorted().forEach(value -> {
            String suggestion = quote ? StringArgumentType.escapeIfRequired(value) : value;
            if (suggestion.toLowerCase(Locale.ROOT).startsWith(prefix) || value.toLowerCase(Locale.ROOT).startsWith(prefix)) b.suggest(suggestion);
        });
        return b.buildFuture();
    }

    private static int say(CommandSourceStack source, String message, int result) {
        source.sendSuccess(() -> Component.literal(message), false);
        return result;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> edit(String name) {
        return Commands.literal(name).requires(SurfaceServer::canEdit);
    }
    private static String dimensionArgument(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        return DimensionArgument.getDimension(c, "dimension").dimension().location().toString();
    }
    private static String str(CommandContext<CommandSourceStack> c, String key) { return StringArgumentType.getString(c, key); }
    private static RequiredArgumentBuilder<CommandSourceStack, String> text(String key) { return arg(key, StringArgumentType.string()); }
    private static RequiredArgumentBuilder<CommandSourceStack, Double> number(String key) { return arg(key, DoubleArgumentType.doubleArg()); }
    private static RequiredArgumentBuilder<CommandSourceStack, Integer> count(String key) { return arg(key, IntegerArgumentType.integer(1)); }
    private static RequiredArgumentBuilder<CommandSourceStack, Integer> page() { return count("page"); }
    private static int page(CommandContext<CommandSourceStack> c) { return IntegerArgumentType.getInteger(c, "page"); }
    private static <T> RequiredArgumentBuilder<CommandSourceStack, T> arg(String key, ArgumentType<T> type) { return Commands.argument(key, type); }

    @SafeVarargs private static ArgumentBuilder<CommandSourceStack, ?> chain(Command<CommandSourceStack> run, ArgumentBuilder<CommandSourceStack, ?>... args) {
        ArgumentBuilder<CommandSourceStack, ?> next = args[args.length - 1].executes(run);
        for (int i = args.length - 2; i >= 0; i--) next = args[i].then(next);
        return next;
    }
    private static Map<String, String> xyz(Vec3 pos) { return Map.of("x", String.valueOf(pos.x), "y", String.valueOf(pos.y), "z", String.valueOf(pos.z)); }
    private static Map<String, String> doubles(CommandContext<CommandSourceStack> c, String... keys) {
        var values = new LinkedHashMap<String, String>();
        for (String key : keys) values.put(key, Double.toString(DoubleArgumentType.getDouble(c, key)));
        return values;
    }
    private static Map<String, String> ints(CommandContext<CommandSourceStack> c, String... keys) {
        var values = new LinkedHashMap<String, String>();
        for (String key : keys) values.put(key, Integer.toString(IntegerArgumentType.getInteger(c, key)));
        return values;
    }
    private static Map<String, String> merge(Map<String, String> first, Map<String, String> second) {
        var values = new LinkedHashMap<>(first);
        values.putAll(second);
        return values;
    }
}
