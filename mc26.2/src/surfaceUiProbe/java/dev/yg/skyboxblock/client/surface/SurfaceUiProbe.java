package dev.yg.skyboxblock.client.surface;

import com.google.gson.*;
import dev.yg.skyboxblock.surface.SurfaceModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/** Owned GUI verification, packaged only in the separate validation mod. */
public final class SurfaceUiProbe {
    private static SurfaceScreen session;
    private static Map<String,String> savedDraft;
    private static Map<String,String> existingDraft;
    private static SurfaceGridSettings.Mode gridModeBefore;
    private static EditBox savedInput;
    private static int savedCursor;
    private static String savedSelection;
    private static final JsonArray checks=new JsonArray();
    private SurfaceUiProbe() {}
    public static void apply(Minecraft mc,JsonObject request) throws Exception {
        String scenario=request.get("guiScenario").getAsString();
        switch(scenario) {
            case "open" -> open(mc);
            case "newEscape" -> {
                press("New surface"); flush();
                checkFooter("Create on server");
                check(findButton("Delete…").isEmpty(),"new draft has no delete action");
                escape();
                checkEditing(mc,"LEAVE","Escape guards an untouched new draft");
            }
            case "new" -> {
                var untouched = Map.copyOf(fields());
                escape();
                checkEditing(mc,"NONE","Escape cancels the leave dialog in place");
                check(fields().equals(untouched),"cancelling Escape preserves the untouched draft");
                escape(); confirm();
                checkPage(mc,"HOME","confirming Escape returns to the overview");
                press("New surface"); flush();
                box("x").setValue("1.250");
                check(fields().get("x").equals("1.250"),"native input updates the draft");
            }
            case "directionMenu" -> {
                String[] directions = {"North","South","West","East","Up","Down"};
                for (String direction : directions) {
                    check(findButton(direction).isEmpty(),"closed direction menu hides " + direction);
                }
                pressText(SurfaceText.text("Facing: %s",SurfaceText.text("North")) + " ▼");
                flush();
                check((Boolean) field("directionOpen"),"direction control expands the menu");
                for (String direction : directions) {
                    check(findButton(direction).isPresent(),"direction menu offers " + direction);
                }
            }
            case "historyUndo" -> {
                press("South"); flush();
                check(!(Boolean) field("directionOpen"),"choosing a direction closes the menu");
                checkFacing(0,"choosing South updates the draft and preview");
                var arrows = historyButtons();
                check(arrows.get(0).active && !arrows.get(1).active,"direction selection enables Undo only");
                press(arrows.get(0)); flush();
                checkFacing(180,"Undo restores the previous facing in the draft and preview");
                check(historyButtons().get(1).active,"Undo enables Redo");
            }
            case "historyRedo" -> {
                press(historyButtons().get(1)); flush();
                checkFacing(0,"Redo restores the selected facing in the draft and preview");
                check(!historyButtons().get(1).active,"Redo is disabled at the end of local history");
            }
            case "shape" -> {press("Shape & size");flush();press("Sphere");flush();box("radius").setValue("3.75");check(fields().get("x").equals("1.250"),"position survives changing section");}
            case "material" -> {press("Materials");flush();box("frontStyle").setValue("skyboxblock:white_sky_block");check(fields().get("radius").equals("3.75"),"dimensions survive changing section");}
            case "name" -> {
                press("Name & group");flush();box("name").setValue("界面测试 100%");box("group").setValue("Group 100%");
                savedInput=box("name");session.setFocused(savedInput);savedInput.setFocused(true);savedInput.setCursorPosition(2);savedInput.setHighlightPos(5);session.tick();
                savedCursor=savedInput.getCursorPosition();savedSelection=savedInput.getHighlighted();savedDraft=Map.copyOf(fields());
            }
            case "hide" -> {press("Hide interface");check(mc.gui.screen()==null&&SurfaceEditorClient.guiHidden(),"temporarily hiding removes only the GUI");check(SurfaceEditorClient.STATE.preview()!=null,"preview remains while GUI is hidden");check(fields().equals(savedDraft),"hidden draft values are unchanged");}
            case "restore" -> mc.pauseGame(false);
            case "restoreCheck" -> {
                check(mc.gui.screen()==session,"Escape returns the exact same screen instance");
                check(fields().equals(savedDraft),"all draft values survive restoring");check(box("name")==savedInput,"input widget instance reused");
                check(savedInput.getCursorPosition()==savedCursor&&savedInput.getHighlighted().equals(savedSelection),"caret and selection survive hiding");
                check(session.getFocused()==savedInput,"editing focus restored");
            }
            case "leaveNav" -> {
                press("Templates");
                checkEditing(mc,"LEAVE","main navigation guards the current draft");
                check(fields().equals(savedDraft),"leave dialog keeps the current draft");
            }
            case "leaveCancel" -> {
                press("Continue editing");
                checkEditing(mc,"NONE","cancelling navigation stays in the current editor");
                check(fields().equals(savedDraft),"cancelling navigation keeps the draft verbatim");
                check(box("name")==savedInput && savedInput.getCursorPosition()==savedCursor
                        && savedInput.getHighlighted().equals(savedSelection),"cancelling navigation preserves the current input and selection");
            }
            case "discardDraft" -> {
                press("Templates"); expectDialog("LEAVE"); confirm();
                checkPage(mc,"TEMPLATES","confirmed navigation reaches its original target");
                press("Home"); flush(); press("New surface"); flush();
                var draft = Map.copyOf(fields());
                press("Discard draft");
                checkEditing(mc,"LEAVE","Discard draft asks before returning to the list");
                press("Continue editing");
                checkEditing(mc,"NONE","cancelling Discard draft stays in the new editor");
                check(fields().equals(draft),"cancelling Discard draft preserves the new draft");
                press("Discard draft");
                checkEditing(mc,"LEAVE","Discard draft confirmation can be reopened");
            }
            case "filter" -> {
                confirm();
                checkPage(mc,"LIST","confirming Discard draft reaches the surface list");
                press("Home"); flush(); press("Surfaces"); flush();
                checkPage(mc,"LIST","main navigation opens the surface list for filtering");
                press("More filters"); flush();
                EditBox input=box("name");input.setValue("Test");session.setFocused(input);input.setFocused(true);input.setCursorPosition(1);input.setHighlightPos(3);
                shift(1);
                check(box("name")==input&&input.getCursorPosition()==1&&input.getHighlighted().equals("es"),"visible filter input survives a row scroll");
                check(!SurfaceText.text("Case-insensitive substring").equals("Case-insensitive substring"),"filter tooltip has client-side Chinese translation");
            }
            case "settings" -> {
                press("Home"); flush();
                check(reveal("Undo").active && reveal("Redo").active,"overview still shows its server history actions");
                gridModeBefore = SurfaceGridSettings.mode();
                press(reveal("Grid settings"));
                check(screen(mc) instanceof SurfaceGridScreen,"overview opens the actual grid settings screen");
                var mode = gridMode(screen(mc));
                check(mode.getValue()==gridModeBefore,"settings opens with the current grid mode");
                mode.onPress(new KeyEvent(GLFW.GLFW_KEY_ENTER,0,0));
                check(mode.getValue()!=gridModeBefore && SurfaceGridSettings.mode()==gridModeBefore,
                        "changing the displayed mode leaves the configured mode unchanged until Save");
            }
            case "settingsReturn" -> {
                escape(screen(mc));
                checkPage(mc,"HOME","closing settings returns to the same overview instance");
                check(SurfaceGridSettings.mode()==gridModeBefore,"cancelling settings keeps the configured mode");
            }
            case "refresh" -> SurfaceEditorClient.request("resync","",Map.of());
            case "aimFirst" -> {
                open(mc); press("New surface"); flush();
                SurfaceEditorClient.aim(session,"corners");
                Method capture=SurfaceEditorClient.class.getDeclaredMethod("capture",Vec3.class,net.minecraft.world.phys.BlockHitResult.class);capture.setAccessible(true);capture.invoke(null,(Object)null,(Object)null);
            }
            case "aimSecond" -> {check(screen(mc)==null,"point selection remains in the world view");}
            case "editExisting" -> {
                endAim();
                press("Close");
                checkEditing(mc,"LEAVE","closing the resumed two-point draft asks before leaving");
                confirm();
                checkClosed(mc);
                open(mc);
                // Use an in-memory edit source without inserting it into the synchronized document.
                var source = SurfaceModel.create(Map.of("name","已有面 100%","dimension",SurfaceEditorClient.dimension(),
                        "x","0.5","y","141.62","z","3.5","yaw","180","width","6","height","4"));
                session.edit(source); flush();
                checkPage(mc,"EDIT","the local Spec opens the existing-surface editor");
                escape(); flush();
                checkPage(mc,"HOME","Escape leaves an unchanged existing surface directly");
                session.edit(source); flush();
                box("x").setValue("1.875");
                press("Name & group"); flush();
                box("group").setValue("回归分组 100%");
                existingDraft = Map.copyOf(fields());
                escape();
                checkEditing(mc,"LEAVE","Escape guards a changed existing surface");
                press("Continue editing");
                checkEditing(mc,"NONE","cancelling Escape returns to the existing-surface editor");
                check(fields().equals(existingDraft),"the changed existing draft survives cancelling Escape");
                for (String action : List.of("Surfaces","Discard draft")) {
                    press(action);
                    checkEditing(mc,"LEAVE",action + " guards the changed existing surface");
                    press("Continue editing");
                    checkEditing(mc,"NONE",action + " cancellation keeps the existing editor open");
                    check(fields().equals(existingDraft),action + " cancellation preserves the existing draft");
                }
                checkFooter("Save changes","Delete…");
                check(findButton("Create on server").isEmpty(),"existing surface has no create action");
            }
            case "deleteConfirm" -> {
                press("Delete…");
                checkEditing(mc,"DELETE","delete opens a second confirmation");
                check(button("Confirm deletion").active,"delete confirmation has a distinct confirm action");
                check(fields().equals(existingDraft),"opening deletion preserves the edited properties");
            }
            case "deleteCancel" -> {
                press("Continue editing");
                checkEditing(mc,"NONE","cancelling deletion stays in the editor");
                check(fields().equals(existingDraft),"cancelling deletion preserves the edited properties");
                checkFooter("Save changes","Delete…");
                check(SurfaceEditorClient.STATE.preview()!=null,"cancelled deletion keeps the local preview");
            }
            case "closeConfirm" -> {
                press("Close");
                checkEditing(mc,"LEAVE","closing a changed existing surface asks before leaving");
                press("Continue editing");
                checkEditing(mc,"NONE","cancelling Close leaves the editor open");
                check(fields().equals(existingDraft),"cancelling Close preserves the edited properties");
                press("Close");
                checkEditing(mc,"LEAVE","closing again opens confirmation");
            }
            case "close" -> {
                confirm();
                checkClosed(mc);
            }
            case "menuEntry" -> {
                checkClosed(mc);
                Screen settings;
                if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("modmenu")) {
                    var factory=Class.forName("com.terraformersmc.modmenu.ModMenu").getMethod("getConfigScreen",String.class,Screen.class);
                    settings=(Screen)factory.invoke(null,"skyboxblock",null);
                    check(settings instanceof SurfaceGridScreen,"Mod Menu resolves the registered Sky Box Block settings factory");
                } else settings=new SurfaceGridScreen(null);
                mc.gui.setScreen(settings);
                chooseMode(settings,SurfaceGridSettings.Mode.AIMING);
            }
            case "createLive" -> {
                saveMode(screen(mc),SurfaceGridSettings.Mode.AIMING);
                checkClosed(mc); open(mc); press("New surface");flush();
                press("Shape & size");flush();box("width").setValue("9");box("height").setValue("6");
                press("Name & group");flush();box("name").setValue("test22-grid");
                press("Create on server");
            }
            case "saveLive" -> {
                checkPage(mc,"LIST","real create acknowledged");
                check(SurfaceEditorClient.STATE.list().size()==1,"exactly one object created");
                var s=SurfaceEditorClient.STATE.list().getFirst();
                check(s.width()==9 && s.name().equals("test22-grid"),"server delivered the new named plane");
                session.edit(s);flush();press("Shape & size");flush();box("width").setValue("8");press("Save changes");
            }
            case "gridAim" -> {
                checkPage(mc,"LIST","real update acknowledged");
                check(SurfaceEditorClient.STATE.list().getFirst().width()==8,"server delivered edited width");
                press("Close");checkClosed(mc);
            }
            case "gridMiss" -> checkClosed(mc);
            case "gridHold" -> changeMode(mc,SurfaceGridSettings.Mode.HOLDING);
            case "gridOff" -> changeMode(mc,SurfaceGridSettings.Mode.OFF);
            case "deleteLive" -> {
                changeMode(mc,SurfaceGridSettings.Mode.EDITING);
                open(mc);session.edit(SurfaceEditorClient.STATE.list().getFirst());flush();
                press("Delete…");flush();expectDialog("DELETE");press("Confirm deletion");
            }
            case "doneLive" -> {
                checkPage(mc,"LIST","real delete acknowledged");
                check(SurfaceEditorClient.STATE.list().isEmpty(),"server synchronization removed the confirmed surface");
                press("Close");checkClosed(mc);
            }
            default -> throw new IllegalArgumentException("Unknown GUI scenario: "+scenario);
        }
    }
    private static void chooseMode(Screen settings,SurfaceGridSettings.Mode target) {
        var mode=gridMode(settings);
        for(int i=0;i<4 && mode.getValue()!=target;i++) mode.onPress(new KeyEvent(GLFW.GLFW_KEY_ENTER,0,0));
        check(mode.getValue()==target,"selected grid mode "+target);
    }
    private static void saveMode(Screen settings,SurfaceGridSettings.Mode target) {
        var save=settings.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getMessage().getString().equals(SurfaceText.text("Save"))).findFirst().orElseThrow();
        press(save);
        check(SurfaceGridSettings.mode()==target,"saved mode "+target);
    }
    private static void changeMode(Minecraft mc,SurfaceGridSettings.Mode target) {
        var settings=new SurfaceGridScreen(null); mc.gui.setScreen(settings);
        chooseMode(settings,target); saveMode(settings,target); checkClosed(mc);
    }
    private static void open(Minecraft mc) {
        SurfaceEditorClient.openAt(.5,141.62,3.5,180,0);
        session = (SurfaceScreen) screen(mc);
    }
    private static Screen screen(Minecraft mc) { return mc.gui.screen(); }
    private static void escape() { escape(session); }
    private static void escape(Screen screen) {
        check(screen.keyPressed(new KeyEvent(GLFW.GLFW_KEY_ESCAPE,0,0)),"the active screen handles Escape");
    }
    private static CycleButton<?> gridMode(Screen screen) {
        return screen.children().stream().filter(CycleButton.class::isInstance).map(CycleButton.class::cast)
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing grid mode control"));
    }
    private static void endAim() throws Exception {
        Field aim = SurfaceEditorClient.class.getDeclaredField("aim"); aim.setAccessible(true);
        check(aim.get(null)!=null,"two-point selection is still active before closing");
        Method resume = SurfaceEditorClient.class.getDeclaredMethod("resumeAim",boolean.class);
        resume.setAccessible(true); resume.invoke(null,true); flush();
    }
    private static void confirm() throws Exception {
        flush(); expectDialog("LEAVE"); press("Discard changes");
        if (screen(Minecraft.getInstance()) == session) flush();
    }
    private static void expectDialog(String expected) throws Exception {
        check(((Enum<?>) field("dialog")).name().equals(expected),"editor dialog is " + expected);
    }
    private static void checkEditing(Minecraft mc,String dialog,String label) throws Exception {
        flush(); checkPage(mc,"EDIT",label); expectDialog(dialog);
    }
    private static void checkPage(Minecraft mc,String page,String label) throws Exception {
        check(screen(mc)==session && ((Enum<?>) field("page")).name().equals(page),label);
    }
    private static void checkClosed(Minecraft mc) {
        check(screen(mc)==null,"confirmed Close returns to the world");
        check(SurfaceEditorClient.STATE.preview()==null,"real close clears local preview");
    }
    private static void checkFacing(double yaw,String label) throws Exception {
        var preview = SurfaceEditorClient.STATE.preview();
        check(Double.parseDouble(fields().get("yaw"))==yaw && Double.parseDouble(fields().get("pitch"))==0
                && Double.parseDouble(fields().get("roll"))==0 && preview!=null && preview.yaw()==yaw && preview.pitch()==0
                && fields().get("x").equals("1.250"),label);
    }
    private static void checkFooter(String... actions) throws Exception {
        int bottom = (Integer) field("bottom");
        for (String action : actions) {
            Button button = button(action);
            check(button.active && button.getY()>=bottom && button.getY()+button.getHeight()<=session.height,
                    action + " is in the fixed editor footer");
        }
    }
    private static List<Button> historyButtons() throws Exception {
        int top = (Integer) field("top");
        var arrows = buttons().stream().filter(b -> b.getMessage().getString().isEmpty() && b.getY()<top)
                .sorted(Comparator.comparingInt(Button::getX)).toList();
        check(arrows.size()==2,"editor exposes two native history arrow buttons");
        return arrows;
    }
    private static List<Button> buttons() {
        return session.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b -> b.visible).toList();
    }
    private static Optional<Button> findButton(String fallback) { return findText(SurfaceText.text(fallback)); }
    private static Optional<Button> findText(String expected) {
        var buttons = buttons();
        var exact = buttons.stream().filter(b -> b.getMessage().getString().equals(expected)).findFirst();
        if (exact.isPresent()) return exact;
        return buttons.stream().filter(b -> {
            String actual = b.getMessage().getString();
            return actual.length()>1 && actual.endsWith("…") && expected.startsWith(actual.substring(0,actual.length()-1));
        }).findFirst();
    }
    private static Button button(String fallback) {
        return findButton(fallback).orElseThrow(() -> new IllegalStateException("Missing button: " + SurfaceText.text(fallback)));
    }
    private static Button reveal(String fallback) throws Exception {
        Optional<Button> found = findButton(fallback);
        if (found.isPresent()) return found.orElseThrow();
        int scroll = (Integer) field("scroll");
        shift(-scroll);
        found = findButton(fallback);
        while (found.isEmpty()) {
            int previous = (Integer) field("scroll");
            shift(1);
            if ((Integer) field("scroll")<=previous) throw new IllegalStateException("Missing button after scrolling: " + fallback);
            found = findButton(fallback);
        }
        return found.orElseThrow();
    }
    private static void shift(int rows) throws Exception {
        Method method = SurfaceScreen.class.getDeclaredMethod("shift",int.class);
        method.setAccessible(true); method.invoke(session,rows); flush();
    }
    private static void press(String fallback) { press(button(fallback)); }
    private static void pressText(String expected) {
        press(findText(expected).orElseThrow(() -> new IllegalStateException("Missing button: " + expected)));
    }
    private static void press(Button button) {
        if (!button.active) throw new IllegalStateException("Inactive button: " + button.getMessage().getString());
        button.onPress(new KeyEvent(GLFW.GLFW_KEY_ENTER,0,0));
    }
    private static void flush() throws Exception {Method layout=SurfaceScreen.class.getDeclaredMethod("layout");layout.setAccessible(true);layout.invoke(session);}
    @SuppressWarnings("unchecked") private static Map<String,String> fields() throws Exception {return (Map<String,String>)field("fields");}
    @SuppressWarnings("unchecked") private static EditBox box(String key) throws Exception {
        var cache=(Map<Object,Map<String,EditBox>>)field("inputCache");var page=field("page");
        EditBox box=cache.getOrDefault(page,Map.of()).get(key);if(box==null)throw new IllegalStateException("Missing input: "+key);return box;
    }
    private static Object field(String name) throws Exception {Field f=SurfaceScreen.class.getDeclaredField(name);f.setAccessible(true);return f.get(session);}
    private static void check(boolean ok,String label) {
        JsonObject row=new JsonObject();row.addProperty("check",label);row.addProperty("ok",ok);checks.add(row);if(!ok)throw new IllegalStateException(label);
    }
    public static JsonObject details(Minecraft mc) {
        JsonObject out=new JsonObject();out.addProperty("hidden",SurfaceEditorClient.guiHidden());out.addProperty("feedback",SurfaceEditorClient.statusText());
        out.addProperty("markerLines",SurfaceEditorClient.pointGuides().size());out.addProperty("savedSurfaces",SurfaceEditorClient.STATE.list().size());
        JsonArray hud=new JsonArray();SurfaceEditorClient.hudText().forEach(c->hud.add(c.getString()));out.add("hud",hud);out.add("checks",checks.deepCopy());
        out.addProperty("documentRevision",SurfaceEditorClient.STATE.revision());
        out.addProperty("gridMode",SurfaceGridSettings.mode().name());
        out.addProperty("guideCount",SurfaceEditorClient.overlays().size());
        out.addProperty("modmenuLoaded",net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("modmenu"));
        out.addProperty("holdingEditor",mc.player!=null && mc.player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND).is(dev.yg.skyboxblock.surface.SurfaceItems.EDITOR));
        try {
            if (screen(mc) instanceof SurfaceGridScreen) {
                out.addProperty("pendingGridMode",((Enum<?>)gridMode(screen(mc)).getValue()).name());
            }
            if (session!=null) {
                out.add("draft",new Gson().toJsonTree(fields()));
                out.addProperty("section",((SurfaceScreen.EditTabs)field("editTabs")).active.name());
                out.addProperty("scroll",(Integer)field("scroll"));
                out.addProperty("page",((Enum<?>)field("page")).name());
                out.addProperty("dialog",((Enum<?>)field("dialog")).name());
                out.addProperty("directionOpen",(Boolean)field("directionOpen"));
                out.addProperty("editingExisting",field("editSource")!=null);
            }
        }
        catch(Exception e){out.addProperty("metadataError",e.toString());}
        return out;
    }
}
