package mchorse.bbs_mod.ui.framework.elements.utils;

import com.mojang.blaze3d.systems.RenderSystem;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.client.BBSShaders;
import mchorse.bbs_mod.client.PixelArt;
import mchorse.bbs_mod.graphics.texture.Texture;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.icons.Icon;
import mchorse.bbs_mod.utils.Direction;
import mchorse.bbs_mod.utils.colors.Colors;
import mchorse.bbs_mod.utils.profiler.BBSProfiler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.function.Supplier;

public class Batcher2D
{
    /** How far a lit edge is pulled towards white, see {@link #surfaceBox}. */
    private static final float HIGHLIGHT_STRENGTH = 0.15F;

    private static FontRenderer fontRenderer = new FontRenderer();
    private static FontRenderer nativeFontWrapper = new FontRenderer();
    private static String cachedDefaultFontPath;
    private static int cachedDefaultFontSize = -1;
    private static float cachedDefaultFontScale = -1F;
    private static boolean cachedDefaultCustomFont;
    private static FontRenderer cachedDefaultFontResult;
    private static mchorse.bbs_mod.fonts.NativeFontRenderer cachedDefaultNativeFont;

    private final mchorse.bbs_mod.fonts.NativeFontRenderer.BatchSink nativeTextSink = this::beginNativeTextQuad;
    private mchorse.bbs_mod.resources.Link cachedIconLink;
    private Texture cachedIconTexture;

    private DrawContext context;
    private FontRenderer font;

    public static FontRenderer getDefaultTextRenderer()
    {
        String fontPath = BBSSettings.uiFont != null ? BBSSettings.uiFont.get() : null;
        int size = BBSSettings.uiFontSize != null ? BBSSettings.uiFontSize.get() : 10;
        MinecraftClient mc = MinecraftClient.getInstance();
        float physicalScale = mc != null && mc.getWindow() != null
            ? (float) mc.getWindow().getScaleFactor()
            : 1F;
        boolean customFontEnabled = BBSSettings.uiCustomFont == null || BBSSettings.uiCustomFont.get();

        if (cachedDefaultFontResult != null
            && java.util.Objects.equals(cachedDefaultFontPath, fontPath)
            && cachedDefaultFontSize == size
            && Float.compare(cachedDefaultFontScale, physicalScale) == 0
            && cachedDefaultCustomFont == customFontEnabled
            && (cachedDefaultNativeFont == null || cachedDefaultNativeFont == mchorse.bbs_mod.fonts.NativeFontRenderer.get(fontPath, size, physicalScale)))
        {
            return cachedDefaultFontResult;
        }

        if (fontPath != null && !fontPath.isEmpty())
        {
            mchorse.bbs_mod.fonts.NativeFontRenderer nativeFont =
                mchorse.bbs_mod.fonts.NativeFontRenderer.get(fontPath, size, physicalScale);

            if (nativeFont != null)
            {
                nativeFontWrapper.setNativeRenderer(nativeFont, mc.textRenderer);
                cachedDefaultFontPath = fontPath;
                cachedDefaultFontSize = size;
                cachedDefaultFontScale = physicalScale;
                cachedDefaultCustomFont = customFontEnabled;
                cachedDefaultNativeFont = nativeFont;
                cachedDefaultFontResult = nativeFontWrapper;

                return nativeFontWrapper;
            }

            if (BBSModClient.getFonts() != null)
            {
                float uiScale = BBSSettings.userIntefaceScale != null ? BBSSettings.userIntefaceScale.get() : 1F;
                float scale = Math.max(3F, (float) Math.ceil(Math.max(1F, uiScale) * 2F));
                FontRenderer custom = BBSModClient.getFonts().get(mchorse.bbs_mod.resources.Link.create(fontPath), size, scale);

                if (custom != null)
                {
                    cachedDefaultFontPath = fontPath;
                    cachedDefaultFontSize = size;
                    cachedDefaultFontScale = physicalScale;
                    cachedDefaultCustomFont = customFontEnabled;
                    cachedDefaultNativeFont = null;
                    cachedDefaultFontResult = custom;

                    return custom;
                }
            }
        }

        TextRenderer renderer = customFontEnabled
            ? mc.textRenderer
            : getVanillaTextRenderer();

        fontRenderer.setRenderer(renderer);
        cachedDefaultFontPath = fontPath;
        cachedDefaultFontSize = size;
        cachedDefaultFontScale = physicalScale;
        cachedDefaultCustomFont = customFontEnabled;
        cachedDefaultNativeFont = null;
        cachedDefaultFontResult = fontRenderer;

        return fontRenderer;
    }

    private static TextRenderer getVanillaTextRenderer()
    {
        return MinecraftClient.getInstance().textRenderer;
    }

    /**
     * Vanilla Minecraft font wrapper (never uses BBS's custom UI font), used for in-world
     * and exported frame overlays (such as BBS-POV HUD and subtitles) so renders stay 100% vanilla.
     */
    public static FontRenderer getVanillaFontRenderer()
    {
        fontRenderer.setRenderer(getVanillaTextRenderer());

        return fontRenderer;
    }

    /**
     * Program for textured UI quads. The pixel art one keeps the seam between
     * texels even when the interface is drawn at a fractional scale, and falls
     * back to vanilla's when it's turned off or failed to compile.
     */
    private static Supplier<ShaderProgram> texturedProgram()
    {
        if (PixelArt.isEnabled() && BBSShaders.getPixelArtProgram() != null)
        {
            return BBSShaders::getPixelArtProgram;
        }

        return GameRenderer::getPositionTexColorProgram;
    }

    /**
     * Same, but a texture the user asked to be filtered linearly or mipmapped
     * (the toggles in the texture picker) keeps GL's own filtering — the pixel
     * art shader reads texels of level 0 directly, which would both render
     * those toggles meaningless and lean on a complete mipmap pyramid.
     */
    private static Supplier<ShaderProgram> texturedProgram(Texture texture)
    {
        if (texture != null && (texture.isLinear() || texture.isMipmap()))
        {
            return GameRenderer::getPositionTexColorProgram;
        }

        return texturedProgram();
    }

