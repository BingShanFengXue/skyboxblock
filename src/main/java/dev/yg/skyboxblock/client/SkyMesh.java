package dev.yg.skyboxblock.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.nio.FloatBuffer;

/** Owned VAO/VBO: positions are not preprocessed by third-party Minecraft buffer optimizers. */
final class SkyMesh implements AutoCloseable {
    private int vao;
    private int vbo;
    private FloatBuffer upload;
    private static final class PositionBuffer {
        int id;
        long revision=Long.MIN_VALUE;
        int count=-1;
    }
    private final java.util.IdentityHashMap<SkyWorldRenderer.MaterialBatch,PositionBuffer> cachedPositions=
            new java.util.IdentityHashMap<>();

    void draw(ShaderInstance shader, float[] data, int floats, boolean textured) {
        draw(shader,data,floats,textured ? 5 : 3,null);
    }

    void drawColored(ShaderInstance shader, float[] data) { draw(shader,data,data.length,7,null); }

    /** Only sky-window face draws contribute to the owning view's F3 diagnostics. */
    void drawSkyFaces(ShaderInstance shader, float[] data, int floats, SkyWorldRenderer.Frame frame) {
        draw(shader,data,floats,3,frame.diagnosticsEnabled ? frame : null);
    }

    /** Reuses a material VBO until the pooled CPU batch is cleared and rebuilt. */
    void drawSkyBatch(ShaderInstance shader,SkyWorldRenderer.MaterialBatch batch,SkyWorldRenderer.Frame frame) {
        if(batch.count==0)return;
        if(vao==0){vao=GL30.glGenVertexArrays();vbo=GL15.glGenBuffers();}
        PositionBuffer cached=cachedPositions.computeIfAbsent(batch,ignored->new PositionBuffer());
        if(cached.id==0)cached.id=GL15.glGenBuffers();
        RenderSystem.setShader(() -> shader);shader.apply();
        try {
            GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,cached.id);
            boolean uploaded=batch.needsUpload(cached.revision,cached.count);
            if(uploaded) {
                if(upload==null||upload.capacity()<batch.count)
                    upload=BufferUtils.createFloatBuffer(Math.max(1024,Integer.highestOneBit(batch.count-1)<<1));
                upload.clear();upload.put(batch.vertices,0,batch.count).flip();
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER,upload,GL15.GL_DYNAMIC_DRAW);
                cached.revision=batch.revision;cached.count=batch.count;
                if(frame.diagnosticsEnabled)frame.surfaceUploadBytes+=(long)batch.count*Float.BYTES;
            }
            int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            int position=GL20.glGetAttribLocation(program,"Position");
            if(position<0)throw new IllegalStateException("Sky shader has no Position attribute");
            GL20.glEnableVertexAttribArray(position);
            GL20.glVertexAttribPointer(position,3,GL11.GL_FLOAT,false,3*Float.BYTES,0L);
            GL11.glDrawArrays(GL11.GL_TRIANGLES,0,batch.count/3);
            if(frame.diagnosticsEnabled)frame.surfaceDrawCalls++;
            GL20.glDisableVertexAttribArray(position);
        } finally {shader.clear();}
    }

    private void draw(ShaderInstance shader,float[] data,int floats,int stride,SkyWorldRenderer.Frame counters) {
        if (floats == 0) return;
        if (vao == 0) {
            vao = GL30.glGenVertexArrays();
            vbo = GL15.glGenBuffers();
        }
        if (upload == null || upload.capacity() < floats) {
            upload = BufferUtils.createFloatBuffer(Math.max(1024, Integer.highestOneBit(floats - 1) << 1));
        }
        upload.clear();
        upload.put(data, 0, floats).flip();
        RenderSystem.setShader(() -> shader);
        shader.apply();
        try {
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, upload, GL15.GL_STREAM_DRAW);
            if (counters!=null) counters.surfaceUploadBytes+=(long)upload.remaining()*Float.BYTES;
            int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            int position = GL20.glGetAttribLocation(program, "Position");
            int uv = stride==5 ? GL20.glGetAttribLocation(program, "UV0") : -1;
            int color = stride==7 ? GL20.glGetAttribLocation(program, "Color") : -1;
            if (position < 0) throw new IllegalStateException("Sky shader has no Position attribute");
            GL20.glEnableVertexAttribArray(position);
            GL20.glVertexAttribPointer(position, 3, GL11.GL_FLOAT, false, stride * Float.BYTES, 0L);
            if (uv >= 0) {
                GL20.glEnableVertexAttribArray(uv);
                GL20.glVertexAttribPointer(uv, 2, GL11.GL_FLOAT, false, stride * Float.BYTES, 3L * Float.BYTES);
            }
            if (color >= 0) {
                GL20.glEnableVertexAttribArray(color);
                GL20.glVertexAttribPointer(color, 4, GL11.GL_FLOAT, false, stride * Float.BYTES, 3L * Float.BYTES);
            }
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, floats / stride);
            if (counters!=null) counters.surfaceDrawCalls++;
            GL20.glDisableVertexAttribArray(position);
            if (uv >= 0) GL20.glDisableVertexAttribArray(uv);
            if (color >= 0) GL20.glDisableVertexAttribArray(color);
        } finally {
            shader.clear();
        }
    }

    @Override public void close() {
        for(PositionBuffer buffer:cachedPositions.values())if(buffer.id!=0)GL15.glDeleteBuffers(buffer.id);
        cachedPositions.clear();
        if (vao != 0) GL30.glDeleteVertexArrays(vao);
        if (vbo != 0) GL15.glDeleteBuffers(vbo);
        vao = vbo = 0;
        upload = null;
    }
}
