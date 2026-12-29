package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Mode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Locale;
import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Options;
import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Preview;

/** Both entry points edit a private copy until Save succeeds. */
public final class SurfaceGridScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyboxblock");
    private static final String KEY = "skyboxblock.surface.grid.";
    private static final Component TITLE = label("title");
    private static final Component SAVE = text("save", "Save");
    private static final Component SAVE_ERROR = text("save_error", "Could not save the setting. Please try again.");

    private final Screen parent;
    private Mode pendingMode;
    private Preview preview;
    private final String[] steps=new String[3];
    private final boolean[] axes=new boolean[3];
    private int auto,display,left,span,top,page;
    private boolean draggable;
    private Component error;
    private static final String[] ROWS={"create","corner","drag"};
    private static Component label(String key,Object... args) { return Component.translatable("skyboxblock.editor."+key,args); }

    public SurfaceGridScreen(Screen parent) {
        super(TITLE);
        this.parent = parent;
        load(SurfaceGridSettings.options());
    }

    private void load(Options o) {
        pendingMode=o.mode(); preview=o.preview(); draggable=o.draggable(); auto=o.auto(); display=o.display();
        axes[0]=o.x(); axes[1]=o.y(); axes[2]=o.z();
        steps[0]=Double.toString(o.create()); steps[1]=Double.toString(o.corner()); steps[2]=Double.toString(o.drag());
        error=null;
    }
    private void button(int x,int y,int w,Component name,Runnable action) {
        addRenderableWidget(Button.builder(name,b -> action.run()).bounds(x,y,w,20).build());
    }
    private Component flag(boolean on) { return label(on?"on":"off"); }
    private Component digits(int n) { return n<0?label("full"):Component.literal(Integer.toString(n)); }

    @Override
    protected void init() {
        clearWidgets(); setFocused(null);
        span=Math.min(350,width-16); left=(width-span)/2; top=Math.max(3,(height-214)/2);
        int half=(span-4)/2,third=(span-8)/3;
        button(left,top+15,half,label("grid"),() -> { page=0; init(); });
        button(left+half+4,top+15,half,label("more"),() -> { page=1; init(); });
        int choiceY=top+40;
        if (page==0) {
        addRenderableWidget(CycleButton.builder(SurfaceGridScreen::modeLabel)
                .withValues(Mode.values())
                .withInitialValue(pendingMode)
                .withTooltip(mode -> Tooltip.create(modeDescription(mode)))
                .create(left, choiceY, span, 20, label("guide"), (button, mode) -> pendingMode=mode));
            for(int i=0;i<3;i++) {
                int k=i;
                var input=new EditBox(font,left+span-106,choiceY+25+23*i,106,18,label(ROWS[i]));
                input.setMaxLength(24); input.setValue(steps[i]);
                input.setResponder(v -> { steps[k]=v; error=null; });
                input.setTooltip(Tooltip.create(label("range"))); addRenderableWidget(input);
                button(left+(third+4)*i,choiceY+94,third,Component.literal("XYZ".substring(i,i+1)+": ").append(flag(axes[i])),
                        () -> { axes[k]=!axes[k]; init(); });
            }
        } else {
            button(left,choiceY,span,label("preview",label(preview.name().toLowerCase(Locale.ROOT))),
                    () -> { preview=Preview.values()[(preview.ordinal()+1)%Preview.values().length]; init(); });
            button(left,choiceY+24,span,label("auto",digits(auto)),() -> { auto=auto==12?-1:auto+1; init(); });
            button(left,choiceY+48,span,label("display",digits(display)),() -> { display=display==12?-1:display+1; init(); });
            button(left,choiceY+72,span,label("move",flag(draggable)),() -> { draggable=!draggable; init(); });
        }
        int footerY=top+188;
        button(left,footerY,third,label("reset"),() -> { load(SurfaceGridSettings.DEFAULTS); init(); });
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left+third+4,footerY,third,20).build());
        button(left+2*(third+4),footerY,third,SAVE,this::save);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font,TITLE,(width-font.width(TITLE))/2,top,0xffaee5ff);
        if(page==0) {
            for(int i=0;i<3;i++) graphics.drawString(font,label(ROWS[i]),left+3,top+70+i*23,0xffffffff);
            graphics.drawString(font,label("range"),left,top+159,0xffd8e8f6);
        } else {
            graphics.drawString(font,label("precision"),left,top+143,0xffd8e8f6);
            graphics.drawString(font,label("switch"),left,top+158,0xffd8e8f6);
        }
        if(error!=null) graphics.drawString(font,error,left,top+174,0xffff9090);
    }

    private void save() {
        try {
            double[] values=new double[3];
            for(int i=0;i<3;i++) {
                try { values[i]=Double.parseDouble(steps[i]); }
                catch(NumberFormatException invalid) { values[i]=-1; }
                if(!Options.validStep(values[i])) { error=label("invalid",label(ROWS[i])); page=0; init(); return; }
            }
            SurfaceGridSettings.publish(new Options(pendingMode,values[0],values[1],values[2],axes[0],axes[1],axes[2],preview,auto,display,draggable));
            onClose();
        } catch (IOException | SecurityException exception) {
            LOGGER.warn("Could not save surface grid settings", exception);
            error = SAVE_ERROR;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Component text(String key, String english) {
        return Component.translatableWithFallback(KEY + key, english);
    }

    private static Component modeLabel(Mode mode) {
        return switch (mode) {
            case OFF -> text("mode.off", "Off");
            case EDITING -> text("mode.editing", "While editing");
            case AIMING -> text("mode.aiming", "While aiming");
            case HOLDING -> text("mode.holding", "While holding");
        };
    }

    private static Component modeDescription(Mode mode) {
        return switch (mode) {
            case OFF -> text("mode.off.description", "Never show the guide grid. Point markers stay visible.");
            case EDITING -> text("mode.editing.description",
                    "Show the grid only while editing, previewing, or selecting a surface. This is the default.");
            case AIMING -> text("mode.aiming.description",
                    "Also show the grid on the surface you aim at while holding the surface editor.");
            case HOLDING -> text("mode.holding.description",
                    "Also show grids on nearby visible surfaces while you hold the surface editor.");
        };
    }
}
