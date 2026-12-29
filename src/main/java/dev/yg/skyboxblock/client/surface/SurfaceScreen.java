package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.SkyStyle;
import dev.yg.skyboxblock.custom.CustomSkyRegistry;
import dev.yg.skyboxblock.surface.SurfaceModel;
import dev.yg.skyboxblock.surface.SurfaceModel.Spec;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

import static dev.yg.skyboxblock.client.surface.SurfaceEditorClient.STATE;

/** Vanilla widgets only. Each page preserves its inputs as rows enter or leave the viewport. */
final class SurfaceScreen extends Screen {
    private enum Page { HOME, LIST, EDIT, OPERATIONS, TEMPLATES, FORM }
    private record Label(String text, int x, int y, int max, int color) {}
    enum EditSection {
        POSITION("Position & facing", "Set the world position and orientation"),
        SHAPE("Shape & size", "Choose geometry, dimensions and mesh quality"),
        MATERIAL("Materials", "Choose materials, sides and persistent visibility or lock"),
        NAME("Name & group", "Edit the name, group and tags");

        final String title, help;
        EditSection(String title, String help) { this.title=title; this.help=help; }
    }
    static final class EditTabs {
        private final EnumMap<EditSection,Integer> scrolls = new EnumMap<>(EditSection.class);
        EditSection active = EditSection.POSITION;

        int switchTo(EditSection target,int scroll) {
            scrolls.put(active,scroll);
            active=target;
            return scrolls.getOrDefault(target,0);
        }
        void reset() { scrolls.clear(); active=EditSection.POSITION; }
    }
    private record Choice(Component name, Component help, Runnable action) {}
    private final EditTabs editTabs = new EditTabs();
    private final SurfaceDraftHistory history = new SurfaceDraftHistory();
    private enum Dialog { NONE, LEAVE, DELETE }
    private Dialog dialog = Dialog.NONE;
    private Runnable leaveAction;
    private boolean directionOpen, restoreFocus, waitingForCommit;
    private int directionX, directionY, directionWidth;
    private Button undoButton, redoButton, saveButton, facingButton;
    private EditBox lastEditing;
    private final Map<Page,Map<String,EditBox>> inputCache = new EnumMap<>(Page.class);
    private final List<IntConsumer> rows = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final Map<String,String> filters = new LinkedHashMap<>();
    private final Map<String,String> fields = new LinkedHashMap<>();
    private final Map<String,String> form = new LinkedHashMap<>();
    private final Map<String,String> styleFilter = new LinkedHashMap<>();
    private SurfaceEditorClient.Point anchor;
    private Page page = Page.HOME, formBack = Page.OPERATIONS;
    private Spec basis, editSource, valid;
    private long draftRevision, formRevision, shownRevision;
    private String formAction = "", formTitle = "", formTarget = "";
    private Component validation;
    private boolean previewOn = true, rebuild, conflict, rebaseVisible, moreFilters;
    private Spec placementIdentity;
    private double step = 1;
    private int scroll, shown, left, span, top, bottom;
    private double grid, distance = 8;
    private static final String[] SHAPES = {"plane", "cylinder", "sphere"};
    private static final String[] SIDES = {"both", "front", "back"};
    private static final int ROW = 24;
    private static final int PALE = 0xffd8e8f6, MUTED = 0xffa9bed1, ACCENT = 0xffaee5ff;

