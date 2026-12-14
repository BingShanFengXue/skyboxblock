package dev.yg.skyboxblock.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.yg.skyboxblock.SkyBlockEntity;
import dev.yg.skyboxblock.SkyBlock;
import dev.yg.skyboxblock.SkyStyle;
import java.util.EnumMap;
import dev.yg.skyboxblock.SkyboxBlockMod;
import dev.yg.skyboxblock.mixin.CloudMeshAccess;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** World-space sky with view-owned state, early occlusion and an immediate per-view Iris resolve. */
public final class SkyWorldRenderer {
    private static final ArrayDeque<Frame> FRAMES=new ArrayDeque<>();
    private static final ArrayDeque<GameView> GAME_VIEWS=new ArrayDeque<>();
    private static final SkyMesh MESH=new SkyMesh();
    private static final java.util.ArrayList<LongOpenHashSet> SEEN_POOL=new java.util.ArrayList<>();
    private static final java.util.ArrayList<java.util.HashMap<dev.yg.skyboxblock.SkySkin,MaterialBatch>> BATCH_POOL=new java.util.ArrayList<>();
    private static GeometryCache ROOT_GEOMETRY_CACHE;
    private static final SkySectionGeometryCache<dev.yg.skyboxblock.SkySkin> SECTION_GEOMETRY_CACHE = SkySectionCacheAccess.cache();
    private static final boolean LEGACY_RENDER_PATH=Boolean.getBoolean("skyboxblock.perf.baseline");
    private static final int[] FACE_TRIANGLES={0,1,2,0,2,3};
    private static final Direction[] DIRECTIONS=Direction.values();
    private static final boolean CAPTURE_PATH=Boolean.getBoolean("skyboxfixture.enabled") || SeamScan.enabled();
    private static final boolean LEGACY_SEAMS=Boolean.getBoolean("skyboxblock.regression")
            && Boolean.getBoolean("skyboxblock.regression.negativeSeams");
    private static final boolean LEGACY_ENTITY_VALIDITY=Boolean.getBoolean("skyboxblock.regression")
            && Boolean.getBoolean("skyboxblock.regression.negativeEntityValidity");
    private static ShaderInstance shader,resolveShader;
    private static int depthTexture,depthWidth,depthHeight,debugFrames,megaCompositeLogs;
    private static long transaction,viewCounter;
    private static Frame lastRoot;

    private static final class GeometryKey {
        final java.lang.ref.WeakReference<ClientLevel> level;
        final java.lang.ref.WeakReference<LevelRenderer> renderer;
        final long x,y,z,epoch;
        final SurfaceRenderBridge.Stamp surfaceStamp;
        final int skyDistance,gameDistance;
        final Matrix4f projection,view;
        GeometryKey(Frame frame) {
            level=new java.lang.ref.WeakReference<>(frame.level);
            renderer=new java.lang.ref.WeakReference<>(frame.renderer);
            x=Double.doubleToLongBits(frame.camera.x);y=Double.doubleToLongBits(frame.camera.y);z=Double.doubleToLongBits(frame.camera.z);
            epoch=frame.geometryEpoch;skyDistance=frame.renderDistance;surfaceStamp=frame.surfaces.stamp();
            gameDistance=Minecraft.getInstance().options.renderDistance().get();
            projection=new Matrix4f(frame.projection);view=new Matrix4f(frame.view);
        }
        boolean matches(GeometryKey other) {
            return other!=null && level.get()!=null && level.get()==other.level.get()
                    && renderer.get()!=null && renderer.get()==other.renderer.get()
                    && x==other.x && y==other.y && z==other.z && epoch==other.epoch && surfaceStamp.equals(other.surfaceStamp)
                    && skyDistance==other.skyDistance && gameDistance==other.gameDistance
                    && projection.equals(other.projection) && view.equals(other.view);
        }
    }
    private static final class GeometryCache {
        final GeometryKey key;
        final java.util.LinkedHashMap<dev.yg.skyboxblock.SkySkin,MaterialBatch> materials;
        final int blocks,floats,normal,recovered,culled,faces;
        final long signature;
        final boolean vanillaCanvas;
        final float[] combinedVertices;
        GeometryCache(Frame frame) {
            key=new GeometryKey(frame);materials=new java.util.LinkedHashMap<>(frame.materials);
            blocks=frame.seen.size();floats=frame.floatCount;normal=frame.normalCollected;recovered=frame.recoveredCollected;
            culled=frame.culledFaces;faces=frame.floatCount/18;signature=frame.geometrySignature;vanillaCanvas=frame.usesVanillaCanvas;
            combinedVertices=frame.vertices;
        }
        void apply(Frame frame) {
            frame.geometryReused=true;frame.cachedBlocks=blocks;frame.cachedNormalCollected=normal;
            frame.cachedRecoveredCollected=recovered;frame.cachedCulledFaces=culled;
            frame.materials.putAll(materials);frame.floatCount=floats;frame.geometrySignature=signature;
            frame.usesVanillaCanvas=vanillaCanvas;
            if(frame.keepCombinedVertices) frame.vertices=combinedVertices;
        }
    }
    private static boolean geometryCacheEligible(Frame frame) {
        return frame.root && frame.viewSlot==0 && frame.renderSkybox && !frame.portal && !frame.shadow && !frame.mirrored
                && !LEGACY_RENDER_PATH && !CAPTURE_PATH && !SeamScan.enabled()
                && !Boolean.getBoolean("skyboxblock.regression")
                && !ModCompat.DISTANT_HORIZONS && !ModCompat.IMMERSIVE_PORTALS;
    }
    private static void reuseGeometryIfAvailable(Frame frame) {
        if(!frame.geometryCacheable) {if(frame.viewSlot==0)ROOT_GEOMETRY_CACHE=null;return;}
        GeometryCache cache=ROOT_GEOMETRY_CACHE;
        if(cache==null || !cache.key.matches(new GeometryKey(frame))
                || (frame.keepCombinedVertices && cache.combinedVertices==null)) {ROOT_GEOMETRY_CACHE=null;return;}
        cache.apply(frame);
    }
    private static void cacheGeometry(Frame frame) {
        if(frame.geometryReused || !frame.geometryCacheable || frame.materials.isEmpty()) return;
        if(SkyBlockEntity.geometryEpoch()!=frame.geometryEpoch) {ROOT_GEOMETRY_CACHE=null;return;}
        ROOT_GEOMETRY_CACHE=new GeometryCache(frame);
    }
    private static void validateReusedGeometry(Frame frame) {
        if(!frame.geometryReused)return;
        GeometryCache cache=ROOT_GEOMETRY_CACHE;
        if(cache!=null && frame.geometryEpoch==SkyBlockEntity.geometryEpoch()
                && cache.key.matches(new GeometryKey(frame)))return;
        ROOT_GEOMETRY_CACHE=null;frame.geometryReused=false;frame.cachedBlocks=0;
        frame.cachedNormalCollected=frame.cachedRecoveredCollected=frame.cachedCulledFaces=0;
        frame.materials.clear();frame.seen.clear();frame.floatCount=0;frame.geometrySignature=0;
        frame.normalCollected=frame.recoveredCollected=frame.culledFaces=0;frame.usesVanillaCanvas=false;
    }
    static boolean reusesGeometryInView() {Frame frame=current();return frame!=null&&frame.geometryReused;}
    private static LongOpenHashSet seenForSlot(int slot) {
        while(SEEN_POOL.size()<=slot)SEEN_POOL.add(new LongOpenHashSet());
        LongOpenHashSet seen=SEEN_POOL.get(slot);seen.clear();return seen;
    }
    private static MaterialBatch batchForSlot(int slot,dev.yg.skyboxblock.SkySkin skin) {
        while(BATCH_POOL.size()<=slot)BATCH_POOL.add(new java.util.HashMap<>());
        MaterialBatch batch=BATCH_POOL.get(slot).computeIfAbsent(skin,ignored -> new MaterialBatch());
        batch.clear();return batch;
    }

