package dev.yg.skyboxblock.client;

import com.google.gson.*;
import dev.yg.skyboxblock.client.surface.SurfaceEditorClient;
import dev.yg.skyboxblock.surface.SurfaceClientState;
import dev.yg.skyboxblock.surface.SurfaceModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import java.util.LinkedHashMap;
import java.util.Map;

/** Used only by the explicitly enabled file-controlled fixture, never ordinary play. */
final class SurfaceFixtureActions {
    private SurfaceFixtureActions() {}
    static void apply(Minecraft mc,JsonObject request) throws Exception {
        mc.gui.setScreen(null);
        if(request.has("surfaceRequest")){
            var op=request.getAsJsonObject("surfaceRequest");Map<String,String> values=new LinkedHashMap<>();
            if(op.has("values"))op.getAsJsonObject("values").entrySet().forEach(e->values.put(e.getKey(),e.getValue().getAsString()));
            SurfaceEditorClient.request(op.get("action").getAsString(),op.has("target")?op.get("target").getAsString():"",values);
        }
        if(!request.has("surfaceUi"))return;
        String page=request.get("surfaceUi").getAsString();
        SurfaceEditorClient.openAt(mc.player.getX(),mc.player.getEyeY(),mc.player.getZ()+8,180,0);
        if(page.equals("edit")){
            var first=SurfaceClientState.INSTANCE.list().stream().filter(s->s.dimension().equals(mc.level.dimension().identifier().toString())).findFirst().orElseThrow();
            var method=mc.gui.screen().getClass().getDeclaredMethod("edit",SurfaceModel.Spec.class);method.setAccessible(true);method.invoke(mc.gui.screen(),first);
        }else if(!page.equals("home")){
            String label=page.equals("list")?"Surfaces":page.equals("templates")?"Templates":"New surface";
            Button found=null;for(var child:mc.gui.screen().children())if(child instanceof Button b&&b.getMessage().getString().equals(label)){found=b;break;}
            if(found==null)throw new IllegalStateException("Missing GUI button: "+label);
            found.onPress(new net.minecraft.client.input.InputWithModifiers(){
                @Override public int input(){return org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;}
                @Override public int modifiers(){return 0;}
            });
        }
    }
    static JsonObject state(Minecraft mc){
        var state=SurfaceClientState.INSTANCE;JsonObject result=new JsonObject();result.addProperty("revision",state.revision());
        result.add("document",JsonParser.parseString(SurfaceModel.encodeSnapshot(state.revision(),state.list(),state.templates())));
        result.addProperty("preview",state.preview()!=null);
        result.addProperty("screen",mc.gui.screen()==null?"":mc.gui.screen().getClass().getName());
        JsonArray widgets=new JsonArray();if(mc.gui.screen()!=null)for(var child:mc.gui.screen().children())if(child instanceof AbstractWidget w){
            JsonObject item=new JsonObject();item.addProperty("type",w.getClass().getSimpleName());item.addProperty("label",w.getMessage().getString());
            item.addProperty("x",w.getX());item.addProperty("y",w.getY());item.addProperty("width",w.getWidth());item.addProperty("height",w.getHeight());widgets.add(item);
        }
        result.add("widgets",widgets);return result;
    }
}