    /* Quad batching. A scope opened with beginBatch() collects every solid quad (box, outline,
     * surfaceBox and friends all funnel into box) into one dedicated buffer and draws it once at
     * endBatch() - instead of a begin/setShader/draw/flush per rectangle. Order stays exact
     * because only homogeneous solid quads batch: every other primitive (textures, text, clip)
     * flushes the pending quads first. The buffer is our own, not the shared Tessellator one,
     * so code that builds on the Tessellator directly can never collide with an open batch.
     *
     * The buffer is shared by all batchers: the HUD creates a new batcher every frame, and a
     * BufferBuilder's native memory is never freed, so a buffer per batcher leaked 1.5 MB each
     * time until the game crashed with OutOfMemoryError. Only one batcher holds it at a time -
     * starting a batch flushes the previous holder first, so the draw order stays the same. */
    private enum BatchMode
    {
        NONE, SOLID, TEXTURED, NATIVE_TEXT
    }

    private static BufferBuilder batchBuilder;
    private static Batcher2D batchOwner;
    private static BatchMode batchMode = BatchMode.NONE;
    private static int batchTextureId = -1;
    private static ShaderProgram batchShader;
    private static float batchTextGamma = Float.NaN;
    private static boolean batchSolidCornerUv;
    private static volatile Texture unifiedSolidTexture;
    private int batchDepth;
    private boolean hasPendingContextText;

    /**
     * Register a mask texture (such as RefreshedUI's rounded-rect alpha mask) whose UV (1, 1)
     * texel is guaranteed opaque white (255, 255, 255, 255) with CLAMP_TO_EDGE wrapping.
     * When valid, batched solid/gradient quads emit into the same TEXTURED TRIANGLES batch
     * instead of flushing between SOLID and rounded primitives.
     */
    public static void setUnifiedSolidTexture(Texture texture)
    {
        unifiedSolidTexture = texture;
    }

    /* Lightweight scissor stack: matches DrawContext's exact intersection & pixel math without
     * forcing DrawContext.draw() or flushing our quad batch when nested clip() rects are unchanged. */
    private static final int MAX_SCISSOR_DEPTH = 32;
    private final int[] scissorX1 = new int[MAX_SCISSOR_DEPTH];
    private final int[] scissorY1 = new int[MAX_SCISSOR_DEPTH];
    private final int[] scissorX2 = new int[MAX_SCISSOR_DEPTH];
    private final int[] scissorY2 = new int[MAX_SCISSOR_DEPTH];
    private int scissorDepth;
    private boolean glScissorEnabled;
    private int glScissorX;
    private int glScissorY;
    private int glScissorW;
    private int glScissorH;

    public Batcher2D(DrawContext context)
    {
        this.context = context;
        this.font = getDefaultTextRenderer();
    }

    public boolean isBatching()
    {
        return this.batchDepth > 0;
    }

    /** Open a quad batch. Nested calls are folded into the outermost scope. */
    public void beginBatch()
    {
        this.batchDepth += 1;
    }

    /** Close the scope opened by {@link #beginBatch()} and draw the collected quads. */
    public void endBatch()
    {
        if (this.batchDepth > 0)
        {
            this.batchDepth -= 1;
        }

        if (this.batchDepth == 0)
        {
            this.flushBatch();
        }
    }

    private void flushPendingContextText()
    {
        if (!this.hasPendingContextText)
        {
            return;
        }

        this.hasPendingContextText = false;
        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        this.context.draw();
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
    }

    public void flushBatch()
    {
        this.flushPendingContextText();

        if (batchOwner != this)
        {
            return;
        }

        BatchMode mode = batchMode;
        int texId = batchTextureId;
        ShaderProgram shader = batchShader;
        float textGamma = batchTextGamma;

        batchOwner = null;
        batchMode = BatchMode.NONE;
        batchTextureId = -1;
        batchShader = null;
        batchTextGamma = Float.NaN;
        batchSolidCornerUv = false;

        RenderSystem.enableBlend();

        if (mode == BatchMode.NATIVE_TEXT)
        {
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderTexture(0, texId);

            if (shader != null)
            {
                mchorse.bbs_mod.fonts.NativeFontRenderer.applyContrastGamma(shader, textGamma);
                RenderSystem.setShader(() -> shader);
            }
            else
            {
                RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
            }
        }
        else if (mode == BatchMode.TEXTURED && shader != null)
        {
            RenderSystem.setShaderTexture(0, texId);
            RenderSystem.setShader(() -> shader);
        }
        else
        {
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        }

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(batchBuilder.end());
    }

    /**
     * Join or open the active {@code TRIANGLES + POSITION_TEXTURE_COLOR} batch for callers/addons
     * (e.g. RefreshedUI rounded masks) when {@link #isBatching()} is true. Returns {@code null}
     * when batching is inactive or {@code program} is null.
     */
    public BufferBuilder beginTexturedBatch(int textureId, ShaderProgram program)
    {
        return this.beginTexturedBatch(textureId, program, false);
    }

    /**
     * Same as {@link #beginTexturedBatch(int, ShaderProgram)}, with {@code solidWhiteCornerUv}
     * indicating that texel UV {@code (1, 1)} is opaque white so subsequent {@link #box} and
     * gradient calls can append into this batch without flushing.
     */
    public BufferBuilder beginTexturedBatch(int textureId, ShaderProgram program, boolean solidWhiteCornerUv)
    {
        if (this.batchDepth <= 0 || program == null)
        {
            return null;
        }

        if (this.hasPendingContextText)
        {
            this.flushPendingContextText();
        }

        if (batchOwner != this || batchMode != BatchMode.TEXTURED || batchTextureId != textureId || batchShader != program)
        {
            if (batchOwner != null)
            {
                batchOwner.flushBatch();
            }

            if (batchBuilder == null)
            {
                batchBuilder = new BufferBuilder(262144);
            }

            batchBuilder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);
            batchOwner = this;
            batchMode = BatchMode.TEXTURED;
            batchTextureId = textureId;
            batchShader = program;
            batchSolidCornerUv = solidWhiteCornerUv;
        }
        else if (solidWhiteCornerUv)
        {
            batchSolidCornerUv = true;
        }

