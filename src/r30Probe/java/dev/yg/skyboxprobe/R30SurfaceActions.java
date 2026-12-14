package dev.yg.skyboxprobe;

import com.google.gson.*;
import dev.yg.skyboxblock.client.surface.SurfaceEditorClient;
import dev.yg.skyboxblock.surface.SurfaceClientState;
import dev.yg.skyboxblock.surface.SurfaceModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import java.util.LinkedHashMap;
import java.util.Map;

/** R39 owned-fixture actions only; never included in the production mod. */
final class R30SurfaceActions {
    private static JsonObject phase;
    private static boolean done;
    private static long started;
    private R30SurfaceActions() {}
    static boolean apply(Minecraft mc, JsonObject request) throws Exception {
        if(phase!=request){phase=request;done=false;started=System.nanoTime();}
        if(done)return true;
        long required=request.has("surfaceWaitRevision")?request.get("surfaceWaitRevision").getAsLong():0;
        if(SurfaceClientState.INSTANCE.revision()<required){
            if(System.nanoTime()-started>15_000_000_000L)throw new IllegalStateException("Surface snapshot did not reach revision "+required);
            return false;
        }
        if(request.has("guiScenario")){dev.yg.skyboxblock.client.surface.SurfaceUiProbe.apply(mc,request);done=true;return true;}
        if(request.has("surfaceRequest")){
            var op=request.getAsJsonObject("surfaceRequest");
            Map<String,String> values=new LinkedHashMap<>();
            if(op.has("values"))op.getAsJsonObject("values").entrySet().forEach(e->values.put(e.getKey(),e.getValue().getAsString()));
            SurfaceEditorClient.request(op.get("action").getAsString(),op.has("target")?op.get("target").getAsString():"",values);
        }
        if(request.has("surfaceUi")){
            String page=request.get("surfaceUi").getAsString();
            SurfaceEditorClient.openAt(mc.player.getX(),mc.player.getEyeY(),mc.player.getZ()+8,180,0);
            if(page.equals("edit")){
                var first=SurfaceClientState.INSTANCE.list().stream().filter(s->s.dimension().equals(mc.level.dimension().location().toString())).findFirst().orElseThrow();
                var method=mc.screen.getClass().getDeclaredMethod("edit",SurfaceModel.Spec.class);method.setAccessible(true);method.invoke(mc.screen,first);
            }else if(!page.equals("home")){
                String label=page.equals("list")?"Surfaces":page.equals("templates")?"Templates":"New surface";
                Button found=null;
                for(var child:mc.screen.children())if(child instanceof Button button&&button.getMessage().getString().equals(label)){found=button;break;}
                if(found==null)throw new IllegalStateException("Missing GUI button: "+label);
                found.onPress();
            }
        }
        done=true;return true;
    }
    static JsonObject state(Minecraft mc){
        var state=SurfaceClientState.INSTANCE;
        JsonObject result=new JsonObject();result.addProperty("revision",state.revision());
        result.add("document",JsonParser.parseString(SurfaceModel.encodeSnapshot(state.revision(),state.list(),state.templates())));
        result.addProperty("preview",state.preview()!=null);
        result.addProperty("screen",mc.screen==null?"":mc.screen.getClass().getName());
        JsonArray widgets=new JsonArray();if(mc.screen!=null)for(var child:mc.screen.children())if(child instanceof AbstractWidget w){
            JsonObject item=new JsonObject();item.addProperty("type",w.getClass().getSimpleName());item.addProperty("label",w.getMessage().getString());
            item.addProperty("x",w.getX());item.addProperty("y",w.getY());item.addProperty("width",w.getWidth());item.addProperty("height",w.getHeight());widgets.add(item);
        }
        result.add("widgets",widgets);result.add("guiDetails",dev.yg.skyboxblock.client.surface.SurfaceUiProbe.details(mc));return result;
    }
}
