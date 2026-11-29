package mchorse.bbs_mod.ui.film;

import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.client.BBSRendering;
import mchorse.bbs_mod.graphics.texture.Texture;
import mchorse.bbs_mod.settings.values.numeric.ValueBoolean;
import mchorse.bbs_mod.ui.UIKeys;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIMessageOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.context.ContextAction;
import mchorse.bbs_mod.ui.utils.context.ContextMenuManager;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import mchorse.bbs_mod.utils.Direction;
import mchorse.bbs_mod.utils.VideoExportSettings;
import mchorse.bbs_mod.utils.colors.Colors;
import mchorse.bbs_mod.utils.iris.IrisShaderPacks;
import mchorse.bbs_mod.utils.iris.ShaderOptions;
import mchorse.bbs_mod.utils.joml.Vectors;
import net.fabricmc.loader.api.FabricLoader;
import org.joml.Vector2i;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The world as BBS renders it for a recording, shown in an editor: the render fitted to its own
 * proportions in the middle of the element (the viewport), the framing guides over it, a bar of
 * icons along its bottom, and the frame's corners to put text in ({@link PreviewHud}).
 *
 * <p>It also decides how big the world is rendered while it is on screen ({@link #applySize()}),
 * by the preview size settings: at the export's size, at a size of the user's, or at its own
 * size on screen.
 *
 * <p>The film editor's preview builds on it ({@link UIFilmPreview}) with the film's tools.
 */
public class UIWorldPreview extends UIElement
{
    private static final int SIZE_MODE_EXPORT = 0;
    private static final int SIZE_MODE_CUSTOM = 1;
    private static final int SIZE_MODE_AUTO = 2;

    public UIElement icons;

    private final Map<UIIcon, ValueBoolean> iconSettings = new LinkedHashMap<>();

    /** Whether the icon bar is currently shown - see {@link #updateIconsVisibility(UIContext)} */
    protected boolean iconsVisible = true;
    private int iconsPosition = -1;
    private int iconsSize = -1;

    /** Everything drawn over the frame goes through here - see {@link PreviewHud}. */
    protected final PreviewHud hud = new PreviewHud();

    /** The export's frame inside the viewport, see {@link #getExportFrame(Area)}. */
    private final Area exportFrame = new Area();

    /** Whether the bands were on last frame, to give the render its size when they switch. */
    private boolean exportBands;

    /**
     * Sets the world render to the size of the given export settings, rounded up to even sides.
     * Used when a recording starts, and in the film editor's full screen preview (F1).
     */
    public static void applyExportSize(VideoExportSettings settings)
    {
        int w = Math.max(2, settings.width());
        int h = Math.max(2, settings.height());

        if (w % 2 != 0) w++;
        if (h % 2 != 0) h++;

        BBSRendering.setCustomSize(true, w, h);
    }

    public UIWorldPreview()
    {
        this.icons = UI.row(0, 0);
        this.icons.row().resize();
        this.icons.relative(this).x(0.5F).y(1F).anchor(0.5F, 1F);

        this.add(this.icons);
    }

    /**
     * Puts an icon on the bar, shown while the given setting is on.
     */
    public void addIcon(UIIcon icon, ValueBoolean setting)
    {
        this.iconSettings.put(icon, setting);
        icon.setVisible(setting.get());
        this.icons.add(icon);
    }

    /**
     * Puts every icon of the bar into a menu, hidden ones too, so a button taken off the bar in
     * the settings is still a right click away. A row does what a left click on its icon does
     * and is lit while the icon is; a right click on it opens the icon's own menu.
     *
     * @param separate whether a line parts these rows from the ones already in the menu
     */
    public void addIconActions(ContextMenuManager menu, boolean separate)
    {
        if (!this.canShowIcons())
        {
            return;
        }

        boolean first = true;

        for (UIIcon icon : this.icons.getChildren(UIIcon.class))
        {
            if (!icon.isEnabled() || icon.tooltip == null)
            {
                continue;
            }

            ContextAction action = menu.action(icon.getIcon(), icon.tooltip.getLabel(), icon.isHighlighted(), () ->
            {
                if (icon.callback != null)
                {
                    icon.callback.accept(icon);
                }
            });

            action.submenu(() -> icon.createContextMenu(this.getContext()));

            if (first && separate)
            {
                action.separated();
            }

            first = false;
        }
    }

    public boolean isIconBarVisible()
    {
        return this.iconsVisible;
    }

    /**
     * The icon that switches the shader pack on and off (Iris), lit while shaders are on.
     */
    protected UIIcon createShadersIcon()
    {
        boolean iris = FabricLoader.getInstance().isModLoaded("iris");
        UIIcon shaders = new UIIcon(Icons.SUN, (b) -> this.toggleShaders());

        shaders.highlight(BBSRendering::isIrisShadersEnabled, Direction.BOTTOM);
        shaders.tooltip(iris ? UIKeys.FILM_TOGGLE_SHADERS : UIKeys.UTILITY_IRIS_REQUIRED);
        shaders.setEnabled(iris);

        return shaders;
    }

    /**
     * Global ON/OFF toggle icon for the Realistic Biomes 1.3 Fabric mod (left-click: toggle, right-click: settings).
     */
    protected UIIcon createRealisticBiomesIcon()
    {
        if (!mchorse.bbs_mod.utils.RealisticBiomesBridge.isLoaded())
        {
            return null;
        }

        UIIcon icon = new UIIcon(Icons.TREE, (b) -> mchorse.bbs_mod.utils.RealisticBiomesBridge.toggleEnabled());

        icon.highlight(mchorse.bbs_mod.utils.RealisticBiomesBridge::isEnabled, Direction.BOTTOM);
        icon.tooltip(mchorse.bbs_mod.l10n.keys.IKey.constant("Realistic Biomes (Left-click: Toggle, Right-click: Settings)"));
        icon.context((menu) ->
        {
            menu.action(Icons.TREE, mchorse.bbs_mod.l10n.keys.IKey.constant("Realistic Biomes Enabled"), mchorse.bbs_mod.utils.RealisticBiomesBridge.isEnabled(), mchorse.bbs_mod.utils.RealisticBiomesBridge::toggleEnabled);
            menu.action(Icons.GEAR, mchorse.bbs_mod.l10n.keys.IKey.constant("Realistic Biomes Settings..."), mchorse.bbs_mod.utils.RealisticBiomesBridge::openSettings);
        });

        return icon;
    }

    protected void toggleShaders()
    {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return;

        UIContext context = this.getContext();

        ShaderOptions.reload(() ->
        {
            if (!IrisShaderPacks.toggle())
            {
                UIOverlay.addOverlay(context, new UIMessageOverlayPanel(UIKeys.FILM_TOGGLE_SHADERS, UIKeys.FILM_SELECT_SHADER));
            }
        }, () -> UIOverlay.addOverlay(context, new UIMessageOverlayPanel(UIKeys.GENERAL_ERROR, UIKeys.UTILITY_SHADER_ERROR)));
    }

    /**
     * The export the preview frames: in the export size mode the world renders at its size,
     * otherwise its frame is marked by bands while the preview {@link #isFramingExport() frames
     * the export}.
     */
    protected VideoExportSettings getExportSettings()
    {
        return VideoExportSettings.global();
    }

    /**
     * Whether the preview marks the export's frame when it renders at a size of its own (the
     * film editor with a film open, the sequence editor).
     */
    protected boolean isFramingExport()
    {
        return false;
    }

    /**
     * Whether the export's frame is marked inside the render by bands: while the preview
     * {@link #isFramingExport() frames the export}, unless the render already is the export's
     * size (the export size mode).
     */
    protected boolean isShowingExportBands()
    {
        return BBSSettings.editorPreviewSizeMode.get() != SIZE_MODE_EXPORT
            && this.isFramingExport();
    }

    /**
     * Whether the render's size must stay as it is: a recording or a screenshot owns it.
     */
    protected boolean isSizeLocked()
    {
        return BBSRendering.isHoldingExportFrame();
    }

    /**
     * Whether the icon bar may show at all (nothing on it can be used during an export).
     */
    protected boolean canShowIcons()
    {
        return true;
    }

    /**
     * Sets how big the world is rendered, by the preview size settings. Called when the preview
     * is laid out or resized, when what it frames changes, and once a recording or a screenshot
     * gives the size back.
     */
    public void applySize()
    {
        if (this.isSizeLocked() || this.getContext() == null || !this.canBeSeen())
        {
            return;
        }

        int w;
        int h;
        int mode = BBSSettings.editorPreviewSizeMode.get();

        if (mode == SIZE_MODE_EXPORT)
        {
            VideoExportSettings export = this.getExportSettings();

            w = Math.max(2, export.width());
            h = Math.max(2, export.height());
        }
        else if (mode == SIZE_MODE_CUSTOM)
        {
            w = Math.max(2, BBSSettings.editorPreviewCustomWidth.get());
            h = Math.max(2, BBSSettings.editorPreviewCustomHeight.get());
        }
        else
        {
            float scale = BBSSettings.editorPreviewResolutionScale.get();

            w = Math.max(2, (int) (this.area.w * scale));
            h = Math.max(2, (int) (this.area.h * scale));
        }

        if (w % 2 != 0) w++;
        if (h % 2 != 0) h++;

        if (w != BBSRendering.getVideoWidth() || h != BBSRendering.getVideoHeight())
        {
            BBSRendering.setCustomSize(true, w, h);
        }
    }

    /**
     * Where the render is drawn: as big as fits into the element at the render's proportions,
     * in its middle.
     */
    public Area getViewport()
    {
        int width = BBSRendering.getVideoWidth();
        int height = BBSRendering.getVideoHeight();
        Vector2i size = Vectors.resize(width / (float) height, this.area.w, this.area.h);
        Area area = new Area();

        area.setSize(size.x, size.y);
        area.setPos(this.area.mx() - area.w / 2, this.area.my() - area.h / 2);

        return area;
    }

    /**
     * The export's frame inside the given viewport: as big as fits at the export's proportions,
     * in its middle, while the {@link #isShowingExportBands() bands} are up, the viewport itself
     * otherwise. The guides are drawn in it.
     */
    public Area getExportFrame(Area viewport)
    {
        this.exportFrame.copy(viewport);

        if (this.isShowingExportBands() && !this.isSizeLocked())
        {
            VideoExportSettings export = this.getExportSettings();
            float aspect = Math.max(2, export.width()) / (float) Math.max(2, export.height());
            Vector2i size = Vectors.resize(aspect, viewport.w, viewport.h);

            this.exportFrame.setSize(size.x, size.y);
            this.exportFrame.setPos(viewport.mx() - size.x / 2, viewport.my() - size.y / 2);
        }

        return this.exportFrame;
    }

    /**
     * Keeps the render's size and the camera in step with the bands: switching them on or off
     * (a film opened or closed, the size mode changed) resizes the render, and while they are up
     * the world is told the frame's proportions so the camera widens to them
     * ({@link BBSRendering#getExportFrameFovScale()}). Called every frame the preview is drawn.
     */
    protected void updateExportBands()
    {
        boolean bands = this.isShowingExportBands();

        if (bands != this.exportBands)
        {
            this.exportBands = bands;
            this.applySize();
        }

        float aspect = 0F;

        if (bands && !this.isSizeLocked())
        {
            VideoExportSettings export = this.getExportSettings();

            aspect = Math.max(2, export.width()) / (float) Math.max(2, export.height());
        }

        BBSRendering.setExportFrameAspect(aspect);
    }

    /**
     * Whether the mouse is over the icon bar. The bar is drawn over the frame, so nothing
     * of the scene under it (gizmo, bones, controllers) may take the click or the hover.
     */
    public boolean isOverIcons(UIContext context)
    {
        return this.icons.isVisible() && this.icons.area.isInside(context);
    }

    protected void applyIconsAnchor(int position)
    {
        if (position == 1)
        {
            this.icons.relative(this).x(0F, 6).y(0.5F, 0).anchor(0F, 0.5F);
        }
        else if (position == 2)
        {
            this.icons.relative(this).x(1F, -6).y(0.5F, 0).anchor(1F, 0.5F);
        }
        else
        {
            this.icons.relative(this).x(0.5F, 0).y(1F, -6).anchor(0.5F, 1F);
        }
    }

    protected void updateIconsLayout()
    {
        int position = BBSSettings.editorPreviewIconsPosition.get();
        int iconSize = BBSSettings.editorPreviewIconsSize != null ? BBSSettings.editorPreviewIconsSize.get() : 20;

        if (position == this.iconsPosition && iconSize == this.iconsSize)
        {
            return;
        }

        this.iconsPosition = position;
        this.iconsSize = iconSize;

        for (UIIcon icon : this.icons.getChildren(UIIcon.class))
        {
            icon.w(iconSize).h(iconSize);
        }

        if (position == 1 || position == 2)
        {
            this.icons.column(1).vertical().width(iconSize);
            this.icons.w(iconSize);
        }
        else
        {
            this.icons.row(1).resize();
            this.icons.h(iconSize);
        }

        this.applyIconsAnchor(position);
        this.icons.resize();
        this.icons.resize();
    }

    /**
     * The icon bar can be set to stay out of the way until the mouse comes over the
     * preview. A context menu opened from an icon takes the mouse out of the preview,
     * so while any menu is up the bar keeps the visibility it had when it opened.
     */
    protected void updateIconsVisibility(UIContext context)
    {
        this.updateIconsLayout();

        boolean changed = false;

        for (Map.Entry<UIIcon, ValueBoolean> entry : this.iconSettings.entrySet())
        {
            boolean visible = entry.getValue().get();

            if (entry.getKey().isVisible() != visible)
            {
                entry.getKey().setVisible(visible);
                changed = true;
            }
        }

        if (changed)
        {
            this.icons.resize();
            this.icons.resize();
        }

        if (!BBSSettings.editorPreviewIconsAutoHide.get())
        {
            this.iconsVisible = true;
        }
        else if (!context.hasContextMenu())
        {
            this.iconsVisible = this.area.isInside(context.mouseX, context.mouseY);
        }

        boolean anyIconVisible = false;
        java.util.List<mchorse.bbs_mod.ui.framework.elements.IUIElement> iconChildren = this.icons.getChildren();

        for (int i = 0, size = iconChildren.size(); i < size; i++)
        {
            if (iconChildren.get(i).isVisible())
            {
                anyIconVisible = true;

                break;
            }
        }

        this.iconsVisible &= anyIconVisible;
        this.iconsVisible &= this.canShowIcons();
        boolean wasVisible = this.icons.isVisible();

        this.icons.setVisible(this.iconsVisible);

        /* Keep Left/Right bars locked to their centered edge anchor even if a third-party UI
         * mixin (e.g. RefreshedUI's bottom-bar slide animation) rewrites icons.y(...) during
         * hide/show transitions such as video export. */
        int position = BBSSettings.editorPreviewIconsPosition.get();

        if (position == 1 || position == 2)
        {
            if (this.icons.isVisible() && (!wasVisible || Math.abs(this.icons.area.my() - this.area.my()) > 2))
            {
                this.applyIconsAnchor(position);
                this.icons.resize();
                this.icons.resize();
            }
        }
        else if (!wasVisible && this.iconsVisible)
        {
            this.applyIconsAnchor(0);
            this.icons.resize();
            this.icons.resize();
        }
    }

    @Override
    public void resize()
    {
        super.resize();
        /* Column/row resizers update icons.area.w/h after positioning, so re-apply anchor. */
        this.icons.resize();
    }

    @Override
    public void render(UIContext context)
    {
        Area area = this.getViewport();

        this.updateExportBands();
        this.renderFrame(context, area);
        this.updateIconsVisibility(context);
        this.hud.begin(area);
        this.reserveIconBar(area);
        this.renderGuides(context, area);
        this.renderIconBar(context);
        this.hud.flush(context);
        this.renderElements(context);
    }

    /** The world's render, into the viewport. */
    protected void renderFrame(UIContext context, Area area)
    {
        Texture texture = BBSRendering.getPreviewTexture();

        context.batcher.flushBatch();

        if (texture != null)
        {
            context.batcher.texturedBox(texture.id, Colors.WHITE, area.x, area.y, area.w, area.h, 0, texture.height, texture.width, 0, texture.width, texture.height);
        }
    }

    /** Keeps the frame's bottom middle free where the icon bar is up. */
    protected void reserveIconBar(Area area)
    {
        if (this.iconsVisible && BBSSettings.editorPreviewIconsPosition.get() == 0)
        {
            this.hud.reserve(PreviewHud.Anchor.BOTTOM_CENTER, area.ey() - this.icons.area.y);
        }
    }

    /**
     * The framing guides switched on in the settings: thirds, centre lines, crosshair, all in
     * the export's frame, with the bands around it while they are up.
     */
    protected void renderGuides(UIContext context, Area viewport)
    {
        Area area = this.getExportFrame(viewport);

        this.renderExportBands(context, viewport, area);

        if (BBSSettings.editorRuleOfThirds.get())
        {
            int guidesColor = BBSSettings.editorGuidesColor.get();

            context.batcher.box(area.x + area.w / 3 - 1, area.y, area.x + area.w / 3, area.y + area.h, guidesColor);
            context.batcher.box(area.x + area.w - area.w / 3, area.y, area.x + area.w - area.w / 3 + 1, area.y + area.h, guidesColor);

            context.batcher.box(area.x, area.y + area.h / 3 - 1, area.x + area.w, area.y + area.h / 3, guidesColor);
            context.batcher.box(area.x, area.y + area.h - area.h / 3, area.x + area.w, area.y + area.h - area.h / 3 + 1, guidesColor);
        }

        if (BBSSettings.editorCenterLines.get())
        {
            int guidesColor = BBSSettings.editorGuidesColor.get();
            int x = area.mx();
            int y = area.my();

            context.batcher.box(area.x, y, area.ex(), y + 1, guidesColor);
            context.batcher.box(x, area.y, x + 1, area.ey(), guidesColor);
        }

        if (BBSSettings.editorCrosshair.get())
        {
            int x = area.mx() + 1;
            int y = area.my() + 1;

            context.batcher.box(x - 4, y - 1, x + 3, y, Colors.setA(Colors.WHITE, 0.5F));
            context.batcher.box(x - 1, y - 4, x, y + 3, Colors.setA(Colors.WHITE, 0.5F));
        }
    }

    /** Shades the viewport outside the export's frame. */
    protected void renderExportBands(UIContext context, Area viewport, Area frame)
    {
        if (frame.w == viewport.w && frame.h == viewport.h)
        {
            return;
        }

        int color = Colors.setA(0, BBSSettings.editorPreviewExportBandsOpacity.get());

        if (viewport.y < frame.y) context.batcher.box(viewport.x, viewport.y, viewport.ex(), frame.y, color);
        if (frame.ey() < viewport.ey()) context.batcher.box(viewport.x, frame.ey(), viewport.ex(), viewport.ey(), color);
        if (viewport.x < frame.x) context.batcher.box(viewport.x, frame.y, frame.x, frame.ey(), color);
        if (frame.ex() < viewport.ex()) context.batcher.box(frame.ex(), frame.y, viewport.ex(), frame.ey(), color);
    }

    /** Minimalistic floating toolbar shell behind the preview icon bar. */
    protected void renderIconBar(UIContext context)
    {
        if (this.iconsVisible && this.icons.area.w > 0 && this.icons.area.h > 0)
        {
            Area a = this.icons.area;
            int pad = 2;
            int x1 = a.x - pad;
            int y1 = a.y - pad;
            int x2 = a.ex() + pad;
            int y2 = a.ey() + pad;

            boolean light = BBSSettings.lightSurfaces();
            int shadow = light ? 0x26000000 : 0x55000000;
            int bg = light ? 0xDCF2F4F8 : 0xCC111318;
            int border = light ? 0x2A000000 : 0x28FFFFFF;
            int highlight = light ? 0x44FFFFFF : 0x16FFFFFF;

            /* Subtle drop shadow */
            context.batcher.box(x1 + 1, y1 + 2, x2 + 1, y2 + 2, shadow);

            /* Main floating pill fill (1px clipped corners) */
            context.batcher.box(x1 + 1, y1, x2 - 1, y2, bg);
            context.batcher.box(x1, y1 + 1, x2, y2 - 1, bg);

            /* Crisp 1px subtle border + top sheen */
            context.batcher.box(x1 + 1, y1, x2 - 1, y1 + 1, highlight);
            context.batcher.box(x1 + 1, y2 - 1, x2 - 1, y2, border);
            context.batcher.box(x1, y1 + 1, x1 + 1, y2 - 1, border);
            context.batcher.box(x2 - 1, y1 + 1, x2, y2 - 1, border);
        }
    }

    /** The preview's own elements (the icon bar, layers put over it), kept inside it. */
    protected void renderElements(UIContext context)
    {
        context.batcher.clip(this.area, context);
        super.render(context);
        context.batcher.unclip(context);
    }
}