    private static final class GameView {
        final boolean root;
        final int entryWorldDepth;
        Frame frame;
        int children;
        int portalSlot=-1,shadowSlot=-1;
        GameView(boolean root) { this.root=root; entryWorldDepth=FRAMES.size(); }
    }

    static final class MaterialBatch {
        float[] vertices=new float[1024];
        int count;
        long revision;
        void clear(){count=0;revision++;}
        boolean needsUpload(long uploadedRevision,int uploadedCount){return uploadedRevision!=revision||uploadedCount!=count;}
    }

    public static final class Frame {
        public final LevelRenderer renderer;
        public final ClientLevel level;
        public final Vec3 camera;
        public final Matrix4f projection,view;
        public final Matrix4f skyProjection=new Matrix4f();
        private final Matrix4f panoramaRayInverse=new Matrix4f();
        public final org.joml.Vector2f rasterScale=new org.joml.Vector2f(1,1);
        public final org.joml.Vector2f rasterJitter=new org.joml.Vector2f();
        public final float partialTick;
        public final boolean portal,shadow,root,mirrored;
        final boolean renderSkybox;
        final int renderDistance;
        final boolean diagnosticsEnabled;
        final SkyboxConfig.DistanceSource renderDistanceSource;
        final boolean renderControlledByServer;
        boolean diagnosticsComplete, opaqueRendered;
        String diagnosticDrawReason;
        int diagnosticPortalSlot=-1,diagnosticShadowSlot=-1;
        private boolean usesVanillaCanvas;
        public final int viewSlot;
        public final long viewId,rootTransaction;
        public Vector4f clipPlane;
        public SkyDisplayState sky;
        public int framebuffer,ownSkyCoverageTexture,ownSkyColorTexture,distantDepthTexture;
        public boolean distantDepthEnabled,distantOpaqueReady,distantHdrReady,edgeHistoryUsed;
        public int edgeHistoryFrames;
        public boolean surfaceLayerUsed;
        public int surfaceLayerSamples;
        /** Borrowed current native-DH backdrop; never an input to generated sky and never deleted here. */
        public boolean nativeBackgroundReady;
        public int nativeBackgroundColorTexture;
        public long geometrySignature;
        public boolean nativeSkyFogCaptured;
        public float nativeSkyFogStart,nativeSkyFogEnd;
        public int nativeSkyFogShape;
        /** Full physical GL viewport, separate from the pack's active lower-left raster. */
        public int[] targetViewport=new int[4],viewport=new int[4];
        public double[] depthRange=new double[2];
        public int floatCount,finalResolveCount;
        public int supplementColumnsVisited,supplementChunksVisited,supplementEntriesVisited;
        public int supplementDistanceCandidates,supplementFrustumRejected,supplementFrustumAccepted;
        public int sectionCacheHits,sectionCacheRebuilds;
        int normalCollected,recoveredCollected,culledFaces,surfaceDrawCalls;
        long surfaceUploadBytes;
        public boolean drawn,finalResolved,irisFinalHook,genericPackLateOverlay;
        public boolean itrpMaterialWrites,itrpBackgroundInjected;
        public boolean exposureMeterCorrected,exposureMeterRestored;
        public int exposureMeterSource,exposureMeterProxy;
        public boolean privateSkyClipBefore,privateSkyClipDuring;
        public int itrpInjectionCount,itrpSceneInputTexture,itrpOpaqueDepthTexture,itrpExposureTexture;
        public String itrpBridgeFailure,referenceWorld,referenceDisplay,preViewImage,postViewImage,viewImageStage;
        public int colorAttachment;
        private float[] vertices;
        private final LongOpenHashSet seen;
        private final boolean keepCombinedVertices;
        private long geometryEpoch;
        private SurfaceRenderBridge.Snapshot surfaces;
        private final boolean geometryCacheable;
        boolean geometryReused;
        boolean sectionGeometryMode;
        private int cachedBlocks,cachedNormalCollected,cachedRecoveredCollected,cachedCulledFaces;
        private final java.util.HashSet<SkySectionGeometryCache.SectionKey> sectionSeen=new java.util.HashSet<>();
        private final java.util.LinkedHashMap<dev.yg.skyboxblock.SkySkin,MaterialBatch> materials=new java.util.LinkedHashMap<>();
        private long cachedChunkKey=Long.MIN_VALUE;
        private LevelChunk cachedChunk;