        return batchBuilder;
    }

    /** Ensure a NATIVE_TEXT batch is open for the given font atlas texture and gamma. */
    private BufferBuilder beginNativeTextQuad(int texId, ShaderProgram shader, float gamma)
    {
        this.flushPendingContextText();

        if (batchOwner != this || batchMode != BatchMode.NATIVE_TEXT || batchTextureId != texId
            || batchShader != shader || Float.compare(batchTextGamma, gamma) != 0)
        {
            if (batchOwner != null)
            {
                batchOwner.flushBatch();
            }

            if (batchBuilder == null)
            {
                batchBuilder = new BufferBuilder(262144);
            }

            batchBuilder.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            batchOwner = this;
            batchMode = BatchMode.NATIVE_TEXT;
            batchTextureId = texId;
            batchShader = shader;
            batchTextGamma = gamma;
        }

        return batchBuilder;
    }

    public DrawContext getContext()
    {
        return this.context;
    }

    public FontRenderer getFont()
    {
        return this.customFont != null ? this.customFont : getDefaultTextRenderer();
    }

    private FontRenderer customFont;

    /**
     * Swap the font every text call of this batcher goes through, handing back the
     * previous one so the caller can put it back. A null restores the default one.
     */
    public FontRenderer setFont(FontRenderer font)
    {
        FontRenderer previous = this.customFont;

        this.customFont = font;

        return previous;
    }

    /* Screen space clipping */

    public void clip(Area area, UIContext context)
    {
        this.clip(area.x, area.y, area.w, area.h, context);
    }

    /**
     * Clip to a rectangle given by its corners, matching how {@link #box} is called. The size-based
     * {@link #clip} right below reads almost identically at the call site, and passing corners to it
     * silently widens the region instead of failing.
     */
    public void clipBox(int x1, int y1, int x2, int y2, UIContext context)
    {
        this.clip(x1, y1, x2 - x1, y2 - y1, context);
    }

    public void clip(int x, int y, int w, int h, UIContext context)
    {
        this.clip(context.globalX(x), context.globalY(y), w, h, context.menu.width, context.menu.height);
    }

    /**
     * Scissor (clip) the screen. Avoids flushing the active quad batch or calling
     * {@link DrawContext#draw()} when the effective framebuffer scissor rect did not change.
     */
    public void clip(int x, int y, int w, int h, int sw, int sh)
    {
        int nx1 = x;
        int ny1 = y;
        int nx2 = x + w;
        int ny2 = y + h;

        if (this.scissorDepth > 0)
        {
            int p = this.scissorDepth - 1;
            nx1 = Math.max(nx1, this.scissorX1[p]);
            ny1 = Math.max(ny1, this.scissorY1[p]);
            nx2 = Math.min(nx2, this.scissorX2[p]);
            ny2 = Math.min(ny2, this.scissorY2[p]);
        }

        if (this.scissorDepth < MAX_SCISSOR_DEPTH)
        {
            this.scissorX1[this.scissorDepth] = nx1;
            this.scissorY1[this.scissorDepth] = ny1;
            this.scissorX2[this.scissorDepth] = nx2;
            this.scissorY2[this.scissorDepth] = ny2;
        }

        this.scissorDepth += 1;
        this.applyScissorRect(true, nx1, ny1, nx2, ny2);
    }

    public void unclip(UIContext context)
    {
        this.unclip(context.menu.width, context.menu.height);
    }

    public void unclip(int sw, int sh)
    {
        if (this.scissorDepth <= 0)
        {
            if (this.glScissorEnabled)
            {
                this.flushBatch();
                RenderSystem.disableScissor();
                this.glScissorEnabled = false;
            }

            return;
        }

        this.scissorDepth -= 1;

        if (this.scissorDepth == 0)
        {
            if (this.glScissorEnabled)
            {
                this.flushBatch();
                RenderSystem.disableScissor();
                this.glScissorEnabled = false;
            }
        }
        else
        {
            int p = Math.min(this.scissorDepth - 1, MAX_SCISSOR_DEPTH - 1);
            this.applyScissorRect(true, this.scissorX1[p], this.scissorY1[p], this.scissorX2[p], this.scissorY2[p]);
        }
    }

    private void applyScissorRect(boolean enable, int x1, int y1, int x2, int y2)
    {
        net.minecraft.client.util.Window window = MinecraftClient.getInstance().getWindow();
        double scale = window.getScaleFactor();
        int fbHeight = window.getFramebufferHeight();

        int gx = (int) (x1 * scale);
        int gy = (int) (fbHeight - y2 * scale);
        int gw = Math.max(0, (int) ((x2 - x1) * scale));
        int gh = Math.max(0, (int) ((y2 - y1) * scale));

        if (this.glScissorEnabled == enable && this.glScissorX == gx && this.glScissorY == gy && this.glScissorW == gw && this.glScissorH == gh)
        {
            return;
        }

        this.flushBatch();
        this.glScissorEnabled = enable;
        this.glScissorX = gx;
        this.glScissorY = gy;
        this.glScissorW = gw;
        this.glScissorH = gh;
        RenderSystem.enableScissor(gx, gy, gw, gh);
    }

    /* Solid rectangles */

    public void normalizedBox(float x1, float y1, float x2, float y2, int color)
    {
        float temp = x1;

        x1 = Math.min(x1, x2);
        x2 = Math.max(temp, x2);

        temp = y1;

        y1 = Math.min(y1, y2);
        y2 = Math.max(temp, y2);

        this.box(x1, y1, x2, y2, color);
    }

    public void box(float x1, float y1, float x2, float y2, int color)
    {
        this.box(x1, y1, x2 - x1, y2 - y1, color, color, color, color);
    }

    public void box(float x, float y, float w, float h, int color1, int color2, int color3, int color4)
    {
        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();

        /* The matrix bakes into the vertices right here, so quads from different matrix
         * contexts share one batch safely. */
        if (this.batchDepth > 0)
        {
            if (this.hasPendingContextText)
            {
                this.flushPendingContextText();
            }

            /* Unified solid+mask batching: if a solid-capable mask texture (UV 1,1 = opaque white)
             * is active or registered, emit solid/gradient quads into the same TRIANGLES batch so
             * solid boxes and rounded primitives never flush each other. */
            if (batchOwner == this && batchMode == BatchMode.TEXTURED && batchSolidCornerUv)
            {
                this.fillSolidCornerUvRect(batchBuilder, matrix4f, x, y, w, h, color1, color2, color3, color4);

                return;
            }

            Texture unified = unifiedSolidTexture;

            if (unified != null && unified.isValid())
            {
                ShaderProgram program = GameRenderer.getPositionTexColorProgram();

                if (program != null)
                {
                    BufferBuilder b = this.beginTexturedBatch(unified.id, program, true);

                    if (b != null)
                    {
                        this.fillSolidCornerUvRect(b, matrix4f, x, y, w, h, color1, color2, color3, color4);

                        return;
                    }
                }
            }

            if (batchOwner != this || batchMode != BatchMode.SOLID)
            {
                if (batchOwner != null)
                {
                    batchOwner.flushBatch();
                }

                if (batchBuilder == null)
                {
                    batchBuilder = new BufferBuilder(262144);
                }

                batchBuilder.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
                batchOwner = this;
                batchMode = BatchMode.SOLID;
            }

            this.fillRect(batchBuilder, matrix4f, x, y, w, h, color1, color2, color3, color4);

            return;
        }

        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        builder.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

        this.fillRect(builder, matrix4f, x, y, w, h, color1, color2, color3, color4);

        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());

        this.context.draw();
    }

    /**
     * A rectangle cut along its top-left to bottom-right diagonal, a color to each half.
     * A color with an alpha channel is shown this way — its opaque half beside its real one,
     * both over a checkboard — so how transparent it is reads at a glance.
     */
    public void splitBox(float x1, float y1, float x2, float y2, int topLeft, int bottomRight)
    {
        this.flushBatch();

        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);

        builder.vertex(matrix4f, x1, y1, 0F).color(topLeft).next();
        builder.vertex(matrix4f, x1, y2, 0F).color(topLeft).next();
        builder.vertex(matrix4f, x2, y1, 0F).color(topLeft).next();
        builder.vertex(matrix4f, x2, y1, 0F).color(bottomRight).next();
        builder.vertex(matrix4f, x1, y2, 0F).color(bottomRight).next();
        builder.vertex(matrix4f, x2, y2, 0F).color(bottomRight).next();

        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());

        this.context.draw();
    }

    public void fillRect(BufferBuilder builder, Matrix4f matrix4f, float x, float y, float w, float h, int color1, int color2, int color3, int color4)
    {
        /* c1 ---- c2
         * |        |
         * c3 ---- c4 */
        builder.vertex(matrix4f, x, y, 0).color(color1).next();
        builder.vertex(matrix4f, x, y + h, 0).color(color3).next();
        builder.vertex(matrix4f, x + w, y + h, 0).color(color4).next();
        builder.vertex(matrix4f, x + w, y, 0).color(color2).next();
    }

    private void fillSolidCornerUvRect(BufferBuilder builder, Matrix4f matrix4f, float x, float y, float w, float h, int color1, int color2, int color3, int color4)
    {
        /* Emit 2 CCW triangles (matching fillRect vertex colors) sampling UV (1, 1) opaque white texel. */
        float x2 = x + w;
        float y2 = y + h;

        builder.vertex(matrix4f, x, y, 0F).texture(1F, 1F).color(color1).next();
        builder.vertex(matrix4f, x, y2, 0F).texture(1F, 1F).color(color3).next();
        builder.vertex(matrix4f, x2, y2, 0F).texture(1F, 1F).color(color4).next();
        builder.vertex(matrix4f, x, y, 0F).texture(1F, 1F).color(color1).next();
        builder.vertex(matrix4f, x2, y2, 0F).texture(1F, 1F).color(color4).next();
        builder.vertex(matrix4f, x2, y, 0F).texture(1F, 1F).color(color2).next();
    }

    public void surfaceBox(int x1, int y1, int x2, int y2, int fill, boolean shadow, boolean border)
    {
        if (border)
        {
            this.box(x1, y1, x2, y2, Colors.A100);

            x1++;
            y1++;
            x2--;
            y2--;
        }

        this.box(x1, y1, x2, y2, fill);

        /* Highlight and shadow are separate settings: the lit edges are the loud
         * half of the old bevel, so they're off by default and weaker than they
         * were — about six steps of the surface ramp instead of thirteen. */
        if (BBSSettings.interfaceHighlights.get())
        {
            int light = Colors.lerp(fill, Colors.WHITE, HIGHLIGHT_STRENGTH);

            this.box(x1, y1, x2, y1 + 1, light);
            this.box(x1, y1, x1 + 1, y2, light);
        }

        if (shadow && BBSSettings.interfaceShadows.get())
        {
            this.box(x1, y2 - 2, x2, y2, Colors.lerp(fill, Colors.A100, 0.4F));
        }
    }

    /**
     * A soft glow radiating out of a rectangle, with the rectangle itself filled
     * by the opaque colour. Every glow in the interface comes through here, so
     * the one toggle that turns them off is read here rather than at each
     * caller: every caller paints its own background over this rectangle right
     * after, which is what makes skipping the whole thing safe.
     */
    public void dropShadow(int left, int top, int right, int bottom, int offset, int opaque, int shadow)
    {
        if (!BBSSettings.hasInterfaceGlow())
        {
            return;
        }

        if (this.drawSdfRoundedRect(left, top, right - left, bottom - top, 4F, 0F, Math.max(1F, (float) offset), opaque))
        {
            return;
        }

        this.flushBatch();

        left -= offset;
        top -= offset;
        right += offset;
        bottom += offset;

        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        builder.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

        /* Draw opaque part */
        builder.vertex(matrix4f, left + offset, top + offset, 0).color(opaque).next();
        builder.vertex(matrix4f,left + offset, bottom - offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right - offset, bottom - offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right - offset, top + offset, 0).color(opaque).next();

        /* Draw top shadow */
        builder.vertex(matrix4f, left, top, 0).color(shadow).next();
        builder.vertex(matrix4f,left + offset, top + offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right - offset, top + offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right, top, 0).color(shadow).next();

        /* Draw bottom shadow */
        builder.vertex(matrix4f, left + offset, bottom - offset, 0).color(opaque).next();
        builder.vertex(matrix4f,left, bottom, 0).color(shadow).next();
        builder.vertex(matrix4f, right, bottom, 0).color(shadow).next();
        builder.vertex(matrix4f, right - offset, bottom - offset, 0).color(opaque).next();

        /* Draw left shadow */
        builder.vertex(matrix4f, left, top, 0).color(shadow).next();
        builder.vertex(matrix4f, left, bottom, 0).color(shadow).next();
        builder.vertex(matrix4f, left + offset, bottom - offset, 0).color(opaque).next();
        builder.vertex(matrix4f,left + offset, top + offset, 0).color(opaque).next();

        /* Draw right shadow */
        builder.vertex(matrix4f, right - offset, top + offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right - offset, bottom - offset, 0).color(opaque).next();
        builder.vertex(matrix4f, right, bottom, 0).color(shadow).next();
        builder.vertex(matrix4f,right, top, 0).color(shadow).next();

        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());
    }

    /* Gradients */

    /**
     * Draw a selection highlight over an area: a solid bar of the primary color along the
     * {@code edge}, fading into a gradient towards the opposite side. This is what marks the
     * chosen tab, mode or tool everywhere in the UI.
     */
    public void highlight(Area area, Direction edge)
    {
        this.highlight(area, edge, BBSSettings.primaryColor.get());
    }

    /**
     * The same mark in a colour of its own — what a destructive button wears, so that "this one
     * is not like the others" is said the same way as "this one is the active one".
     */
    public void highlight(Area area, Direction edge, int color)
    {
        int bar = Colors.A100 | color;
        int near = Colors.A75 | color;
        int far = color;
        int t = 2;

        switch (edge)
        {
            case TOP:
                this.box(area.x, area.y, area.ex(), area.y + t, bar);
                this.gradientVBox(area.x, area.y + t, area.ex(), area.ey(), near, far);
                break;
            case BOTTOM:
                this.box(area.x, area.ey() - t, area.ex(), area.ey(), bar);
                this.gradientVBox(area.x, area.y, area.ex(), area.ey() - t, far, near);
                break;
            case LEFT:
                this.box(area.x, area.y, area.x + t, area.ey(), bar);
                this.gradientHBox(area.x + t, area.y, area.ex(), area.ey(), near, far);
                break;
            case RIGHT:
                this.box(area.ex() - t, area.y, area.ex(), area.ey(), bar);
                this.gradientHBox(area.x, area.y, area.ex() - t, area.ey(), far, near);
                break;
        }
    }

    public void gradientHBox(float x1, float y1, float x2, float y2, int leftColor, int rightColor)
    {
        this.box(x1, y1, x2 - x1, y2 - y1, leftColor, rightColor, leftColor, rightColor);
    }

    public void gradientVBox(float x1, float y1, float x2, float y2, int topColor, int bottomColor)
    {
        this.box(x1, y1, x2 - x1, y2 - y1, topColor, topColor, bottomColor, bottomColor);
    }

    public void dropCircleShadow(int x, int y, int radius, int segments, int opaque, int shadow)
    {
        this.flushBatch();

        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        builder.begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
        builder.vertex(matrix4f, x, y, 0F).color(opaque).next();

        for (int i = 0; i <= segments; i ++)
        {
            double a = i / (double) segments * Math.PI * 2 - Math.PI / 2;

            builder.vertex(matrix4f, (float) (x - Math.cos(a) * radius), (float) (y + Math.sin(a) * radius), 0F).color(shadow).next();
        }
    }

    public void dropCircleShadow(int x, int y, int radius, int offset, int segments, int opaque, int shadow)
    {
        if (offset >= radius)
        {
            this.dropCircleShadow(x, y, radius, segments, opaque, shadow);

            return;
        }

        this.flushBatch();

        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();

        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);

        /* Draw opaque base */
        builder.begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
        builder.vertex(matrix4f, x, y, 0F).color(opaque).next();

        for (int i = 0; i <= segments; i ++)
        {
            double a = i / (double) segments * Math.PI * 2 - Math.PI / 2;

            builder.vertex(matrix4f, (int) (x - Math.cos(a) * offset), (int) (y + Math.sin(a) * offset), 0F).color(opaque).next();
        }

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());

        /* Draw outer shadow */
        builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR);

        for (int i = 0; i < segments; i ++)
        {
            double alpha1 = i / (double) segments * Math.PI * 2 - Math.PI / 2;
            double alpha2 = (i + 1) / (double) segments * Math.PI * 2 - Math.PI / 2;

            builder.vertex(matrix4f, (float) (x - Math.cos(alpha2) * offset), (float) (y + Math.sin(alpha2) * offset), 0F).color(opaque).next();
            builder.vertex(matrix4f, (float) (x - Math.cos(alpha1) * offset), (float) (y + Math.sin(alpha1) * offset), 0F).color(opaque).next();
            builder.vertex(matrix4f, (float) (x - Math.cos(alpha1) * radius), (float) (y + Math.sin(alpha1) * radius), 0F).color(shadow).next();
            builder.vertex(matrix4f, (float) (x - Math.cos(alpha2) * offset), (float) (y + Math.sin(alpha2) * offset), 0F).color(opaque).next();
            builder.vertex(matrix4f, (float) (x - Math.cos(alpha1) * radius), (float) (y + Math.sin(alpha1) * radius), 0F).color(shadow).next();
            builder.vertex(matrix4f, (float) (x - Math.cos(alpha2) * radius), (float) (y + Math.sin(alpha2) * radius), 0F).color(shadow).next();
        }

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());
    }

    /* Outline methods */

    public void outlineCenter(float x, float y, float offset, int color)
    {
        this.outlineCenter(x, y, offset, color, 1);
    }

    public void outlineCenter(float x, float y, float offset, int color, int border)
    {
        this.outline(x - offset, y - offset, x + offset, y + offset, color, border);
    }

    public void outline(float x1, float y1, float x2, float y2, int color)
    {
        this.outline(x1, y1, x2, y2, color, 1);
    }

    /**
     * Draw rectangle outline with given border.
     */
    public void outline(float x1, float y1, float x2, float y2, int color, int border)
    {
        this.box(x1, y1, x1 + border, y2, color);
        this.box(x2 - border, y1, x2, y2, color);
        this.box(x1 + border, y1, x2 - border, y1 + border, color);
        this.box(x1 + border, y2 - border, x2 - border, y2, color);
    }

    /* Icon */

    /** White foreground (text/icons) is drawn in the text colour, see {@link BBSSettings#foregroundColor()}; other colours pass through. */
    private static int foreground(int color)
    {
        return (color & Colors.RGB) == Colors.RGB ? (color & Colors.A100) | BBSSettings.foregroundColor() : color;
    }

    /**
     * Icons go further than text: a neutral grey is the text colour dimmed by as
     * much as the grey is darker than white, which is how hovered, pressed and
     * disabled icons are told apart. It dims towards black on dark surfaces and
     * towards white on light ones, so it keeps reading as dimming in both, and a
     * dark interface with white text draws exactly the greys it always did.
     * Tinted colours pass through.
     */
    private static int iconForeground(int color)
    {
        int value = color & 0xff;

        if (((color >> 16) & 0xff) != value || ((color >> 8) & 0xff) != value)
        {
            return color;
        }

        int foreground = BBSSettings.foregroundColor();
        int target = BBSSettings.lightSurfaces() ? 0xff : 0;
        int rgb = 0;

        for (int shift = 16; shift >= 0; shift -= 8)
        {
            int channel = (foreground >> shift) & 0xff;

            rgb |= (target + (channel - target) * value / 255) << shift;
        }

        return (color & Colors.A100) | rgb;
    }

    public void icon(Icon icon, float x, float y)
    {
        this.icon(icon, Colors.WHITE, x, y);
    }

    public void icon(Icon icon, int color, float x, float y)
    {
        this.icon(icon, color, x, y, 0F, 0F);
    }

    public void icon(Icon icon, float x, float y, float ax, float ay)
    {
        this.icon(icon, Colors.WHITE, x, y, ax, ay);
    }

    private static ShaderProgram cachedSdfShader;
    private static net.minecraft.client.gl.GlUniform cachedSdfSize;
    private static net.minecraft.client.gl.GlUniform cachedSdfRadius;
    private static net.minecraft.client.gl.GlUniform cachedSdfBorder;
    private static net.minecraft.client.gl.GlUniform cachedSdfFeather;

    /**
     * Draw an analytical GPU SDF rounded rectangle (fill, border, or feathered shadow).
     * Returns false if the shader is unavailable so callers can fall back cleanly.
     */
    public boolean drawSdfRoundedRect(float x, float y, float w, float h, float radius, float borderWidth, float feather, int color)
    {
        ShaderProgram shader = BBSShaders.getRoundedRectProgram();

        if (shader == null || w <= 0F || h <= 0F)
        {
            return false;
        }

        this.flushBatch();

        if (shader != cachedSdfShader)
        {
            cachedSdfShader = shader;
            cachedSdfSize = shader.getUniform("RectSize");
            cachedSdfRadius = shader.getUniform("CornerRadius");
            cachedSdfBorder = shader.getUniform("BorderWidth");
            cachedSdfFeather = shader.getUniform("Feather");
        }

        float pad = feather > 0F ? feather : 0F;
        float x1 = x - pad;
        float y1 = y - pad;
        float x2 = x + w + pad;
        float y2 = y + h + pad;

        Matrix4f matrix4f = this.context.getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        if (cachedSdfSize != null) cachedSdfSize.set(w, h);
        if (cachedSdfRadius != null) cachedSdfRadius.set(radius);
        if (cachedSdfBorder != null) cachedSdfBorder.set(borderWidth);
        if (cachedSdfFeather != null) cachedSdfFeather.set(feather);

        RenderSystem.setShader(BBSShaders::getRoundedRectProgram);

        builder.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        builder.vertex(matrix4f, x1, y2, 0F).texture(-pad, h + pad).color(color).next();
        builder.vertex(matrix4f, x2, y2, 0F).texture(w + pad, h + pad).color(color).next();
        builder.vertex(matrix4f, x2, y1, 0F).texture(w + pad, -pad).color(color).next();
        builder.vertex(matrix4f, x1, y1, 0F).texture(-pad, -pad).color(color).next();

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());

        return true;
    }

    private static void ensureSmoothIconMipmaps(Texture texture)
    {
        if (texture == null || texture.id <= 0 || (BBSSettings.uiSmoothIcons != null && !BBSSettings.uiSmoothIcons.get()))
        {
            return;
        }

        if (!texture.isMipmap())
        {
            texture.bind();
            texture.setFilter(org.lwjgl.opengl.GL11.GL_LINEAR);
            texture.generateMipmap();
            texture.setParameter(org.lwjgl.opengl.GL30.GL_TEXTURE_MAX_LEVEL, 4);
            texture.setParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR_MIPMAP_LINEAR);
            texture.setParameter(org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
            texture.unbind();
        }
    }

    public void icon(Icon icon, int color, float x, float y, float ax, float ay)
    {
        if (icon.texture == null)
        {
            return;
        }

        color = iconForeground(color);

        x -= icon.w * ax;
        y -= icon.h * ay;

        Texture texture;

        if (this.cachedIconLink == icon.texture && this.cachedIconTexture != null && this.cachedIconTexture.id > 0)
        {
            texture = this.cachedIconTexture;
        }
        else
        {
            texture = BBSModClient.getTextures().getTexture(icon.texture);
            ensureSmoothIconMipmaps(texture);
            this.cachedIconLink = icon.texture;
            this.cachedIconTexture = texture;
        }

        this.texturedBox(texture, color, x, y, icon.w, icon.h, icon.x, icon.y, icon.x + icon.w, icon.y + icon.h, icon.textureW, icon.textureH);
    }

    /**
     * An icon scaled to a square of {@code size}, for the few places where an icon stands in
     * for a picture and grows with its cell (a folder in a texture grid). Buttons never come
     * through here — their icons keep their own size.
     */
    public void scaledIcon(Icon icon, int color, float x, float y, float size)
    {
        if (icon.texture == null)
        {
            return;
        }

        color = iconForeground(color);

        Texture texture = BBSModClient.getTextures().getTexture(icon.texture);

        ensureSmoothIconMipmaps(texture);

        this.texturedBox(texture, color, x, y, size, size, icon.x, icon.y, icon.x + icon.w, icon.y + icon.h, icon.textureW, icon.textureH);
    }

    public void iconArea(Icon icon, float x, float y, float w, float h)
    {
        this.iconArea(icon, Colors.WHITE, x, y, w, h);
    }

    public void iconArea(Icon icon, int color, float x, float y, float w, float h)
    {
        color = iconForeground(color);

        this.texturedArea(BBSModClient.getTextures().getTexture(icon.texture), color, x, y, w, h, icon.x, icon.y, icon.w, icon.h, icon.textureW, icon.textureH);
    }

    public void outlinedIcon(Icon icon, float x, float y, float ax, float ay)
    {
        this.outlinedIcon(icon, x, y, Colors.WHITE, ax, ay);
    }

    /**
     * Draw an icon with a black outline.
     */
    public void outlinedIcon(Icon icon, float x, float y, int color, float ax, float ay)
    {
        this.icon(icon, Colors.A100, x - 1, y, ax, ay);
        this.icon(icon, Colors.A100, x + 1, y, ax, ay);
        this.icon(icon, Colors.A100, x, y - 1, ax, ay);
        this.icon(icon, Colors.A100, x, y + 1, ax, ay);
        this.icon(icon, color, x, y, ax, ay);
    }

    /* Textured box */

    public void fullTexturedBox(Texture texture, float x, float y, float w, float h)
    {
        this.fullTexturedBox(texture, Colors.WHITE, x, y, w, h);
    }

    public void fullTexturedBox(Texture texture, int color, float x, float y, float w, float h)
    {
        this.texturedBox(texture, color, x, y, w, h, 0, 0, w, h, (int) w, (int) h);
    }

    public void texturedBox(Texture texture, int color, float x, float y, float w, float h, float u1, float v1, float u2, float v2)
    {
        this.texturedBox(texture, color, x, y, w, h, u1, v1, u2, v2, texture.width, texture.height);
    }

    public void texturedBox(Texture texture, int color, float x, float y, float w, float h, float u, float v)
    {
        this.texturedBox(texture, color, x, y, w, h, u, v, u + w, v + h, texture.width, texture.height);
    }

    public void texturedBox(Texture texture, int color, float x, float y, float w, float h, float u1, float v1, float u2, float v2, int textureW, int textureH)
    {
        this.texturedBox(texturedProgram(texture), texture.id, color, x, y, w, h, u1, v1, u2, v2, textureW, textureH);
    }

    public void texturedBox(int texture, int color, float x, float y, float w, float h, float u1, float v1, float u2, float v2, int textureW, int textureH)
    {
        this.texturedBox(texturedProgram(), texture, color, x, y, w, h, u1, v1, u2, v2, textureW, textureH);
    }

    public void texturedBox(Supplier<ShaderProgram> shader, int texture, int color, float x, float y, float w, float h, float u1, float v1, float u2, float v2, int textureW, int textureH)
    {
        Matrix4f matrix = this.context.getMatrices().peek().getPositionMatrix();

        if (this.batchDepth > 0)
        {
            ShaderProgram program = shader.get();

            if (program != null)
            {
                if (this.hasPendingContextText)
                {
                    this.flushPendingContextText();
                }

                if (batchOwner != this || batchMode != BatchMode.TEXTURED || batchTextureId != texture || batchShader != program)
                {
                    if (batchOwner != null)
                    {
                        batchOwner.flushBatch();
                    }

                    if (batchBuilder == null)
                    {
                        batchBuilder = new BufferBuilder(262144);
                    }

                    batchBuilder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);
                    batchOwner = this;
                    batchMode = BatchMode.TEXTURED;
                    batchTextureId = texture;
                    batchShader = program;
                    batchSolidCornerUv = false;
                }

                this.fillTexturedBox(batchBuilder, matrix, color, x, y, w, h, u1, v1, u2, v2, textureW, textureH);

                return;
            }
        }

        this.flushBatch();

        RenderSystem.setShaderTexture(0, texture);

        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        RenderSystem.enableBlend();
        RenderSystem.setShader(shader);

        builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);
        this.fillTexturedBox(builder, matrix, color, x, y, w, h, u1, v1, u2, v2, textureW, textureH);

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());
    }

    private void fillTexturedBox(BufferBuilder builder, Matrix4f matrix, int color, float x, float y, float w, float h, float u1, float v1, float u2, float v2, int textureW, int textureH)
    {
        builder.vertex(matrix, x, y + h, 0F).texture(u1 / (float) textureW, v2 / (float) textureH).color(color).next();
        builder.vertex(matrix, x + w, y + h, 0F).texture(u2 / (float) textureW, v2 / (float) textureH).color(color).next();
        builder.vertex(matrix, x + w, y, 0F).texture(u2 / (float) textureW, v1 / (float) textureH).color(color).next();
        builder.vertex(matrix, x, y + h, 0F).texture(u1 / (float) textureW, v2 / (float) textureH).color(color).next();
        builder.vertex(matrix, x + w, y, 0F).texture(u2 / (float) textureW, v1 / (float) textureH).color(color).next();
        builder.vertex(matrix, x, y, 0F).texture(u1 / (float) textureW, v1 / (float) textureH).color(color).next();
    }

    /* Repeatable textured box */

    public void texturedArea(Texture texture, int color, float x, float y, float w, float h, float u, float v, float tileW, float tileH, int tw, int th)
    {
        this.flushBatch();

        int countX = (int) (((w - 1) / tileW) + 1);
        int countY = (int) (((h - 1) / tileH) + 1);
        float fillerX = w - (countX - 1) * tileW;
        float fillerY = h - (countY - 1) * tileH;

        Matrix4f matrix = this.context.getMatrices().peek().getPositionMatrix();
        BufferBuilder builder = Tessellator.getInstance().getBuffer();

        RenderSystem.enableBlend();
        RenderSystem.setShader(texturedProgram(texture));
        RenderSystem.setShaderTexture(0, texture.id);

        builder.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_TEXTURE_COLOR);

        for (int i = 0, c = countX * countY; i < c; i ++)
        {
            float ix = i % countX;
            float iy = i / countX;
            float xx = x + ix * tileW;
            float yy = y + iy * tileH;
            float xw = ix == countX - 1 ? fillerX : tileW;
            float yh = iy == countY - 1 ? fillerY : tileH;

            this.fillTexturedBox(builder, matrix, color, xx, yy, xw, yh, u, v, u + xw, v + yh, tw, th);
        }

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);
        BufferRenderer.drawWithGlobalProgram(builder.end());
    }

    /* Text with default font */

    public void text(String label, float x, float y, int color)
    {
        this.text(label, x, y, color, false);
    }

    public void text(String label, float x, float y)
    {
        this.text(label, x, y, Colors.WHITE, false);
    }

    public void textShadow(String label, float x, float y)
    {
        this.text(label, x, y, Colors.WHITE, true);
    }

    public void textShadow(String label, float x, float y, int color)
    {
        this.text(label, x, y, color, true);
    }

    public void text(String label, float x, float y, int color, boolean shadow)
    {
        if (BBSSettings.lightSurfaces())
        {
            shadow = false;
        }

        color = foreground(color);

        this.drawTextDirect(label, x, y, color, shadow);
    }

    /** Actual text draw (theming is applied by the public text() before calling this). */
    private void drawTextDirect(String label, float x, float y, int color, boolean shadow)
    {
        if (label == null || label.isEmpty())
        {
            return;
        }

        if (Colors.getA(color) <= 0F)
        {
            color = Colors.opaque(color);
        }

        boolean drawShadow = shadow && (BBSSettings.uiTextShadow == null || BBSSettings.uiTextShadow.get());
        FontRenderer activeFont = this.getFont();

        if (this.batchDepth > 0)
        {
            if (activeFont.hasNativeRenderer())
            {
                activeFont.drawNativeBatched(this.context.getMatrices(), label, x, y, color, drawShadow, this.nativeTextSink);

                return;
            }
            else
            {
                if (batchOwner != null)
                {
                    batchOwner.flushBatch();
                }

                this.context.drawText(activeFont.getRenderer(), label, (int) x, (int) y, color, drawShadow);
                this.hasPendingContextText = true;

                return;
            }
        }

        this.flushBatch();

        BBSProfiler.count(BBSProfiler.Section.UI_DRAW_CALLS);

        if (activeFont.hasNativeRenderer())
        {
            activeFont.drawNative(this.context.getMatrices(), label, x, y, color, drawShadow);
        }
        else
        {
            this.context.drawText(activeFont.getRenderer(), label, (int) x, (int) y, color, drawShadow);
            this.context.draw();
        }

        RenderSystem.depthFunc(GL11.GL_ALWAYS);
    }

    /* Text helpers */

    public int wallText(String text, int x, int y, int color, int width)
    {
        return this.wallText(text, x, y, color, width, 12);
    }

    public int wallText(String text, int x, int y, int color, int width, int lineHeight)
    {
        return this.wallText(text, x, y, color, width, lineHeight, 0F, 0F);
    }

    public int wallText(String text, int x, int y, int color, int width, int lineHeight, float ax, float ay)
    {
        return wallText(text, x, y, color, width, lineHeight, ax, ay, true);
    }

    public int wallText(String text, int x, int y, int color, int width, int lineHeight, float ax, float ay, boolean shadow)
    {
        List<String> list = this.font.wrap(text, width);
        int h = (lineHeight * (list.size() - 1)) + this.font.getHeight();

        y -= h * ay;

        for (String string : list)
        {
            this.text(string.toString(), (int) (x + (width - this.font.getWidth(string)) * ax), y, color, shadow);

            y += lineHeight;
        }

        return h;
    }

    public void textCard(String text, float x, float y)
    {
        this.textCard(text, x, y, Colors.WHITE, Colors.A50);
    }

    /**
     * In this context, text card is a text with some background behind it
     */
    public void textCard(String text, float x, float y, int color, int background)
    {
        this.textCard(text, x, y, color, background, 3);
    }

    public void textCard(String text, float x, float y, int color, int background, float offset)
    {
        this.textCard(text, x, y, color, background, offset, true);
    }

    public void textCard(String text, float x, float y, int color, int background, float offset, boolean shadow)
    {
        int a = background >> 24 & 0xff;

        if (a != 0)
        {
            if (BBSSettings.lightSurfaces() && (background & 0xFFFFFF) == 0)
            {
                background = (background & 0xFF000000) | 0xFFFFFF;
            }

            this.box(x - offset, y - offset, x + this.font.getWidth(text) + offset - 1, y + this.font.getHeight() + offset, background);
        }

        this.text(text, x, y, color, shadow);
    }

    public void flush()
    {
        this.flushBatch();
        this.context.draw();
    }
}