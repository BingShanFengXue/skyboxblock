package dev.yg.skyboxblock.client.surface;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import dev.yg.skyboxblock.surface.SurfaceClientState;
import dev.yg.skyboxblock.surface.SurfaceItems;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;
import dev.yg.skyboxblock.surface.network.SurfaceRequestPayload;
import dev.yg.skyboxblock.surface.network.SurfaceResultPayload;
import dev.yg.skyboxblock.surface.network.SurfaceSyncPayload;
import dev.yg.skyboxblock.surface.network.SurfaceWire;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SurfaceEditorClient {
    static final SurfaceClientState STATE = SurfaceClientState.INSTANCE;
    private static final Gson GSON = new Gson();
    private static final SurfaceTransfers TRANSFERS = new SurfaceTransfers();
    private static final SurfaceFeedback FEEDBACK = new SurfaceFeedback();
    private static final long SECOND = 1_000_000_000L;
    private static boolean registered;
    private static long requestId, retryAt, resyncId, requestDeadline, aimHintUntil;
    private static Pending pending;
    private static Aim aim;
    private static final SurfacePlacement.Gesture gesture = new SurfacePlacement.Gesture();
    private static ItemStack grabbedTool;
    private static net.minecraft.world.InteractionHand grabbedHand;
    private static net.minecraft.client.multiplayer.ClientLevel grabbedWorld;
    private static SurfacePlacement.Drag drag;
    private static long dragRequest;
    private static Spec cornerGuide;
    private static SurfaceScreen hidden;
    private static String hiddenDimension = "", markerDimension = "";
    private static Vec3 firstMarker, secondMarker, centerMarker, targetMarker;
    private static Spec hovered;
    private static List<Spec> heldGuides = List.of();
    static boolean pending() { return pending != null; }
    private static Component aimHint;
    private static List<SurfaceGuides.Line> pointLines = List.of();
    record Point(Vec3 pos, double yaw, double pitch, String dimension) {}
    record Aim(SurfaceScreen screen, String mode, String dimension, Point first) {}
    private record Pending(long id, Runnable success) {}

    private SurfaceEditorClient() {}
    public static void register() {
        if (registered) return;
        registered = true;
        ClientPlayNetworking.registerGlobalReceiver(SurfaceSyncPayload.TYPE, (p, ctx) -> receive(p));
        ClientPlayNetworking.registerGlobalReceiver(SurfaceResultPayload.TYPE, (p, ctx) -> result(p));
        ClientPlayConnectionEvents.INIT.register((handler, client) -> clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> retryAt = System.nanoTime() + 2 * SECOND);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
        KeyMapping shortcut = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.skyboxblock.surface_editor", GLFW.GLFW_KEY_UNKNOWN, "key.categories.misc"));
        SurfaceHud.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            tick(client);
            while (shortcut.consumeClick()) if (drag==null && client.player != null && client.screen == null) {
                if (hidden != null) restoreGui();
                else if (aim == null) open(); else captureCurrent();
            }
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            var stack = player.getItemInHand(hand);
            return level.isClientSide() && use(player, stack, null, null)
                    ? InteractionResultHolder.consume(stack) : InteractionResultHolder.pass(stack);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                level.isClientSide() && use(player, player.getItemInHand(hand), hit.getLocation(), hit)
                        ? InteractionResult.CONSUME : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                level.isClientSide() && use(player, player.getItemInHand(hand), hit == null ? entity.position() : hit.getLocation(), null)
                        ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    private static boolean available() {
        return Minecraft.getInstance().getConnection()!=null && SurfaceGridSettings.options().draggable() && FEEDBACK.ready()
                && ClientPlayNetworking.canSend(SurfaceRequestPayload.TYPE);
    }
    private static Component modeLabel() { return message(gesture.moving()?"move_mode":"edit_mode"); }

    public static boolean interceptUse() {
        if (!registered) return false;
        Minecraft mc=Minecraft.getInstance();
        var p=mc.player;
        if (p==null || mc.level==null || mc.screen!=null) return false;
        if (gesture.latched() || drag!=null) return true;
        if (!holdingEditor(p) || p.isSpectator() || !p.isAlive()) return false;
        if (!mc.isWindowActive()) return true;
        var hand=p.getMainHandItem().is(SurfaceItems.EDITOR)?net.minecraft.world.InteractionHand.MAIN_HAND:net.minecraft.world.InteractionHand.OFF_HAND;
        if (hand==net.minecraft.world.InteractionHand.OFF_HAND && aim==null && hidden==null && !gesture.moving()
                && SurfaceItems.templateName(p.getMainHandItem())!=null) return false;
        var block=blockHit(mc);
        Vec3 point=mc.hitResult==null || mc.hitResult.getType()==net.minecraft.world.phys.HitResult.Type.MISS ? null : mc.hitResult.getLocation();
        var stack=p.getItemInHand(hand);
        if (aim!=null || hidden!=null) {
            gesture.press(false,false,available());
            return use(p,stack,point,block);
        }
        Vec3 eye=p.getEyePosition(),look=p.getLookAngle();
        double reach=point==null?128:Math.min(128,eye.distanceTo(point)+.001);
        boolean shift=GLFW.glfwGetKey(mc.getWindow().getWindow(),GLFW.GLFW_KEY_LEFT_SHIFT)==GLFW.GLFW_PRESS;
        boolean visible=shift && pick(reach)!=null;
        switch (gesture.press(shift,visible,available())) {
            case SWITCH -> notice(modeLabel());
            case EDIT -> { return use(p,stack,point,block); }
            case GRAB -> {
                if (pending!=null || STATE.preview()!=null) { notice(message("blocked")); return true; }
                var hit=SurfaceGuides.hit(STATE.list(),dimension(),eye,look,reach,true);
                if (hit==null) { notice(modeLabel()); return true; }
                if (hit.spec().locked()) { notice(message("blocked")); return true; }
                drag=new SurfacePlacement.Drag(hit.spec(),STATE.revision(),hit.point(),look,SurfaceGridSettings.options());
                grabbedHand=hand; grabbedTool=stack; grabbedWorld=mc.level;
                STATE.setPreview(hit.spec()); notice(message("hold"));
            }
            case IGNORE -> { }
        }
        return true;
    }
    private static boolean use(Player player, ItemStack stack, Vec3 hit, BlockHitResult block) {
        Minecraft mc = Minecraft.getInstance();
        if (player != mc.player || mc.screen != null) return false;
        boolean editor = stack.is(SurfaceItems.EDITOR);
        String card = SurfaceItems.templateName(stack);
        if (!editor && card == null) return false;
        if (drag!=null) return true;
        if (hidden != null) {
            if (editor) restoreGui(); else notice(SurfaceText.component("Editor hidden. Press Escape, use the editor, or press its shortcut to return."));
            return true;
        }
        if (player.isSpectator()) return false;
        if (aim != null) {
            if (player.isShiftKeyDown()) resumeAim(true); else capture(hit, block);
        } else {
            double reach = hit == null ? 128 : Math.min(128, player.getEyePosition().distanceTo(hit) + 0.001);
            Point point = point(hit, block, 8);
            clearMarkers(); firstMarker = point.pos(); markerDimension = point.dimension();
            var screen = new SurfaceScreen(point);
            if (card != null) screen.placeTemplate(card);
            else if (!player.isShiftKeyDown()) { Spec selected = pick(reach); if (selected != null) screen.edit(selected); }
            mc.setScreen(screen); updateVisual(mc);
        }
        return true;
    }
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (hidden != null) { restoreGui(); return; }
        var block = blockHit(mc);
        use(mc.player, new ItemStack(SurfaceItems.EDITOR), block == null ? null : block.getLocation(), block);
    }
    public static void openAt(double x, double y, double z, double yaw, double pitch) {
        stopDrag(false);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        aim = null; hidden = null; hiddenDimension = ""; STATE.setPreview(null); clearMarkers();
        firstMarker = new Vec3(x,y,z); markerDimension = dimension();
        mc.setScreen(new SurfaceScreen(new Point(firstMarker, yaw, pitch, dimension())));
        updateVisual(mc);
    }
    private static BlockHitResult blockHit(Minecraft mc) {
        return mc.hitResult instanceof BlockHitResult hit && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit : null;
    }
    private static Point point(Vec3 hit, BlockHitResult block, double distance) {
        var player = Minecraft.getInstance().player;
        Vec3 pos = hit == null ? player.getEyePosition().add(player.getLookAngle().scale(distance)) : hit;
        var orientation = SurfaceGuides.orientation(block == null ? player.getLookAngle().scale(-1)
                : Vec3.atLowerCornerOf(block.getDirection().getNormal()));
        return new Point(pos, orientation.yaw(), orientation.pitch(), dimension());
    }
    static void aim(SurfaceScreen screen, String mode) {
        aimHintUntil = 0; aimHint = null; clearMarkers();
        aim = new Aim(screen, mode, dimension(), null);
        Minecraft.getInstance().setScreen(null); updateVisual(Minecraft.getInstance());
    }
    static boolean retains(SurfaceScreen screen) { return aiming(screen) || hidden == screen; }
    static boolean aiming(SurfaceScreen screen) { return aim != null && aim.screen() == screen; }
    static boolean sessionActive(SurfaceScreen screen) { return openEditor() == screen; }
    static void hide(SurfaceScreen screen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != screen || mc.level == null) return;
        hidden = screen; hiddenDimension = dimension();
        mc.setScreen(null);
        notice(SurfaceText.component("Editor hidden. Press Escape, use the editor, or press its shortcut to return."));
    }
    public static boolean guiHidden() { return hidden != null; }
    public static void restoreGui() {
        if (hidden == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !hiddenDimension.equals(dimension())) { abandonSession(); return; }
        var screen = hidden; hidden = null; hiddenDimension = "";
        screen.preview(); mc.setScreen(screen); screen.restoreInputFocus();
    }
    private static void resumeAim(boolean cancel) {
        var screen = aim.screen(); aim = null; hovered = null; targetMarker = null;
        if (cancel) clearMarkers();
        screen.preview(); Minecraft.getInstance().setScreen(screen); screen.restoreInputFocus(); updateVisual(Minecraft.getInstance());
    }
    private static void captureCurrent() {
        var mc = Minecraft.getInstance(); var block = blockHit(mc);
        capture(block == null ? null : block.getLocation(), block);
    }
    private static Spec pick(double distance) {
        var p = Minecraft.getInstance().player;
        return SurfaceGuides.pick(STATE.list(), dimension(), p.getEyePosition(), p.getLookAngle(), distance);
    }
    private static void capture(Vec3 hit, BlockHitResult block) {
        if (aim == null) return;
        var screen = aim.screen();
        if (!aim.dimension().equals(dimension())) { abandonSession(); return; }
        var player = Minecraft.getInstance().player;
        switch (aim.mode()) {
            case "pick" -> {
                Spec selected = pick(hit == null ? 128 : Math.min(128, player.getEyePosition().distanceTo(hit) + .001));
                if (selected == null) { aimMessage(SurfaceText.component("No visible surface along the crosshair.")); return; }
                screen.edit(selected); firstMarker = new Vec3(selected.x(),selected.y(),selected.z()); markerDimension = dimension();
            }
            case "corners" -> {
                if (aim.first() == null) {
                    var first = screen.firstCorner(point(hit,block,screen.aimDistance()));
                    aim = new Aim(screen,aim.mode(),aim.dimension(),first);
                    firstMarker = first.pos(); markerDimension = dimension();
                    aimMessage(SurfaceText.component("First corner captured. Aim at the same plane and Use again."));
                    updateVisual(Minecraft.getInstance()); return;
                }
                var fit = fitCorners(player);
                if (fit.error() != null) { aimMessage(cornerError(fit.error())); return; }
                screen.corners(aim.first(),fit);
                firstMarker = aim.first().pos(); centerMarker = fit.center();
                secondMarker = centerMarker.scale(2).subtract(firstMarker); markerDimension = dimension();
            }
            default -> {
                var raw = aim.mode().equals("float") ? point(null,null,screen.aimDistance()) : point(hit,block,screen.aimDistance());
                screen.position(raw); firstMarker = screen.displayPoint(raw).pos(); secondMarker = centerMarker = null; markerDimension = dimension();
            }
        }
        resumeAim(false);
    }
    private static SurfaceGuides.Corners fitCorners(Player p) {
        var first=aim.first(); var o=SurfaceGridSettings.options();
        return SurfaceGuides.corners(first.pos(),first.yaw(),first.pitch(),p.getEyePosition(),p.getLookAngle(),128,o.corner(),o,o.auto());
    }
    private static boolean selectingCorners() { return aim!=null && aim.mode().equals("corners"); }
    public static Spec tint() {
        return selectingCorners() && SurfaceGridSettings.options().preview()==SurfaceGridSettings.Preview.TINT?cornerGuide:null;
    }
    private static Component cornerError(SurfaceGuides.CornerError error) {
        return SurfaceText.component(switch(error) {
            case INVALID_RAY -> "Invalid aiming ray.";
            case PARALLEL -> "The crosshair is parallel to the first plane.";
            case OUT_OF_REACH -> "The first plane is behind you or beyond 128 blocks.";
            case SIZE -> "Both plane edges must span 0.0001 to 8192 blocks.";
        });
    }
    private static void aimMessage(Component text) { aimHintUntil=System.nanoTime()+3*SECOND;aimHint=text;notice(text); }
    private static void notice(Component text) { var p=Minecraft.getInstance().player;if(p!=null)p.displayClientMessage(text,true); }
    private static void tick(Minecraft client) {
        long now=System.nanoTime();
        if (TRANSFERS.expire(now)) recover("Surface transfer timed out.");
        if (pending!=null && now>=requestDeadline) recover("Request timed out; check the refreshed document before retrying.");
        if (!FEEDBACK.ready() && client.player!=null && retryAt!=0 && now>=retryAt) sendResync(now);
        if (hidden!=null && (client.level==null || !hiddenDimension.equals(dimension()))) abandonSession();
        if (aim!=null && (client.level==null || !aim.dimension().equals(dimension()))) abandonSession();
        if (hidden!=null && client.screen instanceof PauseScreen) restoreGui();
        dragTick(client);
        updateVisual(client);
    }
    private static Component message(String key,Object... args) { return Component.translatable("skyboxblock.editor."+key,args); }
    private static void stopDrag(boolean announce) {
        if (drag==null) return;
        drag=null; grabbedHand=null; grabbedTool=null; grabbedWorld=null;
        STATE.setPreview(null); heldGuides=List.of();
        if (announce) notice(message("cancelled"));
    }
    private static void dragTick(Minecraft mc) {
        boolean held=mc.options.keyUse.isDown();
        var p=mc.player;
        // Never query the networking API outside a play connection.
        boolean ready=p!=null && mc.level!=null && (!gesture.moving() || available());
        gesture.tick(held,ready);
        if (drag==null) return;
        if (!gesture.moving() || mc.level!=grabbedWorld || mc.screen!=null || openEditor()!=null || !mc.isWindowActive()
                || !p.isAlive() || p.isSpectator() || p.getItemInHand(grabbedHand)!=grabbedTool || !grabbedTool.is(SurfaceItems.EDITOR)
                || !drag.active(dimension(),STATE.revision()) || pending!=null) {
            stopDrag(true); return;
        }
        if (held) {
            Spec next=drag.move(p.getEyePosition(),p.getLookAngle());
            if (next==null) stopDrag(true); else STATE.setPreview(next);
            return;
        }
        // Commit only what the player actually saw, using the revision at pickup.
        var session=drag; Spec next=STATE.preview(); stopDrag(false);
        if (next==null || next.equals(session.source())) return;
        if (submit("update",session.source().id(),SurfacePlacement.coordinates(new Vec3(next.x(),next.y(),next.z())),session.revision(),null)) {
            dragRequest=pending.id(); notice(message("sending"));
        } else notice(Component.literal(statusText()));
    }
    private static void abandonSession() { aim=null;hidden=null;hiddenDimension="";STATE.setPreview(null);STATE.select(null);clearMarkers(); }
    private static void clearMarkers() { heldGuides=List.of();firstMarker=secondMarker=centerMarker=targetMarker=null;markerDimension="";hovered=null;pointLines=List.of(); }
    private static void updateVisual(Minecraft mc) {
        cornerGuide=null;
        targetMarker=null;hovered=null;
        heldGuides=List.of();
        if (mc.player==null || mc.level==null) { pointLines=List.of(); return; }
        if (openEditor()==null) {
            pointLines=List.of();
            if (drag!=null && STATE.preview()!=null) { heldGuides=SurfaceGridSettings.mode()==SurfaceGridSettings.Mode.OFF?List.of():List.of(STATE.preview()); return; }
            if (mc.screen!=null || !holdingEditor(mc.player)) return;
            var mode=SurfaceGridSettings.mode();
            if (mode==SurfaceGridSettings.Mode.AIMING || mode==SurfaceGridSettings.Mode.HOLDING) {
                var block=blockHit(mc);
                var eye=mc.player.getEyePosition();
                double reach=block==null ? 128 : Math.min(128,eye.distanceTo(block.getLocation())+.001);
                heldGuides=SurfaceGuides.held(mode,STATE.list(),dimension(),eye,mc.player.getLookAngle(),reach);
            }
            return;
        }
        if (selectingCorners()) STATE.setPreview(null);
        if (aim!=null) {
            var p=mc.player;var block=blockHit(mc);
            if (aim.mode().equals("pick")) hovered=pick(block==null?128:Math.min(128,p.getEyePosition().distanceTo(block.getLocation())+.001));
            else if (aim.mode().equals("corners") && aim.first()!=null) {
                firstMarker=aim.first().pos();markerDimension=dimension();
                var fit=fitCorners(p);
                targetMarker=fit.error()==null?fit.center().scale(2).subtract(firstMarker):null;
                if(targetMarker!=null) {
                    cornerGuide=aim.screen().candidate(aim.first(),fit);
                    if(SurfaceGridSettings.options().preview()==SurfaceGridSettings.Preview.FULL) STATE.setPreview(cornerGuide);
                }
            } else {
                var raw=aim.mode().equals("float")?point(null,null,aim.screen().aimDistance()):point(block==null?null:block.getLocation(),block,aim.screen().aimDistance());
                targetMarker=(selectingCorners()?aim.screen().firstCorner(raw):aim.screen().displayPoint(raw)).pos();
            }
        }
        var out=new ArrayList<SurfaceGuides.Line>();
        if(cornerGuide!=null && SurfaceGridSettings.options().preview()!=SurfaceGridSettings.Preview.POINTS)
            out.addAll(SurfaceGuides.lines(cornerGuide).subList(0,4));
        if (dimension().equals(markerDimension)) { marker(out,firstMarker,false,mc);marker(out,secondMarker,true,mc); }
        marker(out,targetMarker,true,mc);pointLines=List.copyOf(out);
    }
    private static void marker(List<SurfaceGuides.Line> out,Vec3 at,boolean second,Minecraft mc) {
        if(at==null)return;double r=Math.max(.08,Math.min(1.5,mc.player.getEyePosition().distanceTo(at)*.012));
        out.addAll(SurfaceGuides.pointMarker(at,r,second));
    }
    public static List<SurfaceGuides.Line> pointGuides() { return openEditor()==null?List.of():pointLines; }
    public static List<Component> hudText() {
        var mc=Minecraft.getInstance();if(mc.player==null || mc.screen!=null)return List.of();
        if (aim==null && hidden==null) {
            if (!holdingEditor(mc.player) || mc.player.isSpectator()) return List.of();
            if (drag!=null) return List.of(modeLabel(),message("hold"));
            if (gesture.moving()) return List.of(modeLabel(),message("hold"),message("switch"));
            return SurfaceGridSettings.options().draggable() && FEEDBACK.ready()
                    ? List.of(modeLabel(),message("switch")) : List.of(modeLabel());
        }
        var out=new ArrayList<Component>();
        if(hidden!=null)out.add(SurfaceText.component("Editor hidden. Press Escape, use the editor, or press its shortcut to return."));
        else {
            out.add(SurfaceText.component(switch(aim.mode()){case "corners" -> aim.first()==null?"Select the first corner":"Select the opposite corner";case "pick" -> "Aim at a surface. Use to select; Sneak + Use to cancel.";case "float" -> "Aim in air. Use to capture; Sneak + Use to cancel.";default -> "Aim at a point. Use to capture; Sneak + Use to cancel.";}));
            if(aimHint!=null && System.nanoTime()<aimHintUntil)out.add(aimHint);
        }
        if(dimension().equals(markerDimension) && firstMarker!=null)out.add(SurfaceText.component("Point P1: %s",coords(firstMarker)));
        Vec3 second=targetMarker!=null && aim!=null && aim.first()!=null?targetMarker:secondMarker;
        if(second!=null)out.add(SurfaceText.component("Point P2: %s",coords(second)));
        Vec3 shownCenter=centerMarker;
        if(aim!=null && aim.first()!=null && targetMarker!=null)shownCenter=aim.first().pos().add(targetMarker).scale(.5);
        else if(hidden!=null && STATE.preview()!=null){var preview=STATE.preview();shownCenter=new Vec3(preview.x(),preview.y(),preview.z());}
        if(shownCenter!=null)out.add(SurfaceText.component("Center: %s",coords(shownCenter)));
        if(cornerGuide!=null)out.add(message("size",format(cornerGuide.width()),format(cornerGuide.height())));
        if(aim!=null && aim.first()==null && targetMarker!=null)out.add(SurfaceText.component("Current target: %s",coords(targetMarker)));
        if(hovered!=null)out.add(SurfaceText.component("Surface: %s",hovered.name()));
        else if(aim!=null && targetMarker==null && (aim.first()!=null || aim.mode().equals("pick")))out.add(SurfaceText.component("No valid target"));
        out.add(SurfaceText.component("Preview only · nothing is saved"));return List.copyOf(out);
    }
    private static String format(double n) { return SurfacePlacement.display(Double.toString(n),SurfaceGridSettings.options().display()); }
    private static String coords(Vec3 p) { return "("+format(p.x)+", "+format(p.y)+", "+format(p.z)+")"; }

    static void setStatus(String fallback,Object... args) { FEEDBACK.info(fallback,args); }
    static String statusText() {
        var t=FEEDBACK.text();Object[] args=t.args().toArray();
        if((t.fallback().equals("Operation failed: %s") || t.fallback().equals("Refresh failed: %s")) && args.length==1 && args[0] instanceof String raw)args[0]=SurfaceText.diagnostic(raw);
        return SurfaceText.text(t.fallback(),args);
    }
    public static void request(String action,String target,Map<String,String> values) {
        if(action.equals("resync")){
            if(pending!=null){FEEDBACK.pendingMessage();return;}
            retryAt=0;sendResync(System.nanoTime());
        } else submit(action,target,values,STATE.revision(),null);
    }
    static boolean submit(String action,String target,Map<String,String> values,long revision,Runnable success) {
        if(!ClientPlayNetworking.canSend(SurfaceRequestPayload.TYPE)){FEEDBACK.unavailable();retryAt=0;return false;}
        if(!FEEDBACK.ready()){setStatus("Waiting for the server surface document.");return false;}
        if(pending!=null){FEEDBACK.pendingMessage();return false;}
        long id=send(action,target,values,revision);if(id==0)return false;
        pending=new Pending(id,success);requestDeadline=System.nanoTime()+12*SECOND;FEEDBACK.request(id);return true;
    }
    private static long send(String action,String target,Map<String,String> values,long revision) {
        try {
            if(requestId==Long.MAX_VALUE)throw new IllegalStateException("Request sequence exhausted; reconnect to reset.");
            String json=GSON.toJson(values);SurfaceWire.requestValues(action,target,json);
            ClientPlayNetworking.send(new SurfaceRequestPayload(++requestId,revision,action,target,json));return requestId;
        } catch(IllegalArgumentException|IllegalStateException error){setStatus("Operation failed: %s",error.getMessage());return 0;}
    }
    private static boolean holdingEditor(Player player) {
        return player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND).is(SurfaceItems.EDITOR)
                || player.getItemInHand(net.minecraft.world.InteractionHand.OFF_HAND).is(SurfaceItems.EDITOR);
    }
    public static List<Spec> overlays() {
        if (selectingCorners()) return List.of();
        if (openEditor()==null) return heldGuides;
        if (SurfaceGridSettings.mode()==SurfaceGridSettings.Mode.OFF) return List.of();
        var current=overlay();
        return current==null ? List.of() : List.of(current);
    }
    public static Spec overlay() {
        if(aim!=null && aim.mode().equals("pick") && hovered!=null)return hovered;
        String dim=dimension();Spec preview=STATE.preview();if(preview!=null && preview.dimension().equals(dim))return preview;
        String id=STATE.selectedId();if(id!=null)for(Spec s:STATE.list())if(s.id().equals(id)&&s.dimension().equals(dim))return s;return null;
    }
    static String dimension() { var level=Minecraft.getInstance().level;return level==null?"":level.dimension().location().toString(); }
    private static void receive(SurfaceSyncPayload p) {
        try {
            String json=TRANSFERS.accept(p.transferId(),p.index(),p.total(),p.json(),System.nanoTime());if(json==null)return;
            var header=JsonParser.parseString(json).getAsJsonObject();boolean snapshot=header.get("kind").getAsString().equals("snapshot");
            if(!FEEDBACK.ready()&&!snapshot)return;
            long before=STATE.revision(),incoming=header.get("revision").getAsLong();boolean applied=STATE.applyJson(json);
            if(snapshot && FEEDBACK.snapshot(incoming,STATE.revision(),STATE.list().size()))retryAt=0;
            else if(applied)FEEDBACK.document(STATE.revision(),STATE.list().size());
            if(incoming<before)return;
            if(applied||snapshot){var screen=openEditor();if(screen!=null)screen.documentChanged();}
        } catch(RuntimeException error){recover(error.getMessage());}
    }
    private static void recover(String reason) {
        pending=null; FEEDBACK.recover(reason);
        if(dragRequest!=0){dragRequest=0;notice(Component.literal(statusText()));}
        if(retryAt==0)retryAt=System.nanoTime()+SECOND;
    }
    private static void sendResync(long now) {
        if(!ClientPlayNetworking.canSend(SurfaceRequestPayload.TYPE)){retryAt=0;FEEDBACK.unavailable();return;}
        retryAt=now+4*SECOND;long id=send("resync","",Map.of(),STATE.revision());
        if(id>0){resyncId=id;FEEDBACK.refresh(id);}
    }
    private static SurfaceScreen openEditor() {
        var mc=Minecraft.getInstance();return mc.screen instanceof SurfaceScreen screen?screen:aim!=null?aim.screen():hidden;
    }
    private static void result(SurfaceResultPayload p) {
        if(p.requestId()==resyncId&&resyncId!=0){resyncId=0;FEEDBACK.refreshResult(p.requestId(),p.success(),p.message());}
        else if(pending!=null&&p.requestId()==pending.id()){
            var completion=pending.success();pending=null;FEEDBACK.result(p.requestId(),p.success(),p.message(),STATE.revision());
            if(!p.success()&&p.message().startsWith("Surface revision conflict:")){var screen=openEditor();if(screen!=null)screen.revisionConflict();setStatus("Server revision changed. Review your preserved inputs, refresh the revision, then retry.");}
            if(dragRequest==p.requestId()){dragRequest=0;notice(p.success()?message("moved"):Component.literal(statusText()));}
            if(p.success()&&completion!=null)completion.run();
        } else if(p.requestId()==0&&!p.success())setStatus("Operation failed: %s",p.message());
    }
    private static void clear() {
        drag=null;dragRequest=0;gesture.reset();grabbedTool=null;grabbedHand=null;grabbedWorld=null;cornerGuide=null;
        requestId=retryAt=resyncId=requestDeadline=aimHintUntil=0;pending=null;aim=null;hidden=null;hiddenDimension="";aimHint=null;clearMarkers();FEEDBACK.reset();TRANSFERS.clear();STATE.clear();
    }
}
