package dev.yg.skyboxblock.client.surface;

import net.minecraft.world.phys.Vec3;

/** UI feedback ordering, independent tab positions and marker coordinates; no game instance. */
public final class SurfaceGuiRegression {
    private static int checks;
    public static void main(String[] args) {
        var f=new SurfaceFeedback();check(!f.ready(),"fresh connection waits for a document");
        f.refresh(1);check(f.text().fallback().equals("Refreshing the surface document…"),"refresh is immediate");
        check(f.refreshResult(1,true,"Surface snapshot sent")&&!f.ready(),"ACK alone is not a completed refresh");
        check(f.snapshot(4,4,2)&&f.ready(),"validated snapshot completes refresh");
        check(f.text().fallback().startsWith("Synchronized"),"refreshing banner replaced");
        f.refresh(2);check(f.snapshot(4,4,2),"same-version full snapshot completes explicit refresh");
        check(f.refreshResult(2,false,"late error")&&f.ready()&&f.text().fallback().startsWith("Synchronized"),"late ACK cannot replace newer snapshot feedback");
        f.refresh(3);check(!f.snapshot(3,4,1)&&!f.ready(),"old snapshot does not end refresh");
        check(!f.refreshResult(2,true,"old ACK"),"stale ACK ignored");
        check(f.refreshResult(3,false,"rate limited")&&!f.ready()&&f.text().fallback().equals("Refresh failed: %s"),"failed refresh is visible");
        f.snapshot(5,5,2);f.request(4);f.document(6,2);
        check(f.text().fallback().equals("Working…"),"document update preserves pending feedback");
        f.snapshot(6,6,2);check(f.text().fallback().equals("Working…"),"snapshot while mutation pending preserves request feedback");
        check(f.result(4,true,"update: 1 affected",6)&&f.text().fallback().equals("Completed · revision %s"),"mutation success replaces pending state");
        check(!f.result(4,false,"duplicate error",6),"duplicate mutation result ignored");
        f.request(5);f.info("Surface: %s","Group 100% 中文");
        check(f.result(5,true,"done",7)&&f.text().args().getFirst().equals("Group 100% 中文"),"newer selection status and user values survive late results");
        f.recover("Surface transfer timed out.");check(!f.ready(),"recovery blocks edits");
        f.unavailable();check(f.text().fallback().equals("This server has no surface editor channel."),"missing channel ends refreshing feedback");
        f.snapshot(8,8,1);f.request(8);f.pendingMessage();
        check(f.result(8,true,"done",9)&&f.text().fallback().equals("Completed · revision %s"),"repeated click hint does not stay pending after completion");
        f.reset();check(!f.ready()&&f.text().fallback().isEmpty(),"disconnect clears feedback");
        var tabs=new SurfaceScreen.EditTabs();
        check(tabs.switchTo(SurfaceScreen.EditSection.SHAPE,5)==0,"new section starts at top");
        check(tabs.switchTo(SurfaceScreen.EditSection.POSITION,3)==5,"position scroll retained");
        check(tabs.switchTo(SurfaceScreen.EditSection.SHAPE,7)==3,"shape scroll retained independently");
        tabs.reset();check(tabs.active==SurfaceScreen.EditSection.POSITION,"new draft resets section");
        Vec3 point=new Vec3(-29999999.125,141.625,10.25);
        var lines=SurfaceGuides.pointMarker(point,.125,false);check(lines.size()==15,"marker is a wire cube and three axes");
        for(var line:lines) {
            check(!line.arrow(),"P1 uses primary color");
            check(Double.isFinite(line.x1())&&Math.abs(line.x1()-point.x)<=.21250001,"marker stays local at far coordinates");
            check(Math.abs(line.y1()-point.y)<=.21250001&&Math.abs(line.z1()-point.z)<=.21250001,"marker has bounded world coordinates");
        }
        check(SurfaceGuides.pointMarker(point,.125,true).stream().allMatch(SurfaceGuides.Line::arrow),"P2 has distinct secondary color");
        check(SurfaceGuides.pointMarker(new Vec3(Double.NaN,0,0),1,false).isEmpty(),"invalid point is not rendered");
        check(SurfaceGuides.pointMarker(point,0,false).isEmpty(),"zero marker size rejected");
        draftHistory();
        gridModes();
        System.out.println("SurfaceGuiRegression: "+checks+" checks passed");
    }
    private static void draftHistory() {
        var history=new SurfaceDraftHistory();
        var fields=new java.util.LinkedHashMap<>(java.util.Map.of("x","1.0","name","A"));
        history.reset(fields);
        check(!history.canUndo() && !history.canRedo(),"clean draft has no history");
        fields.put("x","-"); history.record(fields,"x",100);
        fields.put("x","-2.50"); history.record(fields,"x",200);
        check(history.step(false,fields) && fields.get("x").equals("1.0"),"typing grouped and undone");
        check(!history.step(false,fields),"undo stops at draft origin");
        check(history.step(true,fields) && fields.get("x").equals("-2.50"),"redo preserves raw precision");
        fields.put("x","-"); history.record(fields,"x",300);
        fields.put("x","3"); history.record(fields,"x",1_000_000_300L);
        check(history.step(false,fields) && fields.get("x").equals("-"),"incomplete number survives history");
        fields.put("name","B"); history.record(fields,"name",1_000_000_301L);
        check(!history.canRedo(),"new branch clears future");
        fields.put("x","0"); fields.put("name","C"); history.record(fields,null,1_000_000_302L);
        check(history.step(false,fields) && fields.get("name").equals("B") && fields.get("x").equals("-"),"bulk operation rolled back together");
        history.reset(fields);
        check(!history.canUndo() && !history.canRedo(),"another draft / refresh clears both stacks");
        for(int i=0;i<99;i++) { fields.put("x",Integer.toString(i)); history.record(fields,null,i); }
        int count=0; while(history.step(false,fields)) count++;
        check(count==SurfaceDraftHistory.LIMIT,"bounded undo");
        while(history.step(true,fields)) count--;
        check(count==0 && fields.get("x").equals("98"),"bounded redo");
    }
    private static void gridModes() {
        var near=dev.yg.skyboxblock.surface.SurfaceModel.create(java.util.Map.of("z","2"));
        var far=dev.yg.skyboxblock.surface.SurfaceModel.create(java.util.Map.of("z","5"));
        var hidden=dev.yg.skyboxblock.surface.SurfaceModel.create(java.util.Map.of("z","1","enabled","false"));
        var other=dev.yg.skyboxblock.surface.SurfaceModel.create(java.util.Map.of("z","1","dimension","minecraft:the_end"));
        var specs=java.util.List.of(far,other,near,hidden);
        var eye=Vec3.ZERO; var look=new Vec3(0,0,1);
        var dim=near.dimension();
        for(var mode:java.util.List.of(SurfaceGridSettings.Mode.OFF,SurfaceGridSettings.Mode.EDITING))
            check(SurfaceGuides.held(mode,specs,dim,eye,look,128).isEmpty(),"no idle guides in "+mode);
        check(SurfaceGuides.held(SurfaceGridSettings.Mode.AIMING,specs,dim,eye,look,128).equals(java.util.List.of(near)),"aim selects nearest");
        check(SurfaceGuides.held(SurfaceGridSettings.Mode.AIMING,specs,dim,eye,look,1).isEmpty(),"block hit clips pick");
        check(SurfaceGuides.held(SurfaceGridSettings.Mode.HOLDING,specs,dim,eye,look,128).equals(java.util.List.of(near,far)),"nearby excludes hidden and other dimension");
        check(SurfaceGuides.held(SurfaceGridSettings.Mode.HOLDING,specs,dim,new Vec3(0,0,-135),look,128).isEmpty(),"nearby radius bounded");
        var crowd=new java.util.ArrayList<dev.yg.skyboxblock.surface.SurfaceModel.Spec>();
        for(int i=32;i>0;i--)crowd.add(dev.yg.skyboxblock.surface.SurfaceModel.create(java.util.Map.of("z",Integer.toString(i))));
        var shown=SurfaceGuides.held(SurfaceGridSettings.Mode.HOLDING,crowd,dim,eye,look,128);
        check(shown.size()==16 && shown.getLast().z()==16,"nearest sixteen only");
        check(SurfaceGuides.gridLines(near).size()==13,"plane grid includes cross lines and normal");
    }
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
}