        Frame(LevelRenderer renderer,Camera camera,Matrix4f view,Matrix4f projection,float partialTick) {
            this.renderer=renderer;
            level=((CloudMeshAccess)renderer).skyboxblock$getLevel();
            var config=SkyboxConfig.get();
            renderSkybox=config.environment().rendersSkybox();
            renderDistance=config.skyboxRenderDistance();
            renderDistanceSource=config.skyboxRenderDistanceSource();
            diagnosticsEnabled=SkyF3Diagnostics.captureThisFrame();
            renderControlledByServer=diagnosticsEnabled && SkyboxServerState.enforced();
            keepCombinedVertices=LEGACY_RENDER_PATH || CAPTURE_PATH || SeamScan.enabled()
                    || ModCompat.irisActive() || ModCompat.DISTANT_HORIZONS;
            if(keepCombinedVertices) vertices=new float[1024];
            this.camera=camera.getPosition();
            this.projection=new Matrix4f(projection); this.view=new Matrix4f(view); this.partialTick=partialTick;
            portal=ModCompat.portalRendering(); shadow=ModCompat.irisShadowPass(); mirrored=ModCompat.mirroredPortal();
            root=GAME_VIEWS.isEmpty() ? !portal : GAME_VIEWS.peek().root;
            viewSlot=Math.max(0,GAME_VIEWS.size()-1);
            seen=seenForSlot(viewSlot);
            viewId=++viewCounter; rootTransaction=transaction;
            geometryEpoch=SkyBlockEntity.geometryEpoch();
            surfaces=surfaceSnapshot();
            geometryCacheable=geometryCacheEligible(this);
            sectionGeometryMode=geometryCacheable;
            reuseGeometryIfAvailable(this);
        }
        private SurfaceRenderBridge.Snapshot surfaceSnapshot() {
            return SurfaceRenderBridge.capture(renderSkybox && !shadow && level!=null ? level : null,
                    level==null ? null : level.dimension().location().toString());
        }
        SkyGeometryMath.HistoryKey geometryHistoryKey() {
            var stamp=surfaces.stamp();
            return new SkyGeometryMath.HistoryKey(geometryEpoch,stamp.revision(),stamp.preview(),geometrySignature);
        }
        private void appendSurface(dev.yg.skyboxblock.SkySkin skin,double[] positions,double x,double y,double z,boolean back) {
            if(skin.texture()==null && skin.shaderMode()==0)usesVanillaCanvas=true;
            MaterialBatch batch=materials.computeIfAbsent(skin,s->batchForSlot(viewSlot,s));
            int length=positions.length, start=batch.count;
            if(start+length>batch.vertices.length)batch.vertices=Arrays.copyOf(batch.vertices,Math.max(batch.vertices.length*2,start+length));
            batch.count=SkyGeometryMath.appendSurface(batch.vertices,start,positions,x,y,z,back);
            if(keepCombinedVertices) {
                if(vertices==null)vertices=new float[1024];
                if(floatCount+length>vertices.length)vertices=Arrays.copyOf(vertices,Math.max(vertices.length*2,floatCount+length));
                System.arraycopy(batch.vertices,start,vertices,floatCount,length);
            }
            floatCount+=length;
        }
        public int blocks() { return geometryReused?cachedBlocks:seen.size(); }
        public int vertices() { return floatCount/3; }
        boolean collected(long packed) { return seen.contains(packed); }
        Iterable<dev.yg.skyboxblock.SkySkin> materialSkins() { return materials.keySet(); }
        long[] collectedPositions() { return seen.toLongArray(); }
        private void face(dev.yg.skyboxblock.SkySkin skin,int x,int y,int z,float[] corners) {
            if(skin.texture()==null && skin.shaderMode()==0) usesVanillaCanvas=true;
            MaterialBatch batch=materials.get(skin);
            if(batch==null) {
                batch=batchForSlot(viewSlot,skin);
                materials.put(skin,batch);
            }
            if(batch.count+18>batch.vertices.length)
                batch.vertices=Arrays.copyOf(batch.vertices,Math.max(batch.vertices.length*2,batch.count+18));
            if(keepCombinedVertices) {
                if(vertices==null) vertices=new float[1024];
                if(floatCount+18>vertices.length) vertices=Arrays.copyOf(vertices,Math.max(vertices.length*2,floatCount+18));
            }
            int batchStart=batch.count, combinedStart=floatCount;
            for(int vertex:FACE_TRIANGLES) {
                int o=vertex*3;
                float px=LEGACY_SEAMS ? (float)(x-camera.x)+corners[o] : SkyRenderMath.relativeGridVertex(x,corners[o],camera.x);
                float py=LEGACY_SEAMS ? (float)(y-camera.y)+corners[o+1] : SkyRenderMath.relativeGridVertex(y,corners[o+1],camera.y);
                float pz=LEGACY_SEAMS ? (float)(z-camera.z)+corners[o+2] : SkyRenderMath.relativeGridVertex(z,corners[o+2],camera.z);
                batch.vertices[batchStart]=px; batch.vertices[batchStart+1]=py; batch.vertices[batchStart+2]=pz;
                if(keepCombinedVertices) {
                    vertices[combinedStart]=px; vertices[combinedStart+1]=py; vertices[combinedStart+2]=pz;
                }
                batchStart+=3; combinedStart+=3;
            }
            batch.count+=18; floatCount+=18;
        }
    }
    private static SkySectionGeometryCache.Mesh<dev.yg.skyboxblock.SkySkin> buildSectionMesh(
            Frame frame,SkySectionGeometryCache.SectionKey key) {
        int chunkX=key.x(),chunkZ=key.z();
        LevelChunk chunk=frame.level.getChunkSource().getChunkNow(chunkX,chunkZ);
        if(chunk==null)return new SkySectionGeometryCache.Mesh<>(java.util.Map.of(),0,0);
        java.util.LinkedHashMap<dev.yg.skyboxblock.SkySkin,FloatBuilder> grouped=new java.util.LinkedHashMap<>();
        java.util.ArrayList<SkySectionGeometryCache.Mesh.BlockRange<dev.yg.skyboxblock.SkySkin>> ranges=new java.util.ArrayList<>();
        int faces=0,blocks=0;
        for(SkyBlockEntity entity:SkyBlockEntity.loadedSectionMembers(frame.level,key)) {
            BlockPos pos=entity.getBlockPos();
            if((pos.getX()>>4)!=key.x() || (pos.getY()>>4)!=key.y() || (pos.getZ()>>4)!=key.z())continue;
            if(entity.isRemoved())continue;
            var state=chunk.getBlockState(pos);
            if(!(state.getBlock() instanceof SkyBlock skyBlock) || chunk.getBlockEntities().get(pos)!=entity
                    || entity.getBlockState()!=state)continue;
            dev.yg.skyboxblock.SkySkin skin=skyBlock.skin();
            blocks++;
            var target=grouped.computeIfAbsent(skin,ignored->new FloatBuilder());
            int start=target.size();
            for(Direction direction:DIRECTIONS) if(entity.shouldRenderFace(direction)) {
                float[] corners=FACES[direction.ordinal()];
                for(int vertex:FACE_TRIANGLES) {
                    int o=vertex*3;
                    target.add((pos.getX()&15)+corners[o]);
                    target.add((pos.getY()&15)+corners[o+1]);
                    target.add((pos.getZ()&15)+corners[o+2]);
                }
                faces++;
            }
            if(target.size()>start)ranges.add(new SkySectionGeometryCache.Mesh.BlockRange<>(pos.asLong(),skin,start,target.size()));
        }
        java.util.LinkedHashMap<dev.yg.skyboxblock.SkySkin,float[]> vertices=new java.util.LinkedHashMap<>();
        grouped.forEach((skin,values)->vertices.put(skin,values.toArray()));
        return new SkySectionGeometryCache.Mesh<>(vertices,blocks,faces,ranges);
    }

    private static final class FloatBuilder {
        private float[] values=new float[128]; private int count;
        int size(){return count;}
        void add(float value){if(count==values.length)values=Arrays.copyOf(values,values.length*2);values[count++]=value;}
        float[] toArray(){return Arrays.copyOf(values,count);}
    }

    private static int appendSectionMesh(Frame frame,SkySectionGeometryCache.SectionKey key,
            SkySectionGeometryCache.Mesh<dev.yg.skyboxblock.SkySkin> mesh,Matrix4f clipFromCamera) {
        int acceptedBlocks=0;
        int originX=key.x()<<4,originY=key.y()<<4,originZ=key.z()<<4;
        double limit=(double)frame.renderDistance*frame.renderDistance;
        boolean acceptAll=mesh.ranges().size()>=4 && SkyGeometryMath.containsSection(originX,originY,originZ,frame.camera.x,frame.camera.y,frame.camera.z,limit,clipFromCamera);
        for(var range:mesh.ranges()) {
            if(!acceptAll) {
                int bx=BlockPos.getX(range.position()),by=BlockPos.getY(range.position()),bz=BlockPos.getZ(range.position());
                double dx=bx+.5-frame.camera.x,dy=by+.5-frame.camera.y,dz=bz+.5-frame.camera.z;
                if(dx*dx+dy*dy+dz*dz>=limit || SkyWindowCull.outsideSidePlanes(bx,by,bz,
                        frame.camera.x,frame.camera.y,frame.camera.z,clipFromCamera))continue;
            }
            if(!frame.seen.add(range.position()))continue;
            acceptedBlocks++;
            var skin=range.skin();float[] source=mesh.vertexDataReadOnly(skin);
            MaterialBatch batch=frame.materials.computeIfAbsent(skin,s->batchForSlot(frame.viewSlot,s));
            int length=range.end()-range.start();
            if(length==0)continue;
            frame.geometrySignature+=SkyGeometryMath.contribution(range.position(),skin.material(),length);
            if(skin.texture()==null && skin.shaderMode()==0)frame.usesVanillaCanvas=true;
            if(batch.count+length>batch.vertices.length)batch.vertices=Arrays.copyOf(batch.vertices,Math.max(batch.vertices.length*2,batch.count+length));
            if(frame.keepCombinedVertices && frame.floatCount+length>frame.vertices.length)
                frame.vertices=Arrays.copyOf(frame.vertices,Math.max(frame.vertices.length*2,frame.floatCount+length));
            int write=batch.count;
            batch.count=SkySectionVertexWriter.appendRelative(source,range.start(),range.end(),batch.vertices,write,
                    originX,originY,originZ,frame.camera.x,frame.camera.y,frame.camera.z);
            if(frame.keepCombinedVertices)System.arraycopy(batch.vertices,write,frame.vertices,frame.floatCount,length);
            frame.floatCount+=length;
        }
        frame.culledFaces+=mesh.blocks()*DIRECTIONS.length-mesh.faces();
        return acceptedBlocks;
    }

