package dev.yg.skyboxblock.client.surface;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;
import java.util.ArrayList;

/** Small native-font readout for aiming and suspended editor sessions. */
final class SurfaceHud {
    private SurfaceHud() {}
    static void register() { HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("skyboxblock","surface_feedback"),SurfaceHud::draw); }
    private static void draw(GuiGraphicsExtractor graphics,DeltaTracker delta) {
        var text=SurfaceEditorClient.hudText();if(text.isEmpty())return;
        int width=Math.min(360,graphics.guiWidth()-16);if(width<40)return;
        var font=Minecraft.getInstance().font;var lines=new ArrayList<FormattedCharSequence>();
        int max=Math.max(1,Math.min(12,(graphics.guiHeight()-20)/11));
        for(var component:text)for(var line:font.split(component,width-12)) {if(lines.size()<max)lines.add(line);}
        int longest=0;for(var line:lines)longest=Math.max(longest,font.width(line));
        graphics.fill(5,5,longest+16,12+lines.size()*11,0xc0101b28);
        int y=10;for(var line:lines){graphics.text(font,line,10,y,0xffdcf5ff,false);y+=11;}
    }
}
