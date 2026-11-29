package mchorse.bbs_mod.ui.film.controller;

import com.mojang.blaze3d.systems.RenderSystem;
import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.graphics.AntialiasedLayer;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.framework.elements.utils.FontRenderer;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.UIUtils;
import mchorse.bbs_mod.utils.colors.Colors;
import mchorse.bbs_mod.utils.interps.Lerps;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Navigation ball in the bottom left corner of the film editor's preview
 * (like in Blender and other DCC apps). Available only in the orbit camera
 * mode: dragging the ball rotates the orbit, clicking an axis ball snaps
 * the camera to look along that world axis (and switches the projection to
 * orthographic, see {@link OrbitFilmCameraController#snapToAxis}).
 *
 * The ball is drawn from {@link UIFilmPanel#lastView}, so it always matches
 * the rendered frame, including the camera smoothing.
 *
 * The axes live in the orbit's anchor space: detached that is the world, but
 * when the orbit is attached to a replay, they follow the replay's body yaw —
 * so the axis balls mean "in front of/behind/beside the record", and both the
 * axes and the attached camera turn together with it.
 */
public class OrbitViewGizmo
{
    public static final int RADIUS = 30;

    private static final float BALL_RADIUS = 7F;
    private static final int SEGMENTS = 24;
    private static final int DRAG_THRESHOLD = 3;

    private static final int[][] AXES = {
        {1, 0, 0}, {0, 1, 0}, {0, 0, 1},
        {-1, 0, 0}, {0, -1, 0}, {0, 0, -1}
    };
    private static final String[] LABELS = {"X", "Y", "Z"};
    private static final int[] COLORS = {
        Colors.A100 | Colors.RED,
        Colors.A100 | Colors.GREEN,
        Colors.A100 | Colors.BLUE
    };

    private static final float[] COS = new float[SEGMENTS + 1];
    private static final float[] SIN = new float[SEGMENTS + 1];

    static
    {
        for (int i = 0; i <= SEGMENTS; i++)
        {
            double a = i / (double) SEGMENTS * Math.PI * 2D;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private final UIFilmController controller;
    private final Matrix3f tempView = new Matrix3f();
    private final Vector3f tempVector = new Vector3f();
    private final Ball[] ballsBuffer = new Ball[AXES.length];
    private final Ball[] sortedBuffer = new Ball[AXES.length];

    private boolean pressed;
    private int pressedAxis = -1;
    private boolean dragged;
    private int lastX;
    private int lastY;
    private int pressX;
    private int pressY;

    public OrbitViewGizmo(UIFilmController controller)
    {
        this.controller = controller;
    }

    public boolean isActive()
    {
        return BBSSettings.editorOrbitGizmo.get()
            && this.controller.getPovMode() == UIFilmController.CAMERA_MODE_ORBIT
            && !this.controller.panel.isFlying()
            && !this.controller.isControlling();
    }

    public boolean mouseClicked(UIContext context, Area area)
    {
        if (!this.isActive() || context.mouseButton != 0)
        {
            return false;
        }

        float dx = context.mouseX - this.centerX(area);
        float dy = context.mouseY - this.centerY(area);
        float r = this.radius() + 2F;

        if (dx * dx + dy * dy > r * r)
        {
            return false;
        }

        this.pressed = true;
        this.dragged = false;
        this.pressedAxis = this.getHoveredAxis(this.getBalls(area), context.mouseX, context.mouseY);
        this.lastX = this.pressX = context.mouseX;
        this.lastY = this.pressY = context.mouseY;

        return true;
    }

    public boolean mouseReleased(UIContext context)
    {
        if (!this.pressed)
        {
            return false;
        }

        boolean snap = !this.dragged && this.pressedAxis >= 0;
        int axis = this.pressedAxis;

        this.reset();

        if (snap)
        {
            this.controller.orbit.snapToAxis(AXES[axis][0], AXES[axis][1], AXES[axis][2]);
            UIUtils.playClick();
        }

        return true;
    }

    public void render(UIContext context, Area area)
    {
        if (!this.isActive())
        {
            this.reset();

            return;
        }

        this.handleDragging(context);

        /* Through a multisampled layer over the ball's square, for round edges */
        float cx = this.centerX(area);
        float cy = this.centerY(area);
        float extent = this.radius() + this.ballRadius() + 4F;

        context.batcher.flushBatch();

        boolean layer = AntialiasedLayer.beginUI(cx - extent, cy - extent, extent * 2F, extent * 2F);

        try
        {
            this.renderBall(context, area);
            context.batcher.flushBatch();
        }
        finally
        {
            if (layer)
            {
                AntialiasedLayer.end();
            }
        }
    }

    private void renderBall(UIContext context, Area area)
    {
        float cx = this.centerX(area);
        float cy = this.centerY(area);
        float mdx = context.mouseX - cx;
        float mdy = context.mouseY - cy;
        float hoverRadius = this.radius() + 2F;
        boolean hover = this.pressed || mdx * mdx + mdy * mdy <= hoverRadius * hoverRadius;

        Ball[] balls = this.getBalls(area);
        int hoveredAxis = hover && !this.dragged ? this.getHoveredAxis(balls, context.mouseX, context.mouseY) : -1;
        Batcher2D batcher = context.batcher;

        System.arraycopy(balls, 0, this.sortedBuffer, 0, balls.length);
        /* 6-element insertion sort: zero allocations, zero comparator overhead */
        for (int i = 1; i < this.sortedBuffer.length; i++)
        {
            Ball key = this.sortedBuffer[i];
            int j = i - 1;

            while (j >= 0 && this.sortedBuffer[j].z > key.z)
            {
                this.sortedBuffer[j + 1] = this.sortedBuffer[j];
                j--;
            }

            this.sortedBuffer[j + 1] = key;
        }

        FontRenderer font = batcher.getFont();
        Matrix4f matrix = batcher.getContext().getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();
        boolean geometryOpen = false;

        if (hover)
        {
            builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
            geometryOpen = true;
            this.appendCircle(builder, matrix, cx, cy, hoverRadius, Colors.setA(Colors.WHITE, 0.2F));
        }

        for (int i = 0; i < this.sortedBuffer.length; i++)
        {
            Ball ball = this.sortedBuffer[i];
            int axis = ball.index % 3;
            boolean positive = ball.index < 3;
            boolean hovered = ball.index == hoveredAxis;

            /* Depth cue: balls on the far hemisphere are smaller and dimmer. */
            float t = (ball.z + 1F) * 0.5F;
            float r = this.ballRadius() * Lerps.lerp(0.85F, 1.05F, t);
            float ring = Math.max(1.5F, r * 0.22F);
            int color = Colors.lerp(0xFF333333, COLORS[axis], Lerps.lerp(0.45F, 1F, t));

            if (!geometryOpen)
            {
                batcher.flushBatch();
                builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);
                geometryOpen = true;
            }

            if (positive)
            {
                this.appendLine(builder, matrix, cx, cy, ball.x, ball.y, Math.max(1.5F, r * 0.28F), color);
                this.appendCircle(builder, matrix, ball.x, ball.y, r, color);
            }
            else
            {
                this.appendAnnulus(builder, matrix, ball.x, ball.y, r - ring, r, color);
                this.appendCircle(builder, matrix, ball.x, ball.y, r - ring, Colors.setA(color, hovered ? 0.6F : 0.25F));
            }

            if (positive || hovered)
            {
                this.drawGeometry(builder);
                geometryOpen = false;

                String label = LABELS[axis];

                /* 0xFFFEFEFE reads as white, but dodges the light theme's
                 * white -> black text remap (the ball sits on the video, not
                 * on a themed UI background). */
                int labelColor = hovered ? 0xFFFEFEFE : 0xFF1D1D1D;

                batcher.text(label, ball.x - font.getWidth(label) / 2F + 0.5F, ball.y - 3F, labelColor, false);
            }
        }

        if (geometryOpen)
        {
            this.drawGeometry(builder);
        }
    }

    private void reset()
    {
        this.pressed = false;
        this.pressedAxis = -1;
        this.dragged = false;
    }

    private void handleDragging(UIContext context)
    {
        if (!this.pressed)
        {
            return;
        }

        int mx = context.mouseX;
        int my = context.mouseY;

        if (!this.dragged && (Math.abs(mx - this.pressX) > DRAG_THRESHOLD || Math.abs(my - this.pressY) > DRAG_THRESHOLD))
        {
            this.dragged = true;
        }

        if (this.dragged)
        {
            this.controller.orbit.rotate(mx - this.lastX, my - this.lastY);
        }

        this.lastX = mx;
        this.lastY = my;
    }

    private float scale()
    {
        return BBSSettings.editorOrbitGizmoScale.get();
    }

    private float radius()
    {
        return RADIUS * this.scale();
    }

    private float ballRadius()
    {
        return BALL_RADIUS * this.scale();
    }

    /**
     * The side of the square block the ball needs, so the preview's HUD can reserve it a
     * spot in the bottom left corner rather than have the ball place itself over whatever
     * else is standing there.
     */
    public int getSize()
    {
        return Math.round(this.radius() * 2F);
    }

    private float centerX(Area block)
    {
        return block.mx();
    }

    private float centerY(Area block)
    {
        return block.my();
    }

    private Ball[] getBalls(Area area)
    {
        Matrix3f view = this.tempView.set(this.controller.panel.lastView);
        Quaternionf anchor = this.controller.orbit.getAnchorRotation();
        float cx = this.centerX(area);
        float cy = this.centerY(area);
        float arm = this.radius() - this.ballRadius();
        Vector3f vector = this.tempVector;

        for (int i = 0; i < AXES.length; i++)
        {
            /* Anchor space -> world space -> view space */
            anchor.transform(vector.set(AXES[i][0], AXES[i][1], AXES[i][2]));
            view.transform(vector);

            if (this.ballsBuffer[i] == null)
            {
                this.ballsBuffer[i] = new Ball();
            }

            /* View space is y-up, screen space is y-down. */
            this.ballsBuffer[i].set(i, cx + vector.x * arm, cy - vector.y * arm, vector.z);
        }

        return this.ballsBuffer;
    }

    private int getHoveredAxis(Ball[] balls, int mouseX, int mouseY)
    {
        int result = -1;
        float bestZ = -Float.MAX_VALUE;
        float r = this.ballRadius() + 1F;

        for (Ball ball : balls)
        {
            float dx = mouseX - ball.x;
            float dy = mouseY - ball.y;

            if (dx * dx + dy * dy <= r * r && ball.z > bestZ)
            {
                bestZ = ball.z;
                result = ball.index;
            }
        }

        return result;
    }

    /* Drawing primitives (all batched into TRIANGLES so consecutive shapes share one draw call) */

    private void appendCircle(BufferBuilder builder, Matrix4f matrix, float x, float y, float radius, int color)
    {
        for (int i = 0; i < SEGMENTS; i++)
        {
            builder.vertex(matrix, x, y, 0F).color(color).next();
            builder.vertex(matrix, x - COS[i] * radius, y + SIN[i] * radius, 0F).color(color).next();
            builder.vertex(matrix, x - COS[i + 1] * radius, y + SIN[i + 1] * radius, 0F).color(color).next();
        }
    }

    private void appendAnnulus(BufferBuilder builder, Matrix4f matrix, float x, float y, float inner, float outer, int color)
    {
        for (int i = 0; i < SEGMENTS; i++)
        {
            float c1 = COS[i], s1 = SIN[i];
            float c2 = COS[i + 1], s2 = SIN[i + 1];
            float ix1 = x - c1 * inner;
            float iy1 = y + s1 * inner;
            float ix2 = x - c2 * inner;
            float iy2 = y + s2 * inner;
            float ox1 = x - c1 * outer;
            float oy1 = y + s1 * outer;
            float ox2 = x - c2 * outer;
            float oy2 = y + s2 * outer;

            builder.vertex(matrix, ix2, iy2, 0F).color(color).next();
            builder.vertex(matrix, ix1, iy1, 0F).color(color).next();
            builder.vertex(matrix, ox1, oy1, 0F).color(color).next();
            builder.vertex(matrix, ix2, iy2, 0F).color(color).next();
            builder.vertex(matrix, ox1, oy1, 0F).color(color).next();
            builder.vertex(matrix, ox2, oy2, 0F).color(color).next();
        }
    }

    private void appendLine(BufferBuilder builder, Matrix4f matrix, float x1, float y1, float x2, float y2, float width, int color)
    {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);

        if (length <= 0.0001F)
        {
            return;
        }

        float nx = -dy / length * width / 2F;
        float ny = dx / length * width / 2F;

        builder.vertex(matrix, x1 - nx, y1 - ny, 0F).color(color).next();
        builder.vertex(matrix, x1 + nx, y1 + ny, 0F).color(color).next();
        builder.vertex(matrix, x2 + nx, y2 + ny, 0F).color(color).next();
        builder.vertex(matrix, x1 - nx, y1 - ny, 0F).color(color).next();
        builder.vertex(matrix, x2 + nx, y2 + ny, 0F).color(color).next();
        builder.vertex(matrix, x2 - nx, y2 - ny, 0F).color(color).next();
    }

    private void drawGeometry(BufferBuilder builder)
    {
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferRenderer.drawWithGlobalProgram(builder.end());
    }

    private static final class Ball
    {
        int index;
        float x;
        float y;
        float z;

        void set(int index, float x, float y, float z)
        {
            this.index = index;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