    private SkyWorldRenderer() {}
    public static void setShader(ShaderInstance instance) { shader=instance; }
    public static void setResolveShader(ShaderInstance instance) { resolveShader=instance; }
    public static Frame lastRoot() { return lastRoot; }
    static long currentTransaction() { return transaction; }
    public static Frame current() { return FRAMES.peek(); }
    static int viewDistanceInView() {
        Frame frame=current();
        if(frame==null)return SkyboxConfig.get().skyboxRenderDistance();
        return effectiveViewDistance(frame.renderDistance,frame.geometryReused || frame.sectionGeometryMode);
    }
    static int effectiveViewDistance(int distance,boolean cached) {return cached?0:distance;}
    static Frame activeGameFrame() { return GAME_VIEWS.isEmpty() ? current() : GAME_VIEWS.peek().frame; }

    /** Called by a try/finally WrapMethod: cancellation and cross-portal extra views cannot leak scopes. */
    public static void beginFrame() {
        boolean root=GAME_VIEWS.isEmpty();
        if (root) { FRAMES.clear(); lastRoot=null; transaction++; SkyF3Diagnostics.beginRootFrame(); SkyRenderPerf.beginFrame(); }
        else GAME_VIEWS.peek().children++;
        GAME_VIEWS.push(new GameView(root));
    }
    public static void endFrame(boolean completed) {
        if (GAME_VIEWS.isEmpty()) return;
        GameView game=GAME_VIEWS.peek();
        try {
            if (completed && game.root) {
                // A late fallback is only valid before any child view has reused the depth targets.
                if (game.children==0 && game.frame!=null && !game.frame.irisFinalHook) {
                    resolveView(game.frame);
                    if(ModCompat.irisActive()) drawSurfaceGuide(game.frame);
                }
                RenderRegression.verifyNeverSkyFrame(game.frame);
                RenderRegression.afterFrame();
                if(lastRoot!=null && lastRoot.diagnosticsEnabled) {
                    lastRoot.diagnosticsComplete=true;
                    lastRoot.diagnosticPortalSlot=game.portalSlot;
                    lastRoot.diagnosticShadowSlot=game.shadowSlot;
                }
            }
        } finally {
            while (FRAMES.size()>game.entryWorldDepth) FRAMES.pop();
            GAME_VIEWS.pop();
            if (game.root) {
                SkyRenderPerf.endFrame(completed);
                SkyF3Diagnostics.endRootFrame();
            }
        }
    }
    public static void beginView(LevelRenderer renderer,Camera camera,Matrix4f view,Matrix4f projection,float partial) {
        Frame frame=new Frame(renderer,camera,view,projection,partial);
        FRAMES.push(frame);
        if (!frame.shadow && !GAME_VIEWS.isEmpty()) GAME_VIEWS.peek().frame=frame;
        if (frame.root && !frame.shadow) lastRoot=frame;
        if (frame.diagnosticsEnabled) {
            GameView root=GAME_VIEWS.peekLast();
            if (root!=null) {
                if (frame.portal) root.portalSlot=frame.viewSlot;
                if (frame.shadow) root.shadowSlot=frame.viewSlot;
            }
        }
        BlockCollectionDiagnostics.beginView(frame);
        PortalViewCapture.beginView(frame);
    }
    public static void captureSkyEnvironment() {
        Frame frame=current();
        if (frame==null || frame.shadow) return;
        frame.nativeSkyFogCaptured=true;
        frame.nativeSkyFogStart=com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart();
        frame.nativeSkyFogEnd=com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
        frame.nativeSkyFogShape=com.mojang.blaze3d.systems.RenderSystem.getShaderFogShape().getIndex();
    }
    public static void endView() {
        Frame frame=current();
        // Native renderItemInHand clears the WORLD depth buffer. Repair DH composition while
        // full near terrain/translucent depth is still alive, then let the real hand draw over it.
        // Iris retains its own immediate final-pass hook and is deliberately unchanged here.
        if(frame!=null && frame.renderSkybox && frame.floatCount>0 && ModCompat.DISTANT_HORIZONS
                && !ModCompat.irisActive() && DistantSkyDepth.current(frame))
            resolveView(frame);
        if(frame!=null && !ModCompat.irisActive())drawSurfaceGuide(frame);
        if (!FRAMES.isEmpty()) FRAMES.pop();
    }
    public static void resolveIrisView() {
        Frame frame=activeGameFrame();
        if (frame==null || frame.shadow) return;
        frame.irisFinalHook=true;
        PortalViewCapture.preView(frame,"iris-final");
        resolveView(frame);
        PortalViewCapture.postView(frame,"iris-final");
        drawSurfaceGuide(frame);
    }
    private static void drawSurfaceGuide(Frame frame) {
        if(!frame.root || frame.viewSlot!=0 || frame.shadow || frame.portal || frame.mirrored
                || frame.level!=Minecraft.getInstance().level || !SurfaceGuideOverlay.prepare())return;
        try(SkyGlState ignored=new SkyGlState(0)) {
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            SurfaceGuideOverlay.draw(frame.projection,frame.view,frame.camera);
        }
    }
    /** Compatibility fallback; not used to paint root sky over already composed portals. */
    public static void resolveFinal() {
        if (GAME_VIEWS.isEmpty() || GAME_VIEWS.peek().children==0) resolveView(lastRoot);
    }

    /** Shared uniforms for the real world meshes, owned depth markers and explicit diagnostics. */
    static void geometryUniforms(ShaderInstance instance,Frame frame,int[] viewport,boolean display) {
        instance.getUniform("WorldProjection").set(frame.projection);
        instance.getUniform("WorldView").set(frame.view);
        instance.getUniform("SkyViewport").set((float)viewport[0],(float)viewport[1],(float)viewport[2],(float)viewport[3]);
        var panoramaRay=instance.getUniform("PanoramaRayInverse");
        if(panoramaRay!=null) panoramaRay.set(SkyRenderMath.panoramaRayInverse(
                display ? frame.projection : frame.skyProjection,frame.view,frame.panoramaRayInverse));
        var legacyPanorama=instance.getUniform("PanoramaLegacyRays");
        if(legacyPanorama!=null) legacyPanorama.set(Boolean.getBoolean("skyboxblock.regression")
                && Boolean.getBoolean("skyboxblock.regression.negativePanoramaRays") ? 1 : 0);
        instance.getUniform("RasterScale").set(display ? 1F : frame.rasterScale.x,display ? 1F : frame.rasterScale.y);
        instance.getUniform("RasterJitter").set(display ? 0F : frame.rasterJitter.x,display ? 0F : frame.rasterJitter.y);
        instance.getUniform("ClippingEnabled").set(frame.clipPlane==null ? 0 : 1);
        Vector4f plane=frame.clipPlane==null ? new Vector4f(0,0,0,1) : frame.clipPlane;
        instance.getUniform("ClipPlane").set(plane.x,plane.y,plane.z,plane.w);
        var normalSign=instance.getUniform("NormalSign");
        if (normalSign!=null) normalSign.set(frame.mirrored ? -1F : 1F);
        GL11.glFrontFace(frame.mirrored ? GL11.GL_CW : GL11.GL_CCW);
        GL11.glEnable(GL30.GL_CLIP_DISTANCE0);
    }
    /** Temporal edge mask shares production batch VBOs on cacheable root views. */
    static void drawDiagnosticFaces(Frame frame,ShaderInstance instance) {
        if(frame.geometryCacheable && !frame.materials.isEmpty()) {
            for(MaterialBatch batch:frame.materials.values())drawSkyMaterialBatch(frame,instance,batch);
        } else if(frame.vertices!=null && frame.floatCount>0) {
            MESH.drawSkyFaces(instance,frame.vertices,frame.floatCount,frame);
        }
    }
    static boolean needsDarkSkyMeter(Frame frame) {
        if (frame==null) return false;
        for (var skin:frame.materials.keySet()) if (skin.darkSky()) return true;
        return false;
    }
    static void drawSkyMaterialBatch(Frame frame,ShaderInstance shader,MaterialBatch batch) {
        if(frame.geometryCacheable)MESH.drawSkyBatch(shader,batch,frame);
        else MESH.drawSkyFaces(shader,batch.vertices,batch.count,frame);
    }

