package dev.yg.skyboxblock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;

/** Loaded client sky windows with epoch-invalidated face visibility. */
public final class SkyBlockEntity extends BlockEntity {
    private static final SkyBlockSpatialIndex<SkyBlockEntity> LOADED = new SkyBlockSpatialIndex<>();
    private static final AtomicLong FACE_VISIBILITY_EPOCH = new AtomicLong();
    private static final Direction[] FACE_DIRECTIONS = {
            Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST,Direction.UP,Direction.DOWN
    };
    private static final int ALL_FACE_MASK = (1 << FACE_DIRECTIONS.length) - 1;
    private transient SkyBlockSpatialIndex.Handle<SkyBlockEntity> loadedHandle;
    private volatile long cachedFaceEpoch=Long.MIN_VALUE;
    private int cachedFaceMask=ALL_FACE_MASK;

    /** Query only occupied chunk buckets within this view's horizontal render-distance square. */
    public static SkyBlockSpatialIndex.Query<SkyBlockEntity> loadedNear(
            net.minecraft.world.level.Level level, double cameraX, double cameraZ, int distance) {
        return LOADED.query(level, cameraX, cameraZ, distance);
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
        net.minecraft.world.level.Level previous=this.level;
        removeFromLoadedIndex();
        if(previous!=null && previous.isClientSide()) {
            dev.yg.skyboxblock.client.SkySectionGeometryCache.unregisterEntity(previous,this);
            invalidateSection(previous);
        }
        super.setLevel(level);
        invalidateFaceVisibility();
        if (level != null && level.isClientSide() && !isRemoved()) {
            invalidateSection(level);
            dev.yg.skyboxblock.client.SkySectionGeometryCache.registerEntity(level,this);
            loadedHandle = LOADED.add(level, worldPosition.getX(), worldPosition.getZ(), this);
        }
    }
    private void invalidateSection(net.minecraft.world.level.Level current) {
        dev.yg.skyboxblock.client.SkySectionGeometryCache.invalidateAround(current,
                worldPosition.getX(),worldPosition.getY(),worldPosition.getZ());
    }
    private void removeFromLoadedIndex() {
        if (loadedHandle != null) {
            LOADED.remove(loadedHandle);
            loadedHandle = null;
        }
    }
    @Override public void setRemoved() {
        removeFromLoadedIndex();
        if(level!=null && level.isClientSide()) {
            dev.yg.skyboxblock.client.SkySectionGeometryCache.unregisterEntity(level,this);
            invalidateSection(level);
        }
        super.setRemoved();
        invalidateFaceVisibility();
    }
    @Override public void setBlockState(BlockState state) {
        super.setBlockState(state);
        if(level!=null && level.isClientSide())invalidateSection(level);
        invalidateFaceVisibility();
    }

    public static void invalidateFaceVisibility() { FACE_VISIBILITY_EPOCH.incrementAndGet(); }
    public static long faceVisibilityEpoch() { return FACE_VISIBILITY_EPOCH.get(); }

    /** Cached mask is valid until a block, neighbor, or loaded block-entity lifecycle changes. */
    public int visibleFaceMask() {
        net.minecraft.world.level.Level current=level;
        if(current==null) return ALL_FACE_MASK;
        long epoch=FACE_VISIBILITY_EPOCH.get();
        if(cachedFaceEpoch!=epoch) {
            BlockState own=getBlockState();
            BlockPos.MutableBlockPos neighbor=new BlockPos.MutableBlockPos();
            int mask=computeFaceMask(own,direction -> current.getBlockState(neighbor.setWithOffset(worldPosition,direction)),
                    SkyBlockEntity::isSkyBlockState);
            cachedFaceMask=mask;
            cachedFaceEpoch=epoch;
        }
        return cachedFaceMask;
    }

    static int computeFaceMask(BlockState own,Function<Direction,BlockState> neighborAt) {
        return computeFaceMask(own,neighborAt,SkyBlockEntity::isSkyBlockState);
    }

    static int computeFaceMask(BlockState own,Function<Direction,BlockState> neighborAt,Predicate<BlockState> skyBlockState) {
        int mask=0;
        boolean ownSky=skyBlockState.test(own);
        for(Direction direction:FACE_DIRECTIONS) {
            BlockState neighbor=neighborAt.apply(direction);
            if(faceVisible(own,neighbor,direction,ownSky,skyBlockState.test(neighbor))) mask|=1<<direction.ordinal();
        }
        return mask;
    }

    static boolean faceVisible(BlockState own,BlockState neighbor,Direction direction) {
        return faceVisible(own,neighbor,direction,isSkyBlockState(own),isSkyBlockState(neighbor));
    }

    static boolean faceVisible(BlockState own,BlockState neighbor,Direction direction,boolean ownSky,boolean neighborSky) {
        if(neighborSky && ownSky) return false;
        return Block.shouldRenderFace(own,neighbor,direction);
    }

    private static boolean isSkyBlockState(BlockState state) { return state.getBlock() instanceof SkyBlock; }

    /** Legacy single-face query remains available to callers; rendering consumes the mask once. */
    public boolean shouldRenderFace(Direction direction) {
        return (visibleFaceMask() & (1<<direction.ordinal()))!=0;
    }
}
