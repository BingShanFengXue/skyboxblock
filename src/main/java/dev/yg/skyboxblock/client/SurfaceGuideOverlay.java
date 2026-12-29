package dev.yg.skyboxblock.client;

import dev.yg.skyboxblock.client.surface.SurfaceEditorClient;
import dev.yg.skyboxblock.client.surface.SurfaceGuides;
import dev.yg.skyboxblock.surface.SurfaceModel;
import java.nio.FloatBuffer;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.*;

/** Root edit guides in world projection; never inputs to sky ownership or transparency. */
final class SurfaceGuideOverlay {
    private static List<SurfaceModel.Spec> specs = List.of();
    private static List<SurfaceGuides.Line> lines = List.of();
    private static List<SurfaceGuides.Line> pointMarkers = List.of();
    private static int program, vao, buffer, matrix;
    private static FloatBuffer data;
    private static boolean failed;
    private SurfaceGuideOverlay() {}

    static boolean prepare() {
        var next = SurfaceEditorClient.overlays();
        var markers = SurfaceEditorClient.pointGuides();
        if (!next.equals(specs) || !markers.equals(pointMarkers)) {
            specs = next; pointMarkers = markers;
            var combined = new java.util.ArrayList<SurfaceGuides.Line>();
            for (var spec : specs) combined.addAll(SurfaceGuides.gridLines(spec));
            combined.addAll(markers);lines=List.copyOf(combined);
        }
        return !failed && !lines.isEmpty();
    }

    static void draw(Matrix4fc projection, Matrix4fc view, Vec3 camera) {
        if (program == 0) {
            try { initialize(); }
            catch (RuntimeException error) {
                close();failed = true;
                dev.yg.skyboxblock.SkyboxBlockMod.LOGGER.warn("Sky surface guide initialization failed",error);
                return;
            }
        }
        // X-ray editor guides stay usable for hidden/occluded selections without affecting depth.
        GL11.glDisable(GL11.GL_DEPTH_TEST);GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_BLEND);GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);GL11.glDisable(GL11.GL_STENCIL_TEST);GL11.glDisable(GL30.GL_CLIP_DISTANCE0);
        GL11.glColorMask(true,true,true,true);
        GL20.glUseProgram(program);GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);
        GL20.glUniformMatrix4fv(matrix,false,new Matrix4f(projection).mul(view).get(new float[16]));
        var tint=SurfaceEditorClient.tint();
        int size=lines.size()*8+(tint==null?0:24);
        if(data==null || data.capacity()<size)data=org.lwjgl.BufferUtils.createFloatBuffer(size);
        data.clear();
        if(tint!=null) {
            var edges=SurfaceGuides.lines(tint);
            for(int i:new int[]{0,1,2,0,2,3}) {
                var v=edges.get(i);
                data.put((float)(v.x1()-camera.x)).put((float)(v.y1()-camera.y)).put((float)(v.z1()-camera.z)).put(2);
            }
        }
        for (var line : lines) {
            float arrow=line.arrow()?1:0;
            data.put((float)(line.x1()-camera.x)).put((float)(line.y1()-camera.y)).put((float)(line.z1()-camera.z)).put(arrow);
            data.put((float)(line.x2()-camera.x)).put((float)(line.y2()-camera.y)).put((float)(line.z2()-camera.z)).put(arrow);
        }
        data.flip();GL15.glBufferData(GL15.GL_ARRAY_BUFFER,data,GL15.GL_STREAM_DRAW);
        if(tint!=null) {
            int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            int sa=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),da=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ZERO,GL11.GL_ONE);
            GL11.glDrawArrays(GL11.GL_TRIANGLES,0,6);
            GL14.glBlendFuncSeparate(src,dst,sa,da);
            GL11.glDisable(GL11.GL_BLEND);
        }
        GL11.glDrawArrays(GL11.GL_LINES,tint==null?0:6,lines.size()*2);
    }

    private static void initialize() {
        int vert=compile(GL20.GL_VERTEX_SHADER,"""
                #version 150
                in vec4 PositionArrow;
                uniform mat4 ProjectionView;
                out vec4 LineColor;
                void main() {
                    gl_Position = ProjectionView * vec4(PositionArrow.xyz, 1.0);
                    LineColor = PositionArrow.w > 1.5 ? vec4(0.20,0.89,1.0,0.20)
                            : vec4(mix(vec3(0.20, 0.89, 1.0), vec3(1.0, 0.68, 0.15), PositionArrow.w),1.0);
                }
                """), frag=0;
        try {
            frag=compile(GL20.GL_FRAGMENT_SHADER,"""
                    #version 150
                    in vec4 LineColor;
                    out vec4 Color;
                    void main() { Color = LineColor; }
                    """);
            program=GL20.glCreateProgram();
            GL20.glAttachShader(program,vert);GL20.glAttachShader(program,frag);
            GL20.glBindAttribLocation(program,0,"PositionArrow");GL30.glBindFragDataLocation(program,0,"Color");
            GL20.glLinkProgram(program);
            if(GL20.glGetProgrami(program,GL20.GL_LINK_STATUS)==0) throw new IllegalStateException(GL20.glGetProgramInfoLog(program));
            matrix=GL20.glGetUniformLocation(program,"ProjectionView");
            vao=GL30.glGenVertexArrays();buffer=GL15.glGenBuffers();
            GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);
            GL20.glEnableVertexAttribArray(0);GL20.glVertexAttribPointer(0,4,GL11.GL_FLOAT,false,16,0L);
        } finally { GL20.glDeleteShader(vert); if(frag!=0)GL20.glDeleteShader(frag); }
    }

    private static int compile(int type,String source) {
        int shader=GL20.glCreateShader(type);GL20.glShaderSource(shader,source);GL20.glCompileShader(shader);
        if(GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS)!=0)return shader;
        String log=GL20.glGetShaderInfoLog(shader);GL20.glDeleteShader(shader);throw new IllegalStateException(log);
    }

    static void close() {
        if(buffer!=0)GL15.glDeleteBuffers(buffer);if(vao!=0)GL30.glDeleteVertexArrays(vao);
        if(program!=0)GL20.glDeleteProgram(program);
        program=vao=buffer=0;specs=List.of();lines=List.of();pointMarkers=List.of();data=null;failed=false;
    }
}
