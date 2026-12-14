package dev.yg.skyboxblock.client.surface;

import dev.yg.skyboxblock.client.surface.SurfaceGridSettings.Mode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

/** Client-local grid settings shared by the editor and the optional Mod Menu entrypoint. */
public final class SurfaceGridScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyboxblock");
    private static final String KEY = "skyboxblock.surface.grid.";
    private static final Component TITLE = text("title", "Editor: When to show the guide grid");
    private static final Component SAVE = text("save", "Save");
    private static final Component SAVE_ERROR = text("save_error", "Could not save the setting. Please try again.");

    private final Screen parent;
    private Mode pendingMode;
    private boolean saveFailed;
    private int top;
    private int descriptionY;
    private int buttonWidth;
    private List<FormattedCharSequence> titleLines;
    private List<FormattedCharSequence> descriptionLines;
    private List<FormattedCharSequence> errorLines;

    public SurfaceGridScreen(Screen parent) {
        super(TITLE);
        this.parent = parent;
        pendingMode = SurfaceGridSettings.mode();
    }

    @Override
    protected void init() {
        buttonWidth = Math.max(1, Math.min(310, width - 24));
        top = Math.max(8, (height - 128) / 2);
        titleLines = font.split(TITLE, buttonWidth);
        errorLines = font.split(SAVE_ERROR, buttonWidth);
        int left = (width - buttonWidth) / 2;
        int choiceY = top + titleLines.size() * font.lineHeight + 10;
        descriptionY = choiceY + 28;
        updateDescription();
        addRenderableWidget(CycleButton.builder(SurfaceGridScreen::modeLabel, pendingMode)
                .withValues(Mode.values())
                .withTooltip(mode -> Tooltip.create(modeDescription(mode)))
                .displayOnlyValue()
                .create(left, choiceY, buttonWidth, 20, TITLE, (button, mode) -> {
                    pendingMode = mode;
                    saveFailed = false;
                    updateDescription();
                }));

        int footerY = Math.max(choiceY + 22, Math.min(top + 106, height - 24));
        int halfWidth = (buttonWidth - 8) / 2;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left, footerY, halfWidth, 20).build());
        addRenderableWidget(Button.builder(SAVE, button -> save())
                .bounds(left + halfWidth + 8, footerY, buttonWidth - halfWidth - 8, 20).build());
    }

    private void updateDescription() {
        descriptionLines = font.split(modeDescription(pendingMode), buttonWidth);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        drawLines(graphics, titleLines, top, 0xffffffff);
        int nextY = drawLines(graphics, descriptionLines, descriptionY, 0xffdddddd);
        if (saveFailed) drawLines(graphics, errorLines, nextY + 6, 0xffff9090);
    }

    private int drawLines(GuiGraphicsExtractor graphics, List<FormattedCharSequence> lines, int y, int color) {
        for (FormattedCharSequence line : lines) {
            graphics.text(font, line, (width - font.width(line)) / 2, y, color);
            y += font.lineHeight + 2;
        }
        return y;
    }

    private void save() {
        try {
            SurfaceGridSettings.saveMode(pendingMode);
            onClose();
        } catch (IOException | SecurityException exception) {
            LOGGER.warn("Could not save surface grid settings", exception);
            saveFailed = true;
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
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
