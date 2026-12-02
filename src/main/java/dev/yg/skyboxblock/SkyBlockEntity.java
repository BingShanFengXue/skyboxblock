package dev.yg.skyboxblock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.atomic.AtomicLong;

/** No sky style or per-frame cached visibility survives block/neighbor changes. */
public final class SkyBlockEntity extends BlockEntity {
    private static final SkyBlockSpatialIndex<SkyBlockEntity> LOADED = new SkyBlockSpatialIndex<>();
    private static final SkyBlockSectionIndex LOADED_SECTIONS = new SkyBlockSectionIndex();
    private static final AtomicLong GEOMETRY_EPOCH = new AtomicLong();
    private static final Direction[] FACE_DIRECTIONS = {
            Direction.SOUTH,Direction.NORTH,Direction.EAST,Direction.WEST,Direction.UP,Direction.DOWN
    };
    private static final int ALL_FACES=(1<<Direction.values().length)-1;
    private transient SkyBlockSpatialIndex.Handle<SkyBlockEntity> loadedHandle;
    private transient SkyBlockSectionIndex.Handle<SkyBlockEntity> sectionHandle;
    private volatile long cachedFaceEpoch=Long.MIN_VALUE;
    private int cachedFaceMask=ALL_FACES;

    /** Query only occupied chunk buckets within this view's horizontal render-distance square. */
    public static SkyBlockSpatialIndex.Query<SkyBlockEntity> loadedNear(
            net.minecraft.world.level.Level level, double cameraX, double cameraZ, int distance) {
        return LOADED.query(level, cameraX, cameraZ, distance);
    }
    public static java.util.List<SkyBlockEntity> loadedSectionMembers(
            net.minecraft.world.level.Level level,dev.yg.skyboxblock.client.SkySectionGeometryCache.SectionKey key) {
        return LOADED_SECTIONS.members(level,key);
    }
    public static java.util.Set<dev.yg.skyboxblock.client.SkySectionGeometryCache.SectionKey> loadedSectionsNear(
            net.minecraft.world.level.Level level,double cameraX,double cameraZ,int distance) {
        return LOADED_SECTIONS.near(level,cameraX,cameraZ,distance);
    }
    /**
     * Stream loaded entities while the index is locked; the visitor must not mutate this index.
     * Render collectors only inspect block/world state and append to the current view; index membership
     * changes exclusively in the block-entity lifecycle hooks above.
     */
    public static SkyBlockSpatialIndex.VisitStats loadedVisitNear(
            net.minecraft.world.level.Level level, double cameraX, double cameraZ, int distance,
            java.util.function.Consumer<? super SkyBlockEntity> visitor) {
        return LOADED.visitNear(level, cameraX, cameraZ, distance, visitor);
    }
    public SkyBlockEntity(BlockPos pos, BlockState state) { super(SkyboxBlockMod.SKY_BLOCK_ENTITY, pos, state); }
    @Override public void setLevel(net.minecraft.world.level.Level level) {
        var previous=this.level;
        if(previous!=null && previous.isClientSide())invalidateGeometry(previous,worldPosition);
        removeFromLoadedIndex();
        removeFromSectionIndex();
        super.setLevel(level);
        if(level!=null && level.isClientSide())invalidateGeometry(level,worldPosition); else invalidateGeometry();
        if (level != null && level.isClientSide() && !isRemoved()) {
            loadedHandle = LOADED.add(level, worldPosition.getX(), worldPosition.getZ(), this);
            sectionHandle = LOADED_SECTIONS.add(level,worldPosition.getX(),worldPosition.getY(),worldPosition.getZ(),this);
        }
    }
    private void removeFromSectionIndex() {
        if(sectionHandle!=null) { LOADED_SECTIONS.remove(sectionHandle); sectionHandle=null; }
    }
    private void removeFromLoadedIndex() {
        if (loadedHandle != null) {
            LOADED.remove(loadedHandle);
            loadedHandle = null;
        }
    }
    @Override public void setRemoved() {
        removeFromLoadedIndex();
        removeFromSectionIndex();
        if(level!=null && level.isClientSide())invalidateGeometry(level,worldPosition); else invalidateGeometry();
        super.setRemoved();
    }
    @Override public void setBlockState(BlockState state) {
        super.setBlockState(state);
        if(level!=null && level.isClientSide())invalidateGeometry(level,worldPosition); else invalidateGeometry();
    }
    public static void invalidateGeometry() { GEOMETRY_EPOCH.incrementAndGet(); }
    public static void invalidateGeometry(net.minecraft.world.level.Level level,BlockPos pos) {
        GEOMETRY_EPOCH.incrementAndGet();
        dev.yg.skyboxblock.client.SkySectionCacheAccess.invalidateBlock(level,pos.getX(),pos.getY(),pos.getZ());
    }
    public static long geometryEpoch() { return GEOMETRY_EPOCH.get(); }

    /** Any two sky-window blocks share an unobservable internal interface, independent of skin. */
    static boolean cullsSharedSkyBlockFace(BlockState own,BlockState adjacent) {
        return cullsSharedSkyBlockFace(own.getBlock() instanceof SkyBlock,adjacent.getBlock() instanceof SkyBlock);
    }
    static boolean cullsSharedSkyBlockFace(boolean ownSkyBlock,boolean adjacentSkyBlock) {
        return ownSkyBlock && adjacentSkyBlock;
    }

    /** Read adjacent states once per geometry epoch; vanilla shape-occlusion semantics stay intact. */
    public int visibleFaceMask() {
        net.minecraft.world.level.Level current=level;
        if(current==null)return ALL_FACES;
        long epoch=GEOMETRY_EPOCH.get();
        if(cachedFaceEpoch!=epoch) {
            BlockState own=getBlockState();
            BlockPos.MutableBlockPos neighbor=new BlockPos.MutableBlockPos();
            int mask=0;
            for(Direction direction:FACE_DIRECTIONS) {
                neighbor.setWithOffset(worldPosition,direction);
                BlockState adjacent=current.getBlockState(neighbor);
                if(!cullsSharedSkyBlockFace(own,adjacent)
                        && Block.shouldRenderFace(own,current,worldPosition,direction,neighbor)) mask|=1<<direction.ordinal();
            }
            cachedFaceMask=mask;
            cachedFaceEpoch=epoch;
        }
        return cachedFaceMask;
    }

    public boolean shouldRenderFace(Direction direction) {
        return (visibleFaceMask() & (1<<direction.ordinal()))!=0;
    }
}