    /** All color-producing passes use identical style batches; depth-only diagnostics stay combined. */
    static void drawMaterialFaces(Frame frame,ShaderInstance instance,int vanillaTexture) {
        drawMaterialFaces(frame,instance,vanillaTexture,true);
    }
    /**
     * @param compositeMega also composite the route-A megastructure layer over the faces just drawn.
     *     Colour-masked (diagnostic-only) passes must pass {@code false}.
     */
    static void drawMaterialFaces(Frame frame,ShaderInstance instance,int vanillaTexture,boolean compositeMega) {
        for(var entry:frame.materials.entrySet()) {
            dev.yg.skyboxblock.SkySkin skin=entry.getKey();
            instance.getUniform("SkyStyle").set(skin.shaderMode());
            var material=instance.getUniform("SkyMaterial");
            if(material!=null) material.set(Boolean.getBoolean("skyboxblock.regression")
                    && Boolean.getBoolean("skyboxblock.regression.negativeMaterialOwnership") ? -1 : skin.material());
            int texture=vanillaTexture;
            // Built-in panoramas and custom styles both carry a texture; the lookup path is identical,
            // which is why a custom style needs no shader change at all.
            if(skin.texture()!=null) {
                texture=net.minecraft.client.Minecraft.getInstance().getTextureManager()
                        .getTexture(skin.texture()).getId();
                SkyGlState.active(org.lwjgl.opengl.GL13.GL_TEXTURE0);
                SkyGlState.bindTexture(texture);
                // Periodic longitude, clamped poles; no per-face UVs or implicit mip selection at atan's wrap.
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL11.GL_REPEAT);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            }
            instance.setSampler("Sampler0",texture);
            MaterialBatch batch=entry.getValue();
            drawSkyMaterialBatch(frame,instance,batch);
        }
        if(compositeMega) drawMegaLayer(frame,instance);
    }
    /**
     * Route A: composite the private megastructure layer over the sky surfaces that were just drawn.
     *
     * <p>The surface geometry is re-drawn with the screen-space style (0) and the overlay layer as its
     * texture, so the surface itself becomes the mask: only pixels where a sky surface is visible get the
     * structure, and terrain rendered in front of that surface still wins because the identical geometry
     * is depth-tested with LEQUAL against the depth that surface just wrote. Depth writes stay off, so the
     * world depth buffer is untouched.
     *
     * <p>This is what makes the overlay independent of the block style: a panorama surface computes its own
     * colour without ever sampling the private sky canvas, but it contributes the same screen coverage here.
     */
    static void drawMegaLayer(Frame frame,ShaderInstance instance) {
        int layer=SkyMegastructure.layerTexture();
        if(frame==null || instance==null || layer<=0 || frame.materials.isEmpty()) return;
        try(SkyGlState state=new SkyGlState(1)) {
            state.clearSamplers();
            SkyGlState.opaqueState();
            com.mojang.blaze3d.systems.RenderSystem.depthMask(false);
            GL11.glDepthMask(false);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            GL11.glEnable(GL11.GL_BLEND);
            // Premultiplied "over": the layer stores colour already multiplied by its own coverage.
            com.mojang.blaze3d.platform.GlStateManager._blendFuncSeparate(GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA);
            org.lwjgl.opengl.GL14.glBlendFuncSeparate(GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA);
            instance.getUniform("SkyStyle").set(0);
            var material=instance.getUniform("SkyMaterial");
            if(material!=null) material.set(0);
            var distant=instance.getUniform("DistantDepthEnabled");
            if(distant!=null) distant.set(0);
            var packMode=instance.getUniform("PackMode");
            if(packMode!=null) packMode.set(0);
            instance.setSampler("Sampler0",layer);
            int vertices=0;
            for(var entry:frame.materials.entrySet()) {
                MaterialBatch megaBatch=entry.getValue();
                // SkyMesh.draw() clears the shader's samplers after every draw, so re-bind per batch.
                instance.setSampler("Sampler0",layer);
                MESH.drawSkyFaces(instance,megaBatch.vertices,megaBatch.count,frame);
                vertices+=megaBatch.count/3;
            }
            if(megaCompositeLogs<3) {
                megaCompositeLogs++;
                SkyboxBlockMod.LOGGER.info("[skyboxblock] mega composite batches={} vertices={} layer={} err={}",
                        frame.materials.size(),vertices,layer,GL11.glGetError());
            }
        }
    }
    static void drawCoverageFaces(Frame frame,ShaderInstance instance) {
        for(var entry:frame.materials.entrySet()) {
            instance.getUniform("SkyMaterial").set(entry.getKey().material());
            MaterialBatch batch=entry.getValue();
            drawSkyMaterialBatch(frame,instance,batch);
        }
    }
    private static void collectCachedSections(Frame frame) {
        double limit=(double)frame.renderDistance*frame.renderDistance;
        var sections=SkyBlockEntity.loadedSectionsNear(frame.level,frame.camera.x,frame.camera.z,frame.renderDistance);
        var clipFromCamera=new Matrix4f(frame.projection).mul(frame.view);
        frame.supplementDistanceCandidates=sections.size();
        frame.supplementFrustumRejected=0;frame.supplementFrustumAccepted=0;
        for(var key:sections) {
            if(frame.sectionSeen.contains(key))continue;
            double distanceX=Math.max(0,Math.max((key.x()<<4)-frame.camera.x,frame.camera.x-((key.x()<<4)+16)));
            double distanceY=Math.max(0,Math.max((key.y()<<4)-frame.camera.y,frame.camera.y-((key.y()<<4)+16)));
            double distanceZ=Math.max(0,Math.max((key.z()<<4)-frame.camera.z,frame.camera.z-((key.z()<<4)+16)));
            if(distanceX*distanceX+distanceY*distanceY+distanceZ*distanceZ>=limit)continue;
            int minX=key.x()<<4,minY=key.y()<<4,minZ=key.z()<<4;
            if(SkyWindowCull.outsideSidePlanesAabb(minX,minY,minZ,minX+16,minY+16,minZ+16,
                    frame.camera.x,frame.camera.y,frame.camera.z,clipFromCamera)) {frame.supplementFrustumRejected++;continue;}
            frame.supplementFrustumAccepted++;
            var mesh=SECTION_GEOMETRY_CACHE.get(frame.level,key);
            if(mesh==null) {
                mesh=buildSectionMesh(frame,key); SECTION_GEOMETRY_CACHE.put(frame.level,key,mesh);
                frame.sectionCacheRebuilds++;
            } else frame.sectionCacheHits++;
            int acceptedBlocks=appendSectionMesh(frame,key,mesh,clipFromCamera);
            frame.normalCollected+=acceptedBlocks;
            frame.sectionSeen.add(key);
        }
        frame.supplementColumnsVisited=0;frame.supplementChunksVisited=sections.size();
        frame.supplementEntriesVisited=sections.size(); // these are section keys, not entity visits
        SkyRenderPerf.supplement(frame.root,new dev.yg.skyboxblock.SkyBlockSpatialIndex.VisitStats(
                0,sections.size(),sections.size(),0),sections.size(),frame.supplementFrustumRejected,frame.supplementFrustumAccepted);
    }

    /** Loaded sky windows missed by renderer lists; query only occupied chunk buckets near this view. */
    private static void collectSkippedSkyBlocks(Frame frame) {
        if(frame.sectionGeometryMode) { collectCachedSections(frame); return; }
        int distance=frame.renderDistance;
        double limit=(double)distance*distance;
        boolean allowSideCull = !frame.portal && !frame.mirrored && !ModCompat.irisActive();
        org.joml.Matrix4f clipFromCamera = allowSideCull
                ? new org.joml.Matrix4f(frame.projection).mul(frame.view) : null;
        frame.supplementDistanceCandidates=0;
        frame.supplementFrustumRejected=0;
        frame.supplementFrustumAccepted=0;
        var visit = SkyBlockEntity.loadedVisitNear(frame.level,frame.camera.x,frame.camera.z,distance,block -> {
            var pos=block.getBlockPos();
            if(frame.seen.contains(pos.asLong())) return;
            double x=pos.getX()+.5-frame.camera.x;
            double y=pos.getY()+.5-frame.camera.y;
            double z=pos.getZ()+.5-frame.camera.z;
            if(x*x+y*y+z*z>=limit) return;
            frame.supplementDistanceCandidates++;
            if (SkyWindowCull.outsideSidePlanes(pos.getX(),pos.getY(),pos.getZ(),
                    frame.camera.x,frame.camera.y,frame.camera.z,clipFromCamera)) {
                frame.supplementFrustumRejected++;
                return;
            }
            frame.supplementFrustumAccepted++;
            collect(block,true);
        });
        SkyRenderPerf.supplement(frame.root,visit,frame.supplementDistanceCandidates,
                frame.supplementFrustumRejected,frame.supplementFrustumAccepted);
        frame.supplementColumnsVisited=visit.occupiedColumnsVisited();
        frame.supplementChunksVisited=visit.occupiedChunksVisited();
        frame.supplementEntriesVisited=visit.indexedEntriesVisited();
    }
    public static void collect(SkyBlockEntity block) { collect(block,false); }
    private static void collect(SkyBlockEntity block,boolean recovered) {
        Frame frame=current();
        if(frame!=null && (frame.geometryReused || frame.sectionGeometryMode))return;
        BlockCollectionDiagnostics.collect(frame,block);
        if (frame==null || !frame.renderSkybox || frame.shadow || frame.drawn || frame.level==null || block.getLevel()!=frame.level) return;
        var pos=block.getBlockPos();
         var state=block.getBlockState();
        if (!LEGACY_ENTITY_VALIDITY) {
            if (block.isRemoved()) return;
            long chunkKey=ChunkPos.asLong(pos.getX()>>4,pos.getZ()>>4);
             if(frame.cachedChunkKey!=chunkKey) {
                 frame.cachedChunkKey=chunkKey;
                 frame.cachedChunk=frame.level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
             }
             LevelChunk chunk=frame.cachedChunk;
            // Cached third-party render lists can still contain a removed/replaced instance.
            // Ownership must be validated before the old instance can occupy this view's seen set.
            var currentState=chunk==null ? null : chunk.getBlockState(pos);
             if (chunk==null || !(currentState.getBlock() instanceof SkyBlock)
                    || currentState!=state
                    || chunk.getBlockEntities().get(pos)!=block) return;
        }
        long key=pos.asLong();
        if (!frame.seen.add(key)) return;
        if (!(state.getBlock() instanceof SkyBlock skyBlock)) return;
        if(frame.diagnosticsEnabled) {
            if(recovered) frame.recoveredCollected++;
            else frame.normalCollected++;
        }
        dev.yg.skyboxblock.SkySkin skin=skyBlock.skin();
        int before=frame.floatCount, faceMask=0;
        for (Direction direction:DIRECTIONS) if (block.shouldRenderFace(direction)) {
            faceMask |= 1 << direction.ordinal();
            frame.face(skin,pos.getX(),pos.getY(),pos.getZ(),FACES[direction.ordinal()]);
        }
        if(faceMask!=0)frame.geometrySignature+=SkyGeometryMath.contribution(key,skin.material(),faceMask);
        if(frame.diagnosticsEnabled) frame.culledFaces+=DIRECTIONS.length-(frame.floatCount-before)/18;
    }
    public static void drawOpaque() {
        Frame frame=current();
        if (frame==null || frame.drawn || frame.shadow || frame.level==null) return;
        frame.surfaces=frame.surfaceSnapshot();
        validateReusedGeometry(frame);
        if(frame.sectionGeometryMode && !frame.geometryReused) frame.geometryEpoch=SkyBlockEntity.geometryEpoch();
        if (frame.renderSkybox && !frame.geometryReused) {
            try (var timing=SkyRenderPerf.cpuSpan(SkyRenderPerf.Stage.SUPPLEMENT,frame.root)) {
                collectSkippedSkyBlocks(frame);
                int legacyFloats=frame.floatCount;
                var surfaces=frame.surfaces;
                frame.geometrySignature+=SurfaceRenderBridge.collect(surfaces,frame.camera.x,frame.camera.y,frame.camera.z,
                        frame.renderDistance,frame::appendSurface);
                if(frame.floatCount>legacyFloats && frame.materials.size()>1) {
                    // Stable coplanar material order; untouched for scenes containing only legacy blocks.
                    var ordered=new java.util.ArrayList<>(frame.materials.entrySet());
                    ordered.sort(java.util.Map.Entry.comparingByKey(java.util.Comparator.comparing(dev.yg.skyboxblock.SkySkin::id)));
                    frame.materials.clear();
                    for(var entry:ordered)frame.materials.put(entry.getKey(),entry.getValue());
                }
            }
        }
        cacheGeometry(frame);
        frame.drawn=true;
        if(frame.root && frame.floatCount==0) SkyTemporalEdgeMask.idle();
        BlockCollectionDiagnostics.opaque(frame);
        SkyRenderPerf.view(frame.root,frame.renderSkybox,frame.floatCount/18);
        try (var timing=SkyRenderPerf.span(SkyRenderPerf.Stage.OPAQUE,frame.root)) {
            drawOpaquePass(frame);
        }
    }

    private static void noteDrawSkip(Frame frame,String reason) {
        if(frame.diagnosticsEnabled) frame.diagnosticDrawReason=reason;
    }

    private static void drawOpaquePass(Frame frame) {
        boolean diagnosticCapture=CAPTURE_PATH || RenderRegression.needsOpaqueCapture();
        // Empty/hidden views don't need a target, GL state, or Iris raster uniforms, except for explicit captures.
        if ((!frame.renderSkybox || (!LEGACY_RENDER_PATH && (frame.floatCount==0 || shader==null)))
                && !diagnosticCapture) {
            if(frame.renderSkybox && frame.floatCount>0 && shader==null) noteDrawSkip(frame,"opaque shader missing");
            return;
        }
        ModCompat.copyWorldMatrices(frame.projection,frame.view);
        frame.clipPlane=ModCompat.portalClipPlane(frame.camera);
        if (frame.root) RenderRegression.beforePrivatePass();
        boolean nativeView=!ModCompat.irisActive();
        // bindOpaqueTarget is a no-op in the native renderer, which already owns the main target.
        try (SkyGlState originalTarget=LEGACY_RENDER_PATH || !nativeView ? new SkyGlState(6) : null) {
            if ((LEGACY_RENDER_PATH || !nativeView) && !ModCompat.bindOpaqueTarget()) {
                noteDrawSkip(frame,"opaque target unavailable");
                return;
            }
            try (SkyGlState state=new SkyGlState(6)) {
                frame.framebuffer=state.drawFramebuffer; frame.colorAttachment=state.firstDrawBuffer();
                System.arraycopy(state.viewport,0,frame.targetViewport,0,4);
                System.arraycopy(state.viewport,0,frame.viewport,0,4);
                ModCompat.applyRasterSettings(frame,state.viewport[2],state.viewport[3]);
                RenderRegression.prepareCapture(frame);
                GL11.glGetDoublev(GL11.GL_DEPTH_RANGE,frame.depthRange);
                if (nativeView) PortalViewCapture.preView(frame,"opaque");
                if (!frame.renderSkybox || frame.floatCount==0 || shader==null) {
                    if(frame.renderSkybox && frame.floatCount>0 && shader==null) noteDrawSkip(frame,"opaque shader missing");
                    RenderRegression.worldNoGeometry(frame);
                    if (nativeView) PortalViewCapture.postView(frame,"opaque");
                    return;
                }
                int skyTexture;
                if (LEGACY_RENDER_PATH || frame.usesVanillaCanvas || !nativeView || ModCompat.DISTANT_HORIZONS
                        || CAPTURE_PATH || RenderRegression.needsCanvasCapture() || SkyMegastructure.applies(frame)) {
                    try (var timing=SkyRenderPerf.span(SkyRenderPerf.Stage.WORLD_CANVAS,frame.root)) {
                        skyTexture=VanillaSkyScene.render(frame,frame.viewport[2],frame.viewport[3]);
                    }
                    if (skyTexture<0) {
                        noteDrawSkip(frame,"sky canvas unavailable");
                        return;
                    }
                    frame.ownSkyColorTexture=skyTexture;
                } else {
                    // Opaque native view with only flat/panorama styles: no fragment samples the vanilla canvas.
                    // Keep unused sampler slots bound to a complete texture for driver compatibility.
                    skyTexture=VanillaSkyScene.fallbackTexture();
                }
                RenderRegression.beforeWorldDraw(frame);
                int nativeLayer=0;
                if(nativeView && resolveShader!=null && SkySurfaceLayer.available(frame)) {
                    copyFinalDepth(frame); // Pre-sky WORLD depth only; no world color capture.
                    resolveShader.getUniform("DistantDepthEnabled").set(0);
                    resolveShader.setSampler("DistantDepth",depthTexture);
                    if(ModCompat.DISTANT_HORIZONS) DistantSkyDepth.configure(resolveShader,frame);
                    resolveShader.getUniform("CoverageEnabled").set(0);
                    resolveShader.setSampler("SkyCoverage",depthTexture);
                    resolveShader.setSampler("WorldDepth",depthTexture);
                    resolveShader.getUniform("ForegroundEdgeGuard").set(0);
                    resolveShader.getUniform("ForegroundHistoryEnabled").set(0);
                    resolveShader.setSampler("ForegroundHistory",depthTexture);
                    resolveShader.getUniform("DepthUvTransform").set(1F,1F,0F,0F);
                    nativeLayer=SkySurfaceLayer.render(frame,resolveShader,skyTexture,frame.viewport);
                }
                SkyGlState.opaqueState(); state.restoreClipTests(); state.clearSamplers();
                // The bridge routes extra MRT outputs only after exact pack/owner/texture validation.
                ItrpSkyBridge.configureOpaque(frame,shader,state.colorBuffers());
                frame.genericPackLateOverlay=ModCompat.irisActive() && !frame.itrpMaterialWrites;
                shader.setSampler("Sampler0",skyTexture);
                shader.getUniform("DistantDepthEnabled").set(0);
                shader.setSampler("DistantDepth",skyTexture);
                shader.getUniform("TextureExtent").set((float)frame.targetViewport[2],(float)frame.targetViewport[3]);
                frame.distantOpaqueReady=ModCompat.DISTANT_HORIZONS && DistantSkyDepth.configure(shader,frame);
                geometryUniforms(shader,frame,frame.viewport,false);
                if(nativeLayer>0) {
                    com.mojang.blaze3d.systems.RenderSystem.colorMask(false,false,false,false);
                    GL11.glColorMask(false,false,false,false);
                }
                // Route A overlay is skipped while the material pass itself is colour-masked.
                RenderSystem.depthMask(!frame.genericPackLateOverlay);GL11.glDepthMask(!frame.genericPackLateOverlay);
                drawMaterialFaces(frame,shader,skyTexture,nativeLayer==0);
                if(frame.diagnosticsEnabled) frame.opaqueRendered=true;
                if(nativeLayer>0) {
                    com.mojang.blaze3d.systems.RenderSystem.colorMask(true,true,true,true);
                    GL11.glColorMask(true,true,true,true);
                    SkySurfaceLayer.composite(nativeLayer,frame.viewport);
                }
                frame.ownSkyCoverageTexture=SkyCoverage.record(frame,frame.genericPackLateOverlay);
                RenderRegression.afterWorldDraw(frame);
                if (nativeView) PortalViewCapture.postView(frame,"opaque");
            }
        } finally { if (frame.root) RenderRegression.afterPrivatePass(); }
        if (SkyboxConfig.get().debug() && debugFrames++%300==0)
            SkyboxBlockMod.LOGGER.info("[skyboxblock] opaque sky: blocks={} vertices={} fbo={} portal={} view={} slot={} supplement(columns/chunks/entries/distance/frustum-out/in)={}/{}/{}/{}/{}/{}",
                    frame.blocks(),frame.vertices(),frame.framebuffer,frame.portal,frame.viewId,frame.viewSlot,
                    frame.supplementColumnsVisited,frame.supplementChunksVisited,frame.supplementEntriesVisited,
                    frame.supplementDistanceCandidates,frame.supplementFrustumRejected,frame.supplementFrustumAccepted);
    }
    /** Consume this view's depth immediately after its real Iris final pass, before IP snapshots/reuses it. */
    private static void resolveView(Frame frame) {
        if (frame==null || !frame.renderSkybox || !frame.drawn || frame.floatCount==0
                || frame.shadow || frame.finalResolved) return;
        if(resolveShader==null) {
            if(frame.opaqueRendered && (frame.irisFinalHook || frame.distantOpaqueReady))
                noteDrawSkip(frame,"final shader missing");
            return;
        }
        boolean iris=ModCompat.irisActive();
        if (!iris && !(ModCompat.DISTANT_HORIZONS && DistantSkyDepth.current(frame))) return;
        try (var timing=SkyRenderPerf.span(SkyRenderPerf.Stage.RESOLVE,frame.root);
             SkyGlState original=new SkyGlState(6)) {
            copyFinalDepth(frame);
            resolveShader.getUniform("DistantDepthEnabled").set(0);
            resolveShader.getUniform("ForegroundEdgeGuard").set(iris && (frame.rasterScale.x<.99999F || frame.rasterScale.y<.99999F
                    || frame.rasterJitter.lengthSquared()>0F) ? 1 : 0);
            resolveShader.setSampler("DistantDepth",depthTexture);
            boolean distantReady=ModCompat.DISTANT_HORIZONS && DistantSkyDepth.configure(resolveShader,frame);
            if(!iris && !distantReady) {
                noteDrawSkip(frame,"DH depth unavailable");
                return;
            }
            net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            try (SkyGlState target=new SkyGlState(6)) {
                int[] viewport=target.viewport;
                // Native DH already has a full-resolution private canvas from this same view.
                // Reuse it rather than drawing the sky/clouds twice just to repair DH composition.
                int skyTexture;
                if (!iris && frame.ownSkyColorTexture>0 && frame.rasterScale.x==1F && frame.rasterScale.y==1F
                        && frame.viewport[2]==viewport[2] && frame.viewport[3]==viewport[3]) {
                    skyTexture=frame.ownSkyColorTexture;
                } else {
                    try (var canvasTiming=SkyRenderPerf.span(SkyRenderPerf.Stage.DISPLAY_CANVAS,frame.root)) {
                        skyTexture=VanillaSkyScene.renderDisplay(frame,viewport[2],viewport[3]);
                    }
                }
                if (skyTexture<0) {
                    noteDrawSkip(frame,"final sky canvas unavailable");
                    return;
                }
                boolean temporal=iris && frame.root && !frame.portal && !frame.genericPackLateOverlay
                        && (frame.rasterScale.x<.99999F || frame.rasterScale.y<.99999F || frame.rasterJitter.lengthSquared()>0F);
                int edgeHistory=temporal ? SkyTemporalEdgeMask.update(frame,viewport,depthTexture,depthWidth,depthHeight) : 0;
                resolveShader.getUniform("ForegroundHistoryEnabled").set(edgeHistory>0 ? 1 : 0);
                resolveShader.setSampler("ForegroundHistory",edgeHistory>0 ? edgeHistory : depthTexture);
                if (frame.root) RenderRegression.beforeFinalResolve();
                SkyGlState.opaqueState(); target.restoreClipTests(); target.clearSamplers();
                com.mojang.blaze3d.systems.RenderSystem.disableDepthTest(); GL11.glDisable(GL11.GL_DEPTH_TEST);
                com.mojang.blaze3d.systems.RenderSystem.depthMask(false); GL11.glDepthMask(false);
                if (target.drawFramebuffer==0) GL11.glDrawBuffer(target.firstDrawBuffer());
                else GL20.glDrawBuffers(new int[]{target.firstDrawBuffer()});
                resolveShader.setSampler("Sampler0",skyTexture);
                resolveShader.setSampler("WorldDepth",depthTexture);
                resolveShader.setSampler("SkyCoverage",frame.ownSkyCoverageTexture==0 ? depthTexture : frame.ownSkyCoverageTexture);
                resolveShader.getUniform("CoverageEnabled").set(frame.ownSkyCoverageTexture==0 ? 0 : 1);
                resolveShader.getUniform("IndependentCoverageDepth").set(frame.genericPackLateOverlay?1:0);
                 geometryUniforms(resolveShader,frame,viewport,true);
                resolveShader.getUniform("DepthUvTransform").set(frame.rasterScale.x,frame.rasterScale.y,
                        (float)(frame.viewport[0]-frame.targetViewport[0])/depthWidth+frame.rasterJitter.x*.5F,
                        (float)(frame.viewport[1]-frame.targetViewport[1])/depthHeight+frame.rasterJitter.y*.5F);
                boolean preserveNativeFringe=!iris && frame.surfaceLayerUsed;
                int surface=(frame.itrpMaterialWrites || !iris) && SkySurfaceLayer.available(frame)
                        ? SkySurfaceLayer.render(frame,resolveShader,skyTexture,viewport) : 0;
                if(surface>0 && preserveNativeFringe) {
                    int background=SkySurfaceLayer.nativeBackgroundColor(frame,surface,viewport);
                    if(background>0) SkySurfaceLayer.composite(surface,viewport,true,frame.distantDepthTexture,background);
                    else drawMaterialFaces(frame,resolveShader,skyTexture); // Unverified native renderer: original center ownership, not a stale fringe.
                } else if(surface>0) SkySurfaceLayer.composite(surface,viewport);
                else drawMaterialFaces(frame,resolveShader,skyTexture);
                frame.finalResolved=true; frame.finalResolveCount++;
                if (SeamScan.isActive()) SeamScan.inspect(frame,skyTexture,depthTexture,depthWidth,depthHeight);
            }
        }
    }
    private static void copyFinalDepth(Frame frame) {
        int width=frame.targetViewport[2],height=frame.targetViewport[3];
        SkyGlState.active(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        if (depthTexture==0 || depthWidth!=width || depthHeight!=height) {
            if (depthTexture!=0) GL11.glDeleteTextures(depthTexture);
            depthTexture=GL11.glGenTextures(); depthWidth=width; depthHeight=height;
            SkyGlState.bindTexture(depthTexture);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL30.GL_DEPTH_COMPONENT32F,width,height,0,
                    GL11.GL_DEPTH_COMPONENT,GL11.GL_FLOAT,(java.nio.ByteBuffer)null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL14.GL_TEXTURE_COMPARE_MODE,GL11.GL_NONE);
        } else SkyGlState.bindTexture(depthTexture);
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,frame.framebuffer);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,frame.targetViewport[0],frame.targetViewport[1],width,height);
        SkyRenderPerf.copies(frame.root,(long)width*height);
    }
    public static void release() {
        try (SkyGlState ignored=new SkyGlState(6)) {
            if (depthTexture!=0) GL11.glDeleteTextures(depthTexture);
            depthTexture=depthWidth=depthHeight=0;
            MESH.close(); SurfaceGuideOverlay.close(); SkyCoverage.release(); SkyExposureMeter.release(); ItrpSkyBridge.release(); PortalViewCapture.release();
            VanillaSkyScene.release(); SkyVanillaClouds.release(); SkyTemporalEdgeMask.release(); SkySurfaceLayer.release();
        }
        FRAMES.clear(); GAME_VIEWS.clear(); lastRoot=null; ROOT_GEOMETRY_CACHE=null;
        SEEN_POOL.clear();BATCH_POOL.clear();SurfaceRenderBridge.clear();
        if(ModCompat.DISTANT_HORIZONS) DistantSkyDepth.clear();
    }
    public static final float[][] FACES=new float[6][];
    static {
        FACES[Direction.SOUTH.ordinal()]=new float[]{0,0,1, 1,0,1, 1,1,1, 0,1,1};
        FACES[Direction.NORTH.ordinal()]=new float[]{1,0,0, 0,0,0, 0,1,0, 1,1,0};
        FACES[Direction.EAST.ordinal()]=new float[]{1,0,1, 1,0,0, 1,1,0, 1,1,1};
        FACES[Direction.WEST.ordinal()]=new float[]{0,0,0, 0,0,1, 0,1,1, 0,1,0};
        FACES[Direction.UP.ordinal()]=new float[]{0,1,1, 1,1,1, 1,1,0, 0,1,0};
        FACES[Direction.DOWN.ordinal()]=new float[]{0,0,0, 1,0,0, 1,0,1, 0,0,1};
    }
}