    SurfaceScreen(SurfaceEditorClient.Point anchor) {
        super(SurfaceText.component("Sky surfaces"));
        this.anchor = anchor;
        String active = STATE.selectedId();
        if (active != null && byId(active) != null) selected.add(active);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() {
        if (!SurfaceEditorClient.retains(this)) { STATE.setPreview(null); STATE.select(null); }
    }
    @Override public void onClose() {
        if (dialog != Dialog.NONE) { cancelDialog(); return; }
        if (directionOpen) { toggleDirections(); return; }
        if (page == Page.FORM) go(formBack);
        else if (page != Page.HOME) navigate(Page.HOME);
        else super.onClose();
    }

    private boolean unsaved() {
        return page == Page.EDIT && basis != null && (editSource == null || !editSource.equals(valid));
    }
    private void navigate(Page target) { requestLeave(() -> go(target)); }
    private void requestLeave(Runnable next) {
        if (waitingForCommit || dialog != Dialog.NONE) return;
        if (!unsaved()) { next.run(); return; }
        leaveAction = next;
        showDialog(Dialog.LEAVE);
    }
    private void requestDelete() {
        if (editSource == null || editSource.locked() || waitingForCommit || dialog != Dialog.NONE) return;
        if (needsRebase()) { invalid("Refresh the revision before retrying."); scroll=0; rebuild=true; return; }
        showDialog(Dialog.DELETE);
    }
    private void showDialog(Dialog kind) {
        dialog = kind;
        directionOpen = false;
        history.breakTyping();
        setFocused(null);
        setDragging(false);
        rebuild = true;
    }
    private void cancelDialog() {
        dialog = Dialog.NONE;
        leaveAction = null;
        restoreFocus = true;
        rebuild = true;
    }
    private void confirmDialog() {
        Dialog action = dialog;
        Runnable next = leaveAction;
        cancelDialog();
        if (action == Dialog.LEAVE && next != null) { restoreFocus=false; next.run(); }
        if (action != Dialog.DELETE || editSource == null || editSource.locked() || waitingForCommit) return;
        if (needsRebase()) { invalid("Refresh the revision before retrying."); scroll=0; return; }
        // A single immutable UUID, never the list's selection, even when several objects are selected.
        submit("delete", "ids:"+editSource.id(), Map.of(), draftRevision, () -> go(Page.LIST));
    }

    private void historyStep(boolean redo) {
        if (page != Page.EDIT || dialog != Dialog.NONE || waitingForCommit || directionOpen) return;
        if (!history.step(redo, fields)) return;
        preview(); rebuild=true;
    }
    private void updateActions() {
        if (page!=Page.EDIT || dialog!=Dialog.NONE || directionOpen || waitingForCommit) return;
        if (undoButton!=null) undoButton.active=history.canUndo();
        if (redoButton!=null) redoButton.active=history.canRedo();
        if (saveButton!=null) saveButton.active=valid!=null && unsaved() && !needsRebase();
        if (facingButton!=null) facingButton.setMessage(facingLabel());
    }

    @Override protected void init() { layout(); }
    @Override public void tick() {
        if (getFocused() instanceof EditBox box && children().contains(box)) lastEditing=box;
        if (waitingForCommit && !SurfaceEditorClient.pending()) { waitingForCommit=false; rebuild=true; }
        if (rebuild) layout();
    }
    void restoreInputFocus() { if(lastEditing!=null && children().contains(lastEditing)){setFocused(lastEditing);lastEditing.setFocused(true);} }
    void documentChanged() {
        selected.removeIf(id -> byId(id) == null);
        if (page == Page.EDIT || page == Page.FORM) {
            if (rebaseVisible != needsRebase() || rebaseVisible && shownRevision != STATE.revision()) rebuild = true;
            if (page == Page.FORM && formAction.equals("template_place")) placementPreview();
        } else rebuild = true;
    }

    void revisionConflict() {
        if (page == Page.EDIT || page == Page.FORM) { conflict = true; rebuild = true; }
    }
    private boolean needsRebase() {
        return (page == Page.EDIT && (conflict || draftRevision != STATE.revision()))
                || (page == Page.FORM && (conflict || formRevision != STATE.revision()));
    }
    private void revisionPrompt(long revision, Runnable review) {
        if (!needsRebase()) return;
        if (revision == STATE.revision()) {
            text("Waiting for the conflict snapshot; your inputs are preserved.");
            buttons(choice("Refresh document","Request the authoritative world document",() -> SurfaceEditorClient.request("resync","",Map.of())));
        } else {
            text("Review the preserved inputs, refresh the revision, then retry.");
            buttons(choice("Refresh revision","Keep these inputs and use the displayed server revision after review",review));
        }
    }

    private void go(Page target) {
        if (page != target) {
            if (page == Page.EDIT || page == Page.FORM) clearInputs(page);
            if (page == Page.EDIT) { basis=editSource=valid=null; fields.clear(); history.reset(fields); }
            directionOpen=false; waitingForCommit=false; restoreFocus=false;
            setFocused(null);
        }
        page = target; scroll = 0; validation = null; conflict = false;
        preview();
        rebuild = true;
    }

    private void switchEditSection(EditSection target) {
        history.breakTyping();
        directionOpen=false;
        scroll = editTabs.switchTo(target,scroll);
        rebuild = true;
    }

    @Override protected void repositionElements() { layout(); }

    private void layout() {
        rebuild = false;
        rebaseVisible = needsRebase(); shownRevision = STATE.revision();
        clearWidgets(); rows.clear(); labels.clear();
        undoButton=redoButton=saveButton=facingButton=null;
        if (dialog!=Dialog.NONE || directionOpen || waitingForCommit) { setFocused(null); setDragging(false); }
        span = Math.min(438, Math.max(40,width-12)); left = (width-span)/2;
        top = page == Page.EDIT ? 92 : 44;
        bottom = Math.max(top+ROW, height-54);
        shown = Math.max(1, (bottom-top)/ROW);
        switch (page) {
            case HOME -> homeRows();
            case LIST -> listRows();
            case EDIT -> editorRows();
            case OPERATIONS -> operationRows();
            case TEMPLATES -> templateRows();
            case FORM -> formRows();
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0,rows.size()-shown)));
        for (int i=scroll; i<Math.min(rows.size(),scroll+shown); i++) rows.get(i).accept(top+(i-scroll)*ROW);
        int w=(span-10)/3;
        button(left,19,w,"Home","Overview and world tools",() -> navigate(Page.HOME),page!=Page.HOME);
        button(left+w+5,19,w,"Surfaces","Filter, select and edit saved surfaces",() -> navigate(Page.LIST),page!=Page.LIST);
        button(left+2*(w+5),19,span-2*(w+5),"Templates","Saved layouts and template cards",() -> navigate(Page.TEMPLATES),page!=Page.TEMPLATES);
        if (page == Page.EDIT) editorControls();
        footer();
        if (directionOpen && facingButton == null) { directionOpen=false; layout(); return; }
        if (directionOpen || dialog != Dialog.NONE) {
            // EditBox glyphs use a raised depth. Draw the whole popup, including its buttons, above them.
            addRenderableOnly((g,mx,my,t) -> {
                g.flush();
                g.pose().pushPose();
                g.pose().translate(0,0,200);
            });
            if (directionOpen) directionMenu();
            else confirmationPanel();
            addRenderableOnly((g,mx,my,t) -> {
                g.flush();
                g.pose().popPose();
            });
        }
        updateActions();
        // Vanilla clearWidgets removes the event/render entries, not the focused child.
        // Keep the same focused box if reattached; never refocus a box that scrolled out.
        if (getFocused()!=null && !children().contains(getFocused())) {
            setFocused(null);
            setDragging(false);
        }
        if (restoreFocus && !waitingForCommit) { restoreFocus=false; restoreInputFocus(); }
    }

    private void footer() {
        int y=height-49;
        boolean editing=page==Page.EDIT;
        int nav=editing?22:36;
        button(left,y,nav,"▲","Previous rows",() -> shift(-shown),scroll>0);
        button(left+nav+3,y,nav,"▼","Next rows",() -> shift(shown),scroll+shown<rows.size());
        int right=left+span;
        int close=editing?Math.min(52,span/7):52;
        button(right-close,y,close,"Close","Exit the editor and hide preview",() -> requestLeave(() -> minecraft.setScreen(null)),true);
        int end=right-close-4;
        if (editing) {
            int room=span-2*nav-11-close;
            int discard=Math.min(91,room*32/100);
            int remove=editSource==null?0:Math.min(66,room/4);
            int save=Math.min(116,room-discard-remove-8);
            end-=discard;
            button(end,y,discard,"Discard draft","Return to the list without saving",() -> navigate(Page.LIST),true);
            end-=save+4;
            saveButton=button(end,y,save,choice(editSource==null?"Create on server":"Save changes",
                    "Submit using the draft's document revision",this::saveDraft),true);
            if (remove>0) {
                end-=remove+4;
                var delete=button(end,y,remove,choice("Delete…","Delete only this saved surface after confirmation",this::requestDelete),!editSource.locked());
                delete.setMessage(delete.getMessage().copy().withStyle(net.minecraft.ChatFormatting.RED));
            }
        }
        int x=left+2*nav+8;
        if (end-x>40) label(SurfaceText.text("%s–%s / %s",rows.isEmpty()?0:scroll+1,Math.min(rows.size(),scroll+shown),rows.size()),x,y+6,end-x-2,MUTED);
    }

    private void confirmationPanel() {
        boolean deleting=dialog==Dialog.DELETE;
        int w=Math.min(334,span-16), x=(width-w)/2, y=(height-110)/2;
        String title=SurfaceText.text(deleting?"Delete this surface?":"Discard unsaved changes?");
        String name=deleting ? editSource.name() : fields.getOrDefault("name","");
        String details=SurfaceText.text(deleting?"The saved surface and its current draft will be removed.":
                editSource==null?"This new surface has not been created yet.":"Your changes have not been saved to the server.");
        addRenderableOnly((g,mx,my,t) -> {
            g.fill(0,0,width,height,0xa500060e);
            g.fill(x-1,y-1,x+w+1,y+111,0xff527486);
            g.fill(x,y,x+w,y+110,0xff101c29);
            g.fill(x,y,x+w,y+2,deleting?0xffec765f:0xffefb85c);
            g.drawString(font,crop(title,w-20),x+10,y+12,deleting?0xffff9586:0xffffd185,false);
            g.drawString(font,crop(name,w-20),x+10,y+32,ACCENT,false);
            g.drawString(font,crop(details,w-20),x+10,y+52,PALE,false);
        });
        int half=(w-24)/2;
        var cancel=dialogButton(x+10,y+78,half,"Continue editing",this::cancelDialog);
        var confirm=dialogButton(x+14+half,y+78,half,deleting?"Confirm deletion":"Discard changes",this::confirmDialog);
        if(deleting)confirm.setMessage(confirm.getMessage().copy().withStyle(net.minecraft.ChatFormatting.RED));
        setFocused(cancel);
    }
    private Button dialogButton(int x,int y,int w,String label,Runnable action) {
        return addRenderableWidget(Button.builder(SurfaceText.component(label),b -> action.run()).bounds(x,y,w,20).build());
    }

    private void shift(int amount) {
        int next = Math.max(0, Math.min(scroll+amount, Math.max(0,rows.size()-shown)));
        if (next != scroll) { scroll = next; rebuild = true; }
    }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dialog!=Dialog.NONE || waitingForCommit) return true;
        if (directionOpen) { toggleDirections(); return true; }
        if (x>=left && x<left+span && y>=top && y<bottom && dy!=0) {
            shift(dy>0 ? -1 : 1);
            if (rebuild) layout();
            return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (waitingForCommit) return true;
        if (rebuild) layout();
        if (page==Page.EDIT && !directionOpen && dialog==Dialog.NONE && hasControlDown()) {
            if (key==org.lwjgl.glfw.GLFW.GLFW_KEY_Z || key==org.lwjgl.glfw.GLFW.GLFW_KEY_Y) {
                historyStep(key==org.lwjgl.glfw.GLFW.GLFW_KEY_Y || hasShiftDown()); return true;
            }
        }
        return super.keyPressed(key,scanCode,modifiers);
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if (waitingForCommit) return true;
        if (rebuild) layout();
        if (directionOpen && children().stream().noneMatch(c -> c.isMouseOver(x,y))) {
            toggleDirections(); return true;
        }
        return super.mouseClicked(x,y,button);
    }

    // The panel covers only its own column; the world continues to render the live mesh behind it.
    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) {}
    @Override public void render(GuiGraphics g, int x, int y, float tick) {
        g.fill(left-3,1,left+span+3,height-2,0xca101b28);
        g.fill(left-3,39,left+span+3,41,0xff3e7593);
        boolean dirty=unsaved();
        g.drawString(font, crop(SurfaceText.text("Sky surfaces / %s · rev %s",SurfaceText.text(pageTitle()),STATE.revision()),span-(dirty?86:0)),left,6,ACCENT,false);
        if (dirty) {
            String status=SurfaceText.text("Unsaved");
            g.drawString(font,status,left+span-font.width(status)-3,6,0xffffce75,false);
        }
        for (Label l : labels) g.drawString(font,crop(l.text(),l.max()),l.x(),l.y(),l.color(),false);
        super.render(g,x,y,tick);
        if (dialog!=Dialog.NONE) return;
        String feedback = SurfaceEditorClient.statusText();
        if (validation != null) g.drawString(font,crop(validation.getString(),span),left,height-25,0xffffca83,false);
        if (!feedback.isEmpty()) g.drawString(font,crop(feedback,span),left,height-13,PALE,false);
    }

    private String pageTitle() {
        return switch(page) {
            case HOME -> "Overview"; case LIST -> "Manage"; case EDIT -> editSource == null ? "New surface" : "Edit surface";
            case OPERATIONS -> "Selection actions"; case TEMPLATES -> "Templates"; case FORM -> formTitle;
        };
    }
    private String crop(String s, int max) { return max < 8 ? "" : font.width(s)<=max ? s : font.plainSubstrByWidth(s,max-7)+"…"; }
    private void label(String text,int x,int y,int max,int color) { labels.add(new Label(text,x,y,max,color)); }
    private void text(String text,Object... args) { rows.add(y -> label(SurfaceText.text(text,args),left+3,y+6,span-6,PALE)); }
    private void heading(String text,Object... args) { rows.add(y -> label(SurfaceText.text(text,args),left+3,y+6,span-6,ACCENT)); }
    private void button(int x,int y,int w,String name,String help,Runnable action,boolean enabled) {
        button(x,y,w,choice(name,help,action),enabled);
    }
    private void attach(net.minecraft.client.gui.components.AbstractWidget widget) {
        // Keep the editor visible under a modal, but remove it from hit testing and keyboard navigation.
        if (dialog!=Dialog.NONE || directionOpen || waitingForCommit) {
            // Keep the underlying controls from showing tooltips over the prompt.
            addRenderableOnly((g,mx,my,t) -> widget.render(g,-10000,-10000,t));
        } else addRenderableWidget(widget);
    }
    private Button button(int x,int y,int w,Choice choice,boolean enabled) {
        var b = Button.builder(Component.literal(crop(choice.name().getString(),w-10)), ignored -> choice.action().run()).bounds(x,y,w,20).build();
        b.active = enabled;
        b.setTooltip(Tooltip.create(choice.help()));
        attach(b);
        return b;
    }
    private Choice choice(String name,String help,Runnable action,Object... args) {
        return new Choice(SurfaceText.component(name,args),SurfaceText.component(help),action);
    }
    private void buttons(Choice... choices) { rows.add(y -> buttonRow(y,choices)); }
    private void buttonRow(int y,Choice... choices) {
        int w=(span-4*(choices.length-1))/choices.length;
        for (int i=0;i<choices.length;i++) {
            int x=left+i*(w+4);
            button(x,y,i==choices.length-1?left+span-x:w,choices[i],true);
        }
    }
    private void input(Map<String,String> map,String key,String name,String help,Runnable change) {
        input(map,key,name,help,change,false);
    }
    private void input(Map<String,String> map,String key,String name,String help,Runnable change,boolean stepped) {
        input(map,key,name,help,change,stepped,1024);
    }
    private void input(Map<String,String> map,String key,String name,String help,Runnable change,boolean stepped,int maxLength) {
        rows.add(y -> {
            int labelWidth = Math.min(140,span*43/100);
            label(SurfaceText.text(name),left+3,y+6,labelWidth-4,PALE);
            int reserve=stepped?44:0;
            boolean numeric=stepped || Set.of("yaw","pitch","roll","arc","latitudeMin","latitudeMax","pivotX","pivotY","pivotZ").contains(key);
            var boxes = inputCache.computeIfAbsent(page,ignored -> new LinkedHashMap<>());
            var box = boxes.computeIfAbsent(key,ignored -> {
                var fresh = new EditBox(font,left+labelWidth,y+1,span-labelWidth-reserve,18,SurfaceText.component(name)) {
                    // Formatting must never write through to draft/history, even on blur or tab changes.
                    private boolean formatting;
                    @Override public void setFocused(boolean focused) {
                        if (!numeric) { super.setFocused(focused); return; }
                        formatting=true;
                        try {
                            super.setFocused(focused);
                            String raw=map.getOrDefault(key,"");
                            String shown=isFocused()?raw:SurfacePlacement.display(raw,SurfaceGridSettings.options().display());
                            if (!shown.equals(getValue())) setValue(shown);
                            if (!isFocused()) moveCursorToStart(false);
                        } finally { formatting=false; }
                    }
                    @Override public void setResponder(java.util.function.Consumer<String> responder) {
                        // Vanilla can notify on a cursor click before the parent grants focus.
                        super.setResponder(responder==null?null:v -> {
                            if (formatting) return;
                            String raw=map.getOrDefault(key,"");
                            if (numeric && (v.equals(raw) || !isFocused() && v.equals(SurfacePlacement.display(raw,SurfaceGridSettings.options().display())))) return;
                            responder.accept(v);
                        });
                    }
                };
                fresh.setMaxLength(maxLength);
                fresh.setTooltip(Tooltip.create(SurfaceText.component(help)));
                return fresh;
            });
            box.setX(left+labelWidth); box.setY(y+1); box.setWidth(Math.max(8,span-labelWidth-reserve));
            String value=map.getOrDefault(key,"");
            if (numeric && !box.isFocused()) value=SurfacePlacement.display(value,SurfaceGridSettings.options().display());
            if (!box.getValue().equals(value)) {
                box.setResponder(null);
                box.setValue(value);
                if(numeric && !box.isFocused()) box.moveCursorToStart(false);
            }
            box.setResponder(v -> {
                map.put(key,v);
                if (map==fields) history.record(fields,key,System.nanoTime());
                if (change != null) change.run();
            });
            attach(box);
            if (stepped) {
                button(left+span-40,y,18,"−","Decrease by the selected step",() -> nudge(map,key,-step,change),true);
                button(left+span-20,y,18,"+","Increase by the selected step",() -> nudge(map,key,step,change),true);
            }
        });
    }
    private void clearInputs(Page owner) {
        var boxes=inputCache.remove(owner);
        if (boxes!=null) { if(boxes.containsValue(lastEditing))lastEditing=null;boxes.values().forEach(box -> box.setResponder(null)); }
    }
    private void invalid(String message,Object... args) { validation=SurfaceText.component(message,args); }
    private void surfaceField(String key,String name,String help) { input(fields,key,SurfaceText.text(name),help,this::preview,Set.of("x","y","z","width","height","radius").contains(key)); }
    private void formField(String key,String name,String help) { formField(key,SurfaceText.component(name),help); }
    private void formField(String key,Component name,String help) { input(form,key,name.getString(),help,() -> {validation=null; if (formAction.equals("template_place")) placementPreview();},List.of("x","y","z","dx","dy","dz","gapX","gapY","gapZ").contains(key)); }

    private void homeRows() {
        heading("Create and position");
        buttons(choice("Grid settings","Choose when the editor shows the guide grid",() -> minecraft.setScreen(new SurfaceGridScreen(this))));
        text("Use the editor on a visible surface to open its properties.");
        text("Edit: Use off a surface or Sneak + Use on it for overview. Left Shift + Use off a surface switches modes.");
        buttons(choice("New surface","Start a plane at the current opening anchor",() -> create(anchor)),
                choice("Pick at crosshair","Aim at a surface, then Use the editor to select it",() -> SurfaceEditorClient.aim(this,"pick")));
        buttons(choice("Two-point plane","Pick opposite corners on the first view plane",() -> { create(anchor); SurfaceEditorClient.aim(this,"corners"); }),
                choice("Floating surface","Aim into empty space and use the editor to capture at the chosen distance",() -> { create(anchor); SurfaceEditorClient.aim(this,"float"); }));
        heading("Find and manage");
        buttons(choice("Surfaces and groups","Open the management list, including hidden objects",() -> go(Page.LIST)),
                choice("Templates","Save, place or get a card for layouts",() -> go(Page.TEMPLATES)));
        heading("History and server tools");
        buttons(choice("Undo","Undo your latest compatible server edit",() -> submitNow("undo","",Map.of())),
                choice("Redo","Redo your latest compatible undone edit",() -> submitNow("redo","",Map.of())));
        buttons(choice("Get editor tool","Requires server permission level 2",() -> submitNow("give_editor","",Map.of())),
                choice("Refresh document","Request the authoritative world document",() -> SurfaceEditorClient.request("resync","",Map.of())));
        text("Server permission level 2 is required to edit.");
    }

    private void create(SurfaceEditorClient.Point p) {
        basis = SurfaceModel.create(Map.of("dimension",p.dimension()));
        editSource = null; draftRevision = STATE.revision();
        draftFields(basis); position(p); history.reset(fields); go(Page.EDIT);
    }
    void edit(Spec s) {
        basis = editSource = s; draftRevision = STATE.revision();
        draftFields(s); history.reset(fields); STATE.select(s.id());
        selected.add(s.id()); go(Page.EDIT);
    }
    private void draftFields(Spec basis) {
        clearInputs(Page.EDIT);editTabs.reset();styleFilter.clear();
        fields.clear(); fields.putAll(basis.properties()); fields.remove("id"); fields.remove("revision");
        previewOn = true; grid = SurfaceGridSettings.options().create();
    }

    void position(SurfaceEditorClient.Point p) {
        anchor=p;p=displayPoint(p);
        fields.put("dimension",p.dimension());
        fields.putAll(SurfacePlacement.coordinates(p.pos()));
        put("yaw",p.yaw()); put("pitch",p.pitch()); put("roll",0);
        preview(); rebuild=true;
    }

    private Map<String,String> fitted(SurfaceEditorClient.Point first,SurfaceGuides.Corners fit) {
        var draft=new LinkedHashMap<>(fields);
        Vec3 center=fit.center();
        draft.putAll(SurfacePlacement.coordinates(center));
        draft.put("shape","plane"); draft.put("dimension",first.dimension());
        draft.put("yaw",Double.toString(first.yaw())); draft.put("pitch",Double.toString(first.pitch()));
        draft.put("roll","0"); draft.put("width",Double.toString(fit.width())); draft.put("height",Double.toString(fit.height()));
        return draft;
    }
    Spec candidate(SurfaceEditorClient.Point first,SurfaceGuides.Corners fit) {
        try { return SurfaceModel.patch(basis,fitted(first,fit)); }
        catch(IllegalArgumentException invalid) { return null; }
    }
    void corners(SurfaceEditorClient.Point first,SurfaceGuides.Corners fit) {
        fields.putAll(fitted(first,fit)); anchor=first; rebuild=true;
    }
    double aimDistance() { return distance; }
    SurfaceEditorClient.Point firstCorner(SurfaceEditorClient.Point raw) {
        return automatic(raw,SurfaceGridSettings.options().corner());
    }
    SurfaceEditorClient.Point displayPoint(SurfaceEditorClient.Point raw) {
        return automatic(raw,grid);
    }
    private SurfaceEditorClient.Point automatic(SurfaceEditorClient.Point raw,double spacing) {
        var o=SurfaceGridSettings.options();
        return new SurfaceEditorClient.Point(SurfacePlacement.position(raw.pos(),spacing,o.auto(),o),
                SurfacePlacement.number(raw.yaw(),0,o.auto()),SurfacePlacement.number(raw.pitch(),0,o.auto()),raw.dimension());
    }
    private void put(String key,double value) { fields.put(key,Double.toString(value == 0 ? 0 : value)); }

    void preview() {
        if (page == Page.FORM && formAction.equals("template_place")) { placementPreview(); return; }
        if (page != Page.EDIT || basis == null) { STATE.setPreview(null); return; }
        history.record(fields,null,System.nanoTime());
        try {
            valid = SurfaceModel.patch(basis,fields);
            validation = null;
            STATE.setPreview(previewOn ? valid : null);
        } catch (IllegalArgumentException e) {
            valid = null; validation = SurfaceText.diagnosticComponent(e.getMessage()); STATE.setPreview(null);
        }
        updateActions();
    }
    private void set(String key,String value) { fields.put(key,value); preview(); rebuild=true; }
    private void cycle(String field,String[] values) {
        int at=Arrays.asList(values).indexOf(fields.get(field)); set(field,values[(at+1)%values.length]);
    }
    private void mesh(int segments,int rings) { putInteger("segments",segments); putInteger("rings",rings); preview(); rebuild=true; }
    private void putInteger(String key,int value) { fields.put(key,Integer.toString(value)); }

    private void editorControls() {
        int wPreview=(span-62)/2;
        button(left,44,wPreview,previewOn?"Hide preview":"Show preview","Toggle the actual local sky mesh",() -> {previewOn=!previewOn;preview();rebuild=true;},true);
        button(left+wPreview+4,44,span-wPreview-62,"Hide interface","Keep this draft and preview; Escape or the editor returns here",() -> SurfaceEditorClient.hide(this),true);
        undoButton=historyArrow(left+span-54,false);
        redoButton=historyArrow(left+span-26,true);
        int w=(span-12)/4,i=0;
        for(var section:EditSection.values()) {
            int x=left+i*(w+4);
            button(x,68,i==3?left+span-x:w,section.title,section.help,() -> switchEditSection(section),editTabs.active!=section);i++;
        }
    }
    private Button historyArrow(int x,boolean redo) {
        var tip=SurfaceText.component(redo?"Redo draft change (Ctrl+Y)":"Undo draft change (Ctrl+Z)");
        var b=Button.builder(Component.empty(),ignored -> historyStep(redo)).bounds(x,44,26,20)
                .createNarration(ignored -> tip.copy()).tooltip(Tooltip.create(tip)).build();
        b.active=redo?history.canRedo():history.canUndo();
        attach(b);
        // Rasterize the two mirrored return arrows in GUI pixels, independent of the player's font.
        addRenderableOnly((g,mx,my,t) -> {
            int color=b.active ? 0xffe4f6ff : 0xff858e99;
            for(int i=0;i<ARROW.length;i++) {
                int bits=ARROW[i];
                for(int j=0;j<13;j++) if ((bits & (1 << (12-j)))!=0) {
                    int px=x+6+(redo?12-j:j);
                    g.fill(px,49+i,px+1,50+i,color);
                }
            }
        });
        return b;
    }
    private static final int[] ARROW={
            0b0000100000000,0b0001100000000,0b0011100000000,0b0111111111000,
            0b1111111111110,0b0111100000111,0b0011100000011,0b0001100000011,
            0b0000100000011,0b0000000000110,0b0000000001100};

    private void editorRows() {
        revisionPrompt(draftRevision,this::rebase);
        if(editSource!=null && editSource.locked())text("Locked: unlock via Selection actions before changing geometry.");
        switch(editTabs.active) {
            case POSITION -> positionRows();
            case SHAPE -> shapeRows();
            case MATERIAL -> materialRows();
            case NAME -> {
                heading("Name & group");
                surfaceField("name","Name","Unique within this world, up to 64 characters");
                surfaceField("group","Group","Optional group label; leave blank for no group");
                surfaceField("tags","Tags","Comma-separated labels; up to 16");
                if(editSource!=null)text("Surface ID: %s",editSource.id());
            }
        }
    }
    private void positionRows() {
        heading("Position & facing");
        buttons(choice("Aim at point","Capture a block hit or a point in empty space",() -> SurfaceEditorClient.aim(this,"point")),
                choice("Aim in air","Ignore block hits and use the floating distance",() -> SurfaceEditorClient.aim(this,"float")),
                choice("Two corners","Fit a plane to two points; Sneak + Use cancels",() -> SurfaceEditorClient.aim(this,"corners")));
        buttons(choice("Aim: %s blocks","Cycle floating distance: 4, 8, 16, 32, 64, 128",() -> {distance=distance>=128?4:distance*2;rebuild=true;},distance),
                choice("Snap: %s","Cycle grid spacing off, 0.25, 0.5, 1, 2, 4, 8",this::cycleGrid,grid==0?SurfaceText.text("Off"):grid),
                choice("Snap XYZ","Round the edited coordinates to the selected grid",this::snapDraft));
        rows.add(y -> {
            directionX=left; directionY=y; directionWidth=(span-4)/2;
            facingButton=button(left,y,directionWidth,new Choice(facingLabel(),SurfaceText.component("Choose a facing preset; resets roll"),this::toggleDirections),true);
            button(left+directionWidth+4,y,span-directionWidth-4,stepChoice(),true);
        });
        for(String axis:List.of("x","y","z"))surfaceField(axis,axis.toUpperCase(Locale.ROOT),"World-space center, in blocks (decimal precision)");
        surfaceField("yaw","Yaw (°)","Rotation around world Y, Minecraft yaw convention, degrees");
        surfaceField("pitch","Pitch (°)","Rotation around local X, degrees");surfaceField("roll","Roll (°)","Rotation around local Z, degrees");
        surfaceField("dimension","Dimension ID","Namespaced dimension, e.g. minecraft:overworld");
    }
    private static final String[] FACING={"North","South","West","East","Up","Down"};
    private static final String[] FACING_HELP={"Set the front toward −Z","Set the front toward +Z","Set the front toward −X",
            "Set the front toward +X","Set the front toward +Y","Set the front toward −Y"};
    private static final int[][] NORMALS={{0,0,-1},{0,0,1},{-1,0,0},{1,0,0},{0,1,0},{0,-1,0}};
    private Component facingLabel() {
        String value="Custom direction";
        try {
            double yaw=Double.parseDouble(fields.get("yaw")),pitch=Double.parseDouble(fields.get("pitch")),roll=Double.parseDouble(fields.get("roll"));
            if (roll%360==0) for (int i=0;i<NORMALS.length;i++) {
                int[] n=NORMALS[i]; var o=SurfaceGuides.orientation(new Vec3(n[0],n[1],n[2]));
                if ((yaw-o.yaw())%360==0 && (pitch-o.pitch())%360==0) { value=FACING[i]; break; }
            }
        } catch (NumberFormatException ignored) { /* keep the custom label while typing */ }
        return Component.literal(SurfaceText.text("Facing: %s",SurfaceText.text(value))+(directionOpen?" ▲":" ▼"));
    }
    private void toggleDirections() {
        directionOpen=!directionOpen; history.breakTyping(); setFocused(null); rebuild=true;
    }
    private void chooseDirection(int index) {
        if (!directionOpen || index<0 || index>=NORMALS.length) return;
        directionOpen=false; int[] n=NORMALS[index]; face(n[0],n[1],n[2]);
    }
    private void directionMenu() {
        // In small viewports use three columns so all options remain reachable at the bottom of a page.
        int columns=(directionY+22+70>height-27 && directionY-70<42)?3:2;
        int h=(6/columns)*22+2, w=Math.max(directionWidth,Math.min(span,columns*80));
        int y=directionY+22+h<=height-27?directionY+22:directionY-h-2;
        int x=directionX;
        addRenderableOnly((g,mx,my,t) -> g.fill(x-2,y-2,x+w+2,y+h+2,0xff294456));
        for(int i=0;i<6;i++) {
            int index=i, bx=x+(i%columns)*w/columns+1, by=y+1+(i/columns)*22;
            var b=dialogButton(bx,by,w/columns-2,FACING[i],() -> chooseDirection(index));
            b.setTooltip(Tooltip.create(SurfaceText.component(FACING_HELP[i])));
        }
    }

    private void shapeRows() {
        heading("Shape & size");
        buttons(choice("Plane","Local XY rectangle",() -> set("shape",SHAPES[0])),choice("Cylinder","Static cylindrical arc around local Y",() -> set("shape",SHAPES[1])),
                choice("Sphere","Spherical patch or full sphere",() -> set("shape",SHAPES[2])));
        text("Shape: %s · The guide arrow marks the front.",shapeName(fields.get("shape")));
        buttons(stepChoice());
        switch(fields.get("shape")) {
            case "plane" -> {surfaceField("width","Width","Plane width along local X");surfaceField("height","Height","Plane height along local Y");}
            case "cylinder" -> {surfaceField("radius","Radius","Cylinder radius");surfaceField("height","Height","Cylinder height along local Y");surfaceField("arc","Arc (degrees)","Angular span up to 360 degrees");}
            case "sphere" -> {
                surfaceField("radius","Radius","Sphere radius");surfaceField("arc","Arc (degrees)","Longitude span up to 360 degrees");
                surfaceField("latitudeMin","Latitude min","Bottom latitude from −90 to 90 degrees");surfaceField("latitudeMax","Latitude max","Top latitude from −90 to 90 degrees");
                buttons(choice("Full sphere","Set 360° longitude and both poles, with a usable grid",() -> {put("arc",360);put("latitudeMin",-90);put("latitudeMax",90);mesh(24,12);}));
            }
        }
        if(!fields.get("shape").equals("plane")) {
            heading("Static mesh quality");
            buttons(choice("Low","8 segments / 4 rings",() -> mesh(8,4)),choice("Medium","24 segments / 12 rings",() -> mesh(24,12)),choice("High","64 segments / 32 rings",() -> mesh(64,32)));
            surfaceField("segments","Segments","Custom horizontal subdivisions (1–128)");
            if(fields.get("shape").equals("sphere"))surfaceField("rings","Rings","Custom sphere latitude subdivisions (1–64)");
        }
    }
    private void materialRows() {
        heading("Front and back materials");
        buttons(choice("Sides: %s","Cycle both, front only, or back only",() -> cycle("sides",SIDES),optionName(fields.get("sides"))),
                choice("Next front style","Cycle installed sky styles",() -> cycleStyles("frontStyle")),choice("Next back style","Cycle installed sky styles; includes Same as front",() -> cycleStyles("backStyle")));
        input(styleFilter,"styleSearch","Style ID search","Filter the Next style buttons by any part of the style ID",null,false,128);
        surfaceField("frontStyle","Front style ID","A built-in or custom namespaced sky style");surfaceField("backStyle","Back style ID","Use same to follow the front style, or choose another style");
        buttons(choice("Back = front","Use the same material on the reverse side",() -> set("backStyle","same")),
                choice(Boolean.parseBoolean(fields.get("enabled"))?"Shown":"Hidden","Toggle persistent visibility",() -> toggleField("enabled")),
                choice(Boolean.parseBoolean(fields.get("locked"))?"Locked":"Unlocked","Toggle lock; a previously locked surface must be unlocked separately",() -> toggleField("locked")));
    }

    private Choice stepChoice() {
        return choice(SurfaceText.text("Step: %s",step),"Cycle adjustment step: 0.25, 0.5, 1, 2, 4, 8",() -> {step=step>=8?.25:step*2; rebuild=true;});
    }
    private void face(double x,double y,double z) {
        var orientation=SurfaceGuides.orientation(new Vec3(x,y,z));
        put("yaw",orientation.yaw()); put("pitch",orientation.pitch()); put("roll",0); preview(); rebuild=true;
    }
    private void nudge(Map<String,String> map,String key,double delta,Runnable changed) {
        try {
            String raw=map.getOrDefault(key,"0");
            double value=Double.parseDouble(raw.isBlank()?"0":raw)+delta;
            if (!Double.isFinite(value)) throw new NumberFormatException();
            map.put(key,Double.toString(value));
            if (changed!=null) changed.run(); rebuild=true;
        } catch (NumberFormatException bad) { invalid("Invalid number: %s",SurfaceText.fieldName(key)); }
    }
    private void toggleField(String key) { set(key,Boolean.toString(!Boolean.parseBoolean(fields.get(key)))); }

    private void cycleStyles(String field) {
        var ids=new LinkedHashSet<String>();
        for (SkyStyle style:SkyStyle.values()) ids.add("skyboxblock:"+style.blockId());
        for (var style:CustomSkyRegistry.styles()) ids.add(style.id().contains(":")?style.id():"skyboxblock:"+style.id());
        if (field.equals("backStyle")) ids.add("same");
        String filter=styleFilter.getOrDefault("styleSearch","").strip().toLowerCase(Locale.ROOT);
        var matches=ids.stream().filter(id -> id.contains(filter)).toArray(String[]::new);
        if (matches.length==0) { invalid("No installed style matches the search."); return; }
        cycle(field,matches);
    }
    private void cycleGrid() {
        double next=0;
        for(double value:new double[]{.25,.5,1,2,4,8}) if(value>grid){ next=value; break; }
        grid=next; rebuild=true;
    }
    private void snapDraft() {
        if (grid==0) { invalid("Choose a grid size first."); return; }
        preview(); if (valid==null) return;
        var o=SurfaceGridSettings.options();
        Vec3 pos=SurfacePlacement.position(new Vec3(valid.x(),valid.y(),valid.z()),grid,-1,o);
        if(o.x()) put("x",pos.x); if(o.y()) put("y",pos.y); if(o.z()) put("z",pos.z); preview(); rebuild=true;
    }
    private Map<String,String> changed() {
        var out=new LinkedHashMap<>(fields);
        if (editSource!=null) {
            var saved=editSource.properties();
            out.entrySet().removeIf(e -> e.getValue().equals(saved.get(e.getKey())));
        }
        return out;
    }
    private void saveDraft() {
        if (needsRebase()) { invalid("Refresh the revision before retrying."); scroll=0; rebuild=true; return; }
        preview(); if (valid==null) return;
        var changes=changed();
        if (editSource != null && changes.isEmpty()) { invalid("No properties have changed."); return; }
        submit(editSource==null?"create":"update",editSource==null?"":editSource.id(),changes,draftRevision,() -> {basis=null; go(Page.LIST);});
    }
    private void rebase() {
        if (editSource!=null) {
            Spec current=byId(editSource.id());
            if (current==null) { invalid("The surface was removed on the server."); return; }
            Map<String,String> edits=changed(); basis=editSource=current;
            fields.clear(); fields.putAll(current.properties()); fields.remove("id"); fields.remove("revision"); fields.putAll(edits);
        }
        draftRevision=STATE.revision(); conflict=false; history.reset(fields); preview(); rebuild=true;
        SurfaceEditorClient.setStatus("Draft refreshed. Review the preview before saving.");
    }

    private Spec byId(String id) { return STATE.list().stream().filter(s -> s.id().equals(id)).findFirst().orElse(null); }
    private List<Spec> matches() {
        return STATE.list().stream().filter(s -> match("name",s.name()) && match("group",s.group()) && match("dimension",s.dimension())
                && (filters.getOrDefault("tag","").isBlank() || s.tags().stream().anyMatch(t -> match("tag",t)))
                && switch (filters.getOrDefault("visibility","all")) { case "shown" -> s.enabled(); case "hidden" -> !s.enabled(); default -> true; }
                && switch (filters.getOrDefault("lock","all")) { case "locked" -> s.locked(); case "unlocked" -> !s.locked(); default -> true; }).toList();
    }
    private boolean match(String key,String text) { return text.toLowerCase(Locale.ROOT).contains(filters.getOrDefault(key,"").strip().toLowerCase(Locale.ROOT)); }
    private void filter(String key,String... options) {
        filters.put(key,options[(Arrays.asList(options).indexOf(filters.getOrDefault(key,options[0]))+1)%options.length]); rebuild=true;
    }
    private void listRows() {
        heading("Find and manage");
        input(filters,"name","Name contains","Case-insensitive substring",null);
        buttons(choice("Apply filters","Apply text filters to the list",() -> rebuild=true),
                choice(moreFilters?"Fewer filters":"More filters","Expand group, tag, dimension and state filters",() -> {moreFilters=!moreFilters;rebuild=true;}),
                choice("Reset","Clear all filters",() -> {filters.clear();rebuild=true;}));
        if(moreFilters) {
            input(filters,"group","Group contains","Case-insensitive substring",null);
            input(filters,"tag","Tag contains","Matches any one tag",null);
            input(filters,"dimension","Dimension contains","Match any part of the dimension ID",null);
            buttons(choice("Visibility: %s","Filter all, shown, or hidden",() -> filter("visibility","all","shown","hidden"),optionName(filters.getOrDefault("visibility","all"))),
                    choice("Lock: %s","Filter all, locked, or unlocked",() -> filter("lock","all","locked","unlocked"),optionName(filters.getOrDefault("lock","all"))));
        }
        var matches=matches();
        buttons(choice("Actions (%s)","Apply a transaction to your selection",() -> go(Page.OPERATIONS),selected.size()),
                choice("Select matches","Add every filtered match to the selection",() -> {matches.forEach(s -> selected.add(s.id()));rebuild=true;}),
                choice("Clear selection","Deselect all objects",() -> {selected.clear();STATE.select(null);rebuild=true;}));
        heading("%s matching · %s selected",matches.size(),selected.size());
        for(Spec s:matches) {
            String details=s.name()+" · "+shapeName(s.shape())+(s.enabled()?"":" · "+SurfaceText.text("Hidden"))+(s.locked()?" · "+SurfaceText.text("Locked"):"");
            Component info=SurfaceText.component("Surface: %s · Dimension: %s · Group: %s · Tags: %s",s.name(),s.dimension(),s.group(),String.join(", ",s.tags()));
            rows.add(y -> {
                button(left,y,29,new Choice(Component.literal(selected.contains(s.id())?"✓":"+"),SurfaceText.component("Toggle selection: %s",s.name()),() -> select(s)),true);
                button(left+33,y,span-111,new Choice(Component.literal(details),info,() -> {STATE.select(s.id());SurfaceEditorClient.setStatus("Surface: %s · Dimension: %s · Group: %s · Tags: %s",s.name(),s.dimension(),s.group(),String.join(", ",s.tags()));}),true);
                button(left+span-74,y,74,new Choice(SurfaceText.component("Edit"),SurfaceText.component("Open precise properties for %s",s.name()),() -> edit(s)),true);
            });
        }
    }

    private static String shapeName(String shape) {
        return SurfaceText.text(switch(shape) {case "plane" -> "Plane"; case "cylinder" -> "Cylinder"; case "sphere" -> "Sphere"; default -> shape;});
    }
    private static String optionName(String value) {
        return SurfaceText.text(switch(value) {
            case "all" -> "All"; case "shown" -> "Shown"; case "hidden" -> "Hidden"; case "locked" -> "Locked";
            case "unlocked" -> "Unlocked"; case "both" -> "Both"; case "front" -> "Front"; case "back" -> "Back"; default -> value;
        });
    }
    private void select(Spec s) {
        if (selected.remove(s.id())) { if (s.id().equals(STATE.selectedId())) STATE.select(selected.isEmpty()?null:selected.iterator().next()); }
        else { selected.add(s.id()); STATE.select(s.id()); }
        rebuild=true;
    }
    private String target() {
        if (selected.isEmpty()) { invalid("Select at least one surface first."); return null; }
        return selected.size()==1 ? selected.iterator().next() : "ids:"+String.join(",",selected);
    }
    private void batch(Map<String,String> values) { String ids=target(); if (ids!=null) submitNow("update",ids,values); }
    private void operationRows() {
        heading("Apply to %s selected surfaces",selected.size());
        heading("Visibility and protection");
        buttons(choice("Show","Enable persistent visibility",() -> batch(Map.of("enabled","true"))),
                choice("Hide","Disable persistent visibility",() -> batch(Map.of("enabled","false"))),
                choice("Lock","Protect objects from mutation",() -> batch(Map.of("locked","true"))),
                choice("Unlock","Allow editing locked objects again",() -> batch(Map.of("locked","false"))));
        heading("Move and duplicate");
        buttons(choice("Transform","Translate and rotate about a shared optional pivot",() -> selectedForm("transform","Precise transform",zeroes("dx","dy","dz","yaw","pitch","roll"))),
                choice("Duplicate","Copy all selected surfaces with an offset",() -> selectedForm("duplicate","Duplicate",Map.of("dx","1","dy","0","dz","0"))),
                choice("Array","Repeat in a rectangular 3D arrangement",() -> selectedForm("array","3D array",Map.of("countX","2","countY","1","countZ","1","gapX","1","gapY","0","gapZ","0"))));
        heading("Organize selection");
        buttons(choice("Assign group","Set the same group on each selected object",() -> selectedForm("update","Assign group",Map.of("group",""))),
                choice("Clear group","Remove all selected objects from their groups",() -> batch(Map.of("group",""))),
                choice("Tags","Set a comma-separated set of tags for the selection",() -> selectedForm("update","Set tags",Map.of("tags",""))));
        heading("Templates and deletion");
        buttons(choice("Select entire group","Add all objects in the highlighted object's group",this::selectGroup),
                choice("Save template","Store a reusable layout from the selection",() -> selectedForm("template_save","Save template",Map.of())),
                choice("Delete…","Review and confirm permanent removal",() -> selectedForm("delete","Confirm deletion",Map.of())));
        buttons(choice("Undo","Undo your latest compatible server edit",() -> submitNow("undo","",Map.of())),
                choice("Redo","Redo your latest compatible undone edit",() -> submitNow("redo","",Map.of())),
                choice("Back to list","Return to the filtered selection list",() -> go(Page.LIST)));
    }
    private void selectGroup() {
        String id=STATE.selectedId(); Spec source=id==null ? null : byId(id);
        if (source==null || source.group().isBlank()) { invalid("Highlight a grouped surface in the list first."); return; }
        for (Spec s:STATE.list()) if (s.group().equals(source.group())) selected.add(s.id());
        rebuild=true; validation=null;
    }
    private Map<String,String> zeroes(String... keys) { var map=new LinkedHashMap<String,String>(); for (String key:keys) map.put(key,"0"); return map; }
    private void selectedForm(String action,String title,Map<String,String> values) { String ids=target(); if (ids!=null) showForm(action,ids,title,values,Page.OPERATIONS); }
    private void showForm(String action,String target,String title,Map<String,String> values,Page back) {
        formAction=action; formTarget=target; formTitle=title; formBack=back;
        clearInputs(Page.FORM);
        form.clear(); form.putAll(values); formRevision=STATE.revision(); go(Page.FORM);
    }
    private void templateRows() {
        heading("Saved templates");
        text("Cards reference templates in this world, not copies.");
        buttons(choice("Save selection","Save the selected surfaces, relative to the first object",() -> {String ids=target(); if(ids!=null)showForm("template_save",ids,"Save template",Map.of(),Page.TEMPLATES);}),
                choice("Find surfaces","Choose which saved objects to include in a template",() -> go(Page.LIST)));
        for(var entry:STATE.templates().entrySet()) {
            String name=entry.getKey();
            rows.add(y -> {
                label(SurfaceText.text("%s (%s surfaces)",name,entry.getValue().size()),left+4,y+6,span-158,PALE);
                button(left+span-150,y,72,new Choice(SurfaceText.component("Place"),SurfaceText.component("Place a new copy of %s",name),() -> placeTemplate(name)),true);
                button(left+span-74,y,74,new Choice(SurfaceText.component("Get card"),SurfaceText.component("Give yourself a card referencing %s",name),() -> submitNow("template_card",name,Map.of())),true);
            });
        }
    }
    void placeTemplate(String name) {
        placementIdentity=SurfaceModel.create(Map.of());
        var origin=automatic(anchor,SurfaceGridSettings.options().create()).pos();
        showForm("template_place",name,"Place template",Map.of(
                "x",Double.toString(origin.x),"y",Double.toString(origin.y),"z",Double.toString(origin.z),
                "yaw","0","pitch","0","roll","0","group",""),Page.TEMPLATES);
    }

    private void placementPreview() {
        var specs=STATE.templates().get(formTarget);
        try {
            if (specs==null || specs.isEmpty() || placementIdentity==null) { STATE.setPreview(null); return; }
            Vec3 origin=new Vec3(placementNumber("x",false),placementNumber("y",false),placementNumber("z",false));
            STATE.setPreview(SurfaceGuides.templatePreview(specs.getFirst(),SurfaceEditorClient.dimension(),origin,
                    placementNumber("yaw",true),placementNumber("pitch",true),placementNumber("roll",true),placementIdentity));
        } catch (IllegalArgumentException bad) { STATE.setPreview(null); }
    }
    private double placementNumber(String key,boolean optional) {
        String raw=form.getOrDefault(key,"");
        double value=optional && raw.isBlank()?0:Double.parseDouble(raw);
        if (!Double.isFinite(value)) throw new NumberFormatException();
        return value;
    }

    private void formRows() {
        heading(formTitle);
        revisionPrompt(formRevision,() -> {formRevision=STATE.revision(); conflict=false; validation=null; rebuild=true; SurfaceEditorClient.setStatus("Revision refreshed. Review the form and submit again.");});
        if (Set.of("transform","duplicate","array","template_place").contains(formAction)) buttons(stepChoice());
        switch(formAction) {
            case "transform" -> {
                xyz("d","Translation offset in blocks"); angles();
                text("Pivot is optional; supply all three coordinates or none.");
                xyz("pivot","Shared world-space pivot coordinate in blocks");
            }
            case "duplicate" -> { xyz("d","Copy offset in blocks"); formField("name","Copy name (optional)","Optional custom name for a single copied surface"); }
            case "array" -> { xyz("count","Integer count per axis, including the original"); xyz("gap","Offset per copy in blocks"); }
            case "template_save" -> formField("name","Template name","A name used to find the template; a matching name replaces it");
            case "template_place" -> {
                text("Template: %s",formTarget);
                text("Placement dimension: %s",SurfaceEditorClient.dimension());
                text("Preview: first surface only, shown in the world behind this panel.");
                xyz("","Placement origin in world coordinates"); angles();
                formField("group","Override group","Optional placement group; blank keeps template groups");
            }
            case "update" -> {
                if(form.containsKey("group")) formField("group","Group name","Blank clears the group");
                else formField("tags","Tags","Comma-separated labels; blank clears all tags");
            }
            case "delete" -> text("Remove %s selected surfaces from the world?",formTarget.startsWith("ids:")?formTarget.split(",").length:1);
        }
        buttons(choice(formAction.equals("delete")?"Delete surfaces":"Submit","Send the form to the server for validation and commit",this::sendForm),
                choice("Cancel","Discard this form. No change is sent",() -> go(formBack)));
    }
    private void xyz(String prefix,String help) {
        for(String axis:List.of("x","y","z")) {
            String upper=axis.toUpperCase(Locale.ROOT), key=prefix.isEmpty()||prefix.equals("d")?prefix+axis:prefix+upper;
            String title=switch(prefix) {case "d" -> "Offset %s"; case "pivot" -> "Pivot %s"; case "count" -> "Count %s"; case "gap" -> "Gap %s"; default -> "";};
            formField(key,title.isEmpty()?upper:SurfaceText.text(title,upper),help);
        }
    }
    private void angles() {
        formField("yaw","Yaw (°)","Relative Minecraft yaw, degrees");
        formField("pitch","Pitch (°)","Relative pitch in degrees");
        formField("roll","Roll (°)","Relative roll in degrees");
    }
    private void sendForm() {
        if (needsRebase()) { invalid("Refresh the revision before retrying."); scroll=0; rebuild=true; return; }
        var values=new LinkedHashMap<>(form);
        try {
            if(Set.of("template_save","template_place").contains(formAction)) {
                if(formAction.equals("template_save") && values.getOrDefault("name","").isBlank()) throw new IllegalArgumentException("Enter a template name.");
                if(formAction.equals("template_place") && !STATE.templates().containsKey(formTarget)) throw new IllegalArgumentException("That template is not in the current document.");
            }
            if(formAction.equals("transform")) {
                long pivots=List.of("pivotX","pivotY","pivotZ").stream().filter(k -> !values.getOrDefault(k,"").isBlank()).count();
                if(pivots!=0 && pivots!=3) throw new IllegalArgumentException("Enter all three pivot coordinates, or leave all blank.");
            }
            if(!formAction.equals("update")) values.entrySet().removeIf(e -> e.getValue().isBlank());
            String target=formTarget;
            if(formAction.equals("template_place")) {
                values.put("dimension",SurfaceEditorClient.dimension());
                for(String k:List.of("x","y","z")) if(!values.containsKey(k)) throw new IllegalArgumentException("Placement requires X, Y and Z.");
            }
            for(var entry:values.entrySet()) {
                String k=entry.getKey();
                if(Set.of("name","group","tags","dimension").contains(k)) continue;
                try {
                    if(k.startsWith("count")) {if(Integer.parseInt(entry.getValue())<1) throw new NumberFormatException();}
                    else if(!Double.isFinite(Double.parseDouble(entry.getValue()))) throw new NumberFormatException();
                } catch(NumberFormatException bad) { invalid("Invalid number: %s",SurfaceText.fieldName(k)); return; }
            }
            Page back=formBack;
            submit(formAction,target,values,formRevision,() -> go(back));
        } catch(IllegalArgumentException bad) { validation=SurfaceText.diagnosticComponent(bad.getMessage()); }
    }

    private void submitNow(String action,String target,Map<String,String> values) { submit(action,target,values,STATE.revision(),null); }
    private void submit(String action,String target,Map<String,String> values,long revision,Runnable success) {
        validation=null;
        boolean sent=SurfaceEditorClient.submit(action,target,values,revision,success == null ? null : () -> {
            if (SurfaceEditorClient.sessionActive(this)) success.run();
        });
        if (sent && page==Page.EDIT) { waitingForCommit=true; layout(); }
    }
}
