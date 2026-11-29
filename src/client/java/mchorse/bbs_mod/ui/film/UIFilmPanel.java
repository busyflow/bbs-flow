package mchorse.bbs_mod.ui.film;

import com.mojang.blaze3d.systems.RenderSystem;
import mchorse.bbs_mod.film.replays.tracks.TrackId;
import mchorse.bbs_mod.BBSMod;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.actions.ActionState;
import mchorse.bbs_mod.camera.Camera;
import mchorse.bbs_mod.camera.clips.modifiers.TranslateClip;
import mchorse.bbs_mod.camera.clips.misc.AudioClip;
import mchorse.bbs_mod.camera.clips.overwrite.IdleClip;
import mchorse.bbs_mod.camera.controller.CameraController;
import mchorse.bbs_mod.camera.controller.RunnerCameraController;
import mchorse.bbs_mod.camera.data.Position;
import mchorse.bbs_mod.client.BBSRendering;
import mchorse.bbs_mod.client.renderer.MorphRenderer;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.MapType;
import mchorse.bbs_mod.film.ExportPlayerLock;
import mchorse.bbs_mod.film.Film;
import mchorse.bbs_mod.film.FrozenFilmController;
import mchorse.bbs_mod.film.markers.FilmMarker;
import mchorse.bbs_mod.film.Recorder;
import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.forms.FormUtils;
import mchorse.bbs_mod.graphics.texture.Texture;
import mchorse.bbs_mod.graphics.window.Window;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.network.ClientNetwork;
import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.settings.values.IValueListener;
import mchorse.bbs_mod.settings.values.base.BaseValue;
import mchorse.bbs_mod.settings.values.ui.EditorLayoutNode;
import mchorse.bbs_mod.settings.values.ui.ValueEditorLayout;
import mchorse.bbs_mod.ui.ContentType;
import mchorse.bbs_mod.ui.Keys;
import mchorse.bbs_mod.ui.UIKeys;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.IFlightSupported;
import mchorse.bbs_mod.ui.dashboard.panels.UIDataDashboardPanel;
import mchorse.bbs_mod.ui.dashboard.panels.overlay.UICRUDOverlayPanel;
import mchorse.bbs_mod.ui.dashboard.utils.IUIOrbitKeysHandler;
import mchorse.bbs_mod.ui.sequence.SequenceSound;
import mchorse.bbs_mod.ui.film.audio.UIAudioRecorder;
import mchorse.bbs_mod.ui.film.controller.UIFilmController;
import mchorse.bbs_mod.ui.film.replays.UIReplaysEditor;
import mchorse.bbs_mod.ui.film.utils.UIFilmUndoHandler;
import mchorse.bbs_mod.ui.film.utils.undo.UIUndoHistoryOverlay;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.context.UINumberPopup;
import mchorse.bbs_mod.ui.framework.elements.context.UIPromptPopup;
import mchorse.bbs_mod.ui.framework.elements.utils.ScrollMemory;
import mchorse.bbs_mod.ui.framework.elements.utils.UITimelineCanvas;
import mchorse.bbs_mod.ui.framework.elements.utils.UIUndoKeys;
import mchorse.bbs_mod.ui.framework.elements.IUIElement;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.layout.ILayoutSource;
import mchorse.bbs_mod.ui.framework.elements.layout.UIDockLayout;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIMessageOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.framework.elements.utils.UITimelineCanvas;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.Scale;
import mchorse.bbs_mod.ui.utils.UIUtils;
import mchorse.bbs_mod.ui.utils.context.ContextMenuManager;
import mchorse.bbs_mod.ui.utils.icons.Icon;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import mchorse.bbs_mod.ui.utils.presets.UICopyPasteController;
import mchorse.bbs_mod.utils.CollectionUtils;
import mchorse.bbs_mod.utils.IOUtils;
import mchorse.bbs_mod.utils.CameraFollow;
import mchorse.bbs_mod.utils.MathUtils;
import mchorse.bbs_mod.utils.PlayerUtils;
import mchorse.bbs_mod.utils.Timer;
import mchorse.bbs_mod.utils.clips.Clip;
import mchorse.bbs_mod.utils.clips.Clips;
import mchorse.bbs_mod.utils.colors.Colors;
import mchorse.bbs_mod.utils.joml.Vectors;
import mchorse.bbs_mod.utils.keyframes.Keyframe;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;
import mchorse.bbs_mod.utils.keyframes.KeyframeLoop;
import mchorse.bbs_mod.utils.keyframes.KeyframeSegment;
import mchorse.bbs_mod.utils.presets.PresetManager;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector2d;
import org.joml.Vector2i;
import org.joml.Vector3d;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public class UIFilmPanel extends UIDataDashboardPanel<Film> implements IFlightSupported, IUIOrbitKeysHandler, IUIClipsOwner
{

    private RunnerCameraController runner;
    private boolean lastRunning;
    private boolean restartPending;
    private int lastRestartCursor = -1;
    private final Position position = new Position(0, 0, 0, 0, 0);
    private final Position lastPosition = new Position(0, 0, 0, 0, 0);
    /** Whether the current flight started in a mode whose FOV is the editor setting */
    private boolean flightOverOrbit;


    public UIElement main;
    public UIElement editArea;
    public UIDockLayout dock;
    public UIFilmRecorder recorder;
    public UIFilmPreview preview;

    public UIIcon duplicateFilm;

    /* Main editors */
    public UIClipsPanel cameraEditor;
    public UIReplaysEditor replayEditor;
    public UIClipsPanel actionEditor;

    /* Icon bar buttons */
    public UIIcon openFilmMenu;
    public UIIcon openCameraEditor;
    public UIIcon openReplayEditor;
    public UIIcon layoutLock;

    private UICopyPasteController layoutPresetsController;

    private Camera camera = new Camera();
    private boolean entered;
    public boolean playerToCamera;

    /* Entity control */
    private UIFilmController controller = new UIFilmController(this);
    private UIFilmUndoHandler undoHandler;

    public final Matrix4f lastView = new Matrix4f();
    /* The camera exactly as the world was last drawn with (see getDrawnCamera) */
    private final Camera drawnCamera = new Camera();
    private boolean hasDrawnCamera;
    public final Matrix4f lastProjection = new Matrix4f();

    private Timer flightEditTime = new Timer(100);
    private long lastTime;
    private double timeSpentActiveAccumulator;
    private final FilmEditorUserActivity filmUserActivity = new FilmEditorUserActivity();

    private List<UIElement> panels = new ArrayList<>();
    private UIElement secretPlay;

    private boolean newFilm;
    private double timelineXMin = Double.NaN;
    private double timelineXMax = Double.NaN;
    /* The timelines' own views (min and max tick) while a video export lays its range over them */
    private final List<Vector2d> exportTimelineViews = new ArrayList<>();
    /* Where the timelines followed the playhead last frame, to tell a jump back (a loop) from the view scrolled ahead */
    private float followedCursor;
    /* Vertical timeline scrolls per film id, so switching film tabs restores where each one was left */
    private final ScrollMemory<String> cameraScrolls = new ScrollMemory<>();
    private final ScrollMemory<String> actionScrolls = new ScrollMemory<>();
    private final ScrollMemory<String> replayScrolls = new ScrollMemory<>();
    private final ScrollMemory<String> poseScrolls = new ScrollMemory<>();

    private FilmQueueExporter queueExporter;

    /** The sound of the sequence the open film was opened from, or null */
    private SequenceSound sequenceSound;

    /* Docking: panel ids arranged by the dock layout */
    public static final String PANEL_MAIN_ID = "main";
    private static final String PANEL_PREVIEW_ID = "preview";
    private static final String PANEL_EDIT_AREA_ID = "editArea";
    private static final String PANEL_REPLAYS_LIST_ID = "replaysList";
    private static final String PANEL_REPLAY_PROPS_ID = "replayProps";
    public static final String PANEL_CAMERA_TIMELINE_ID = "cameraTimeline";
    public static final String PANEL_POSE_TIMELINE_ID = "poseTimeline";
    private UIElement selectedMainEditorPanel;
    private UIElement lastMainEditorPanel;

    public UIElement cameraTimeline;
    public UIElement poseTimeline;

    /**
     * Initialize the camera editor with a camera profile.
     */
    public UIFilmPanel(UIDashboard dashboard)
    {
        super(dashboard);
        this.playerToCamera = BBSSettings.editorPlayerFollowsCamera.get();

        this.runner = new RunnerCameraController(this, (playing) ->
        {
            this.notifyServer(playing ? ActionState.PLAY : ActionState.PAUSE);
        });
        this.runner.getContext().captureSnapshots();

        this.recorder = new UIFilmRecorder(this);

        this.cameraTimeline = new UIElement()
        {
            @Override
            protected IUIElement childrenMouseClicked(UIContext context)
            {
                IUIElement element = super.childrenMouseClicked(context);

                if (element != null && UIFilmPanel.this.isSeparateCameraTimeline())
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel != UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.cameraEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }

                    if (UIFilmPanel.this.cameraEditor.getClip() != null && UIFilmPanel.this.controller != null
                        && UIFilmPanel.this.controller.getPovMode() == UIFilmController.CAMERA_MODE_FREE)
                    {
                        UIFilmPanel.this.controller.setPov(UIFilmController.CAMERA_MODE_CAMERA);
                    }
                }

                return element;
            }

            @Override
            protected boolean subMouseClicked(UIContext context)
            {
                if (this.area.isInside(context) && UIFilmPanel.this.isSeparateCameraTimeline())
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel != UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.cameraEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }

                    if (UIFilmPanel.this.cameraEditor.getClip() != null && UIFilmPanel.this.controller != null
                        && UIFilmPanel.this.controller.getPovMode() == UIFilmController.CAMERA_MODE_FREE)
                    {
                        UIFilmPanel.this.controller.setPov(UIFilmController.CAMERA_MODE_CAMERA);
                    }
                }

                return super.subMouseClicked(context);
            }
        };
        this.main = new UIElement()
        {
            @Override
            protected IUIElement childrenMouseClicked(UIContext context)
            {
                IUIElement element = super.childrenMouseClicked(context);

                if (element != null && UIFilmPanel.this.isSeparateCameraTimeline())
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel == UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.lastMainEditorPanel != null
                            ? UIFilmPanel.this.lastMainEditorPanel
                            : UIFilmPanel.this.replayEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }
                }

                return element;
            }

            @Override
            protected boolean subMouseClicked(UIContext context)
            {
                if (this.area.isInside(context) && UIFilmPanel.this.isSeparateCameraTimeline())
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel == UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.lastMainEditorPanel != null
                            ? UIFilmPanel.this.lastMainEditorPanel
                            : UIFilmPanel.this.replayEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }
                }

                return super.subMouseClicked(context);
            }
        };
        this.editArea = new UIElement();
        this.preview = new UIFilmPreview(this);

        /* Editors */
        this.cameraEditor = new UIClipsPanel(this, BBSMod.getCameraClipPalette()).target(this.editArea).withKeys();
        this.cameraEditor.full(this.main);

        this.cameraEditor.clips.context((menu) ->
        {
            UIAudioRecorder.addOption(this, menu);
        });

        this.replayEditor = new UIReplaysEditor(this);
        this.replayEditor.full(this.main).setVisible(false);
        this.actionEditor = new UIClipsPanel(this, BBSMod.getActionClipPalette()).target(this.editArea);
        this.actionEditor.setVisible(false);
        this.replayEditor.attachActionTimeline(this.actionEditor);

        this.selectedMainEditorPanel = this.cameraEditor;

        /* Not MORE: that icon is the film list now, and the menu beside it must not read the same */
        this.openFilmMenu = new UIIcon(Icons.GEAR, (b) ->
        {
            this.getContext().replaceContextMenu(this::fillFilmContextMenu);
        });
        this.openCameraEditor = new UIIcon(Icons.FRUSTUM, (b) -> this.showPanel(this.cameraEditor));
        this.openReplayEditor = new UIIcon(Icons.SCENE, (b) -> this.showPanel(this.replayEditor));

        this.layoutLock = new UIIcon(() -> this.dock.isLocked() ? Icons.LOCKED : Icons.UNLOCKED, (b) -> this.toggleLayoutLock())
        {
            @Override
            public boolean isActive()
            {
                return UIFilmPanel.this.dock != null && UIFilmPanel.this.dock.isLocked();
            }
        };
        this.layoutLock.tooltip(() -> (this.dock.isLocked() ? UIKeys.FILM_LAYOUT_UNLOCK : UIKeys.FILM_LAYOUT_LOCK).get());

        this.layoutPresetsController = new UICopyPasteController(PresetManager.LAYOUTS, "_CopyFilmLayout")
            .supplier(this::getFilmLayoutPresetData)
            .consumer(this::applyFilmLayoutFromPreset);

        this.openFilmMenu.tooltip(UIKeys.FILM_OPTIONS);
        this.openCameraEditor.tooltip(UIKeys.FILM_OPEN_CAMERA_EDITOR);
        this.openReplayEditor.tooltip(UIKeys.FILM_OPEN_REPLAY_EDITOR);

        this.actions()
            .editor(this.openCameraEditor, () -> this.isSeparateCameraTimeline() ? this.cameraEditor.isVisible() && this.selectedMainEditorPanel == this.cameraEditor : this.cameraEditor.isVisible())
            .editor(this.openReplayEditor, () -> this.isSeparateCameraTimeline() ? this.replayEditor.isVisible() && this.getActiveNonCameraEditor() == this.replayEditor : this.replayEditor.isVisible())
            .layout(this.layoutLock, () -> this.dock.isLocked())
            .menu(this.openFilmMenu);

        /* Setup elements */

        this.add(this.controller);
        this.overlay.namesList.setFileIcon(Icons.FILM);

        /* Register keybinds */
        IKey modes = UIKeys.CAMERA_EDITOR_KEYS_MODES_TITLE;
        IKey editor = UIKeys.CAMERA_EDITOR_KEYS_EDITOR_TITLE;
        IKey looping = UIKeys.CAMERA_EDITOR_KEYS_LOOPING_TITLE;
        Supplier<Boolean> active = () -> !this.isFlying();

        this.keys().register(Keys.PLAUSE, this::togglePlayback).active(active).category(editor);
        this.keys().register(Keys.NEXT_CLIP, () -> this.setCursor(this.data.camera.findNextTick(this.getCursor()))).active(active).category(editor);
        this.keys().register(Keys.PREV_CLIP, () -> this.setCursor(this.data.camera.findPreviousTick(this.getCursor()))).active(active).category(editor);
        this.keys().register(Keys.NEXT, () -> this.setCursor(this.getCursor() + 1)).active(active).category(editor);
        this.keys().register(Keys.PREV, () -> this.setCursor(this.getCursor() - 1)).active(active).category(editor);
        this.keys().register(Keys.UNDO, this::undo).category(editor);
        this.keys().register(Keys.REDO, this::redo).category(editor);
        this.keys().register(Keys.FLIGHT, this::toggleFlight).active(() -> this.data != null).category(modes);
        this.keys().register(Keys.LOOPING, () ->
        {
            BBSSettings.editorLoop.set(!BBSSettings.editorLoop.get());
            this.getContext().notifyInfo(UIKeys.CAMERA_EDITOR_KEYS_LOOPING_TOGGLE_NOTIFICATION);
        }).active(active).category(looping);
        this.keys().register(Keys.LOOPING_SET_MIN, () -> this.cameraEditor.clips.setLoopMin()).active(active).category(looping);
        this.keys().register(Keys.LOOPING_SET_MAX, () -> this.cameraEditor.clips.setLoopMax()).active(active).category(looping);
        Supplier<Boolean> hasFilm = () -> active.get() && this.data != null;

        this.keys().register(Keys.FILM_TRACK_SEARCH, this.replayEditor::openTrackSearch)
            .active(() -> hasFilm.get() && this.replayEditor.isVisible() && this.replayEditor.getReplay() != null).category(editor);

        this.keys().register(Keys.MARKER_ADD, this::addMarkerAtCursor).active(hasFilm).category(editor);
        this.keys().register(Keys.MARKER_NEXT, () -> this.setCursor(this.data.markers.findNextTick(this.getCursor()))).active(hasFilm).category(editor);
        this.keys().register(Keys.MARKER_PREV, () -> this.setCursor(this.data.markers.findPreviousTick(this.getCursor()))).active(hasFilm).category(editor);
        this.keys().register(Keys.JUMP_FORWARD, () -> this.setCursor(this.getCursor() + BBSSettings.editorJump.get())).active(active).category(editor);
        this.keys().register(Keys.JUMP_BACKWARD, () -> this.setCursor(this.getCursor() - BBSSettings.editorJump.get())).active(active).category(editor);
        this.keys().register(Keys.FILM_CONTROLLER_CYCLE_EDITORS, () ->
        {
            this.cycleEditors();
            UIUtils.playClick();
        }).category(editor);
        Supplier<Boolean> povActive = () -> active.get() && this.isPovEditorVisible();
        this.keys().register(Keys.REPLAYS_TAB_1, () -> this.selectPovSection("HOTBAR")).active(povActive).category(editor);
        this.keys().register(Keys.REPLAYS_TAB_2, () -> this.selectPovSection("HAND")).active(povActive).category(editor);
        this.keys().register(Keys.REPLAYS_TAB_3, () -> this.selectPovSection("ACTIONS")).active(povActive).category(editor);
        this.keys().register(Keys.FILM_CONTROLLER_TOGGLE_ACTIONS, () ->
        {
            this.showPanel(this.replayEditor);
            this.replayEditor.setActionsMode(!this.replayEditor.isActionsMode());
            UIUtils.playClick();
        }).category(editor);
        this.keys().register(Keys.FILM_CONTROLLER_NEXT_DOCK_TAB, () ->
        {
            if (this.dock.cycleDockStackTab(1))
            {
                UIUtils.playClick();
            }
        }).active(active).category(editor);
        this.keys().register(Keys.FILM_CONTROLLER_PREV_DOCK_TAB, () ->
        {
            if (this.dock.cycleDockStackTab(-1))
            {
                UIUtils.playClick();
            }
        }).active(active).category(editor);
        this.keys().register(Keys.DOCK_MAXIMIZE, () ->
        {
            if (this.dock.toggleMaximizeUnderCursor())
            {
                UIUtils.playClick();
            }
        }).active(active).category(editor);
        this.keys().register(Keys.DOCK_UNDO_LAYOUT, () ->
        {
            if (this.dock.undoLayout())
            {
                UIUtils.playClick();
            }
        }).active(active).category(editor);

        /* Dockable layout, shared with the particle editor. */
        this.dock = new UIDockLayout();
        this.dock.relative(this.editor).w(1F).h(1F);
        this.dock.source(this.createLayoutSource())
            .locked(!BBSSettings.editorLayoutSettings.isDockUnlocked(ValueEditorLayout.FILM))
            .frameless(PANEL_PREVIEW_ID)
            .gate(this::hasFilmInCurrentTab)
            .ensure(this::ensureFilmLayoutPanels)
            .onChanged(this::onDockLayoutChanged)
            .onLayoutSettled(() ->
            {
                if (this.isVisible() && this.getContext() != null)
                {
                    this.preview.applySize();
                }
            });
        this.poseTimeline = new UIElement()
        {
            @Override
            protected IUIElement childrenMouseClicked(UIContext context)
            {
                IUIElement element = super.childrenMouseClicked(context);

                if (element != null)
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel == UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.lastMainEditorPanel != null
                            ? UIFilmPanel.this.lastMainEditorPanel
                            : UIFilmPanel.this.replayEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }
                }

                return element;
            }

            @Override
            protected boolean subMouseClicked(UIContext context)
            {
                if (this.area.isInside(context))
                {
                    if (UIFilmPanel.this.selectedMainEditorPanel == UIFilmPanel.this.cameraEditor)
                    {
                        UIFilmPanel.this.selectedMainEditorPanel = UIFilmPanel.this.lastMainEditorPanel != null
                            ? UIFilmPanel.this.lastMainEditorPanel
                            : UIFilmPanel.this.replayEditor;
                        UIFilmPanel.this.refreshMainEditorVisibility(UIFilmPanel.this.hasFilmInCurrentTab());
                    }
                }

                return super.subMouseClicked(context);
            }
        };
        this.dock.addPanel(PANEL_EDIT_AREA_ID, this.editArea, Icons.EDITOR, UIKeys.FILM_PANELS_EDIT_AREA);
        this.dock.addPanel(PANEL_MAIN_ID, this.main, Icons.FILM, UIKeys.FILM_PANELS_MAIN);
        this.dock.addPanel(PANEL_CAMERA_TIMELINE_ID, this.cameraTimeline, Icons.FRUSTUM, UIKeys.FILM_PANELS_CAMERA);
        this.dock.addPanel(PANEL_POSE_TIMELINE_ID, this.poseTimeline, Icons.MORPH, UIKeys.FILM_PANELS_POSE);
        this.dock.addPanel(PANEL_PREVIEW_ID, this.preview, Icons.VIDEO_CAMERA, UIKeys.FILM_PANELS_PREVIEW);
        this.dock.addPanel(PANEL_REPLAYS_LIST_ID, this.replayEditor.replaysList, Icons.LIST, UIKeys.FILM_PANELS_REPLAYS_LIST);
        this.dock.addPanel(PANEL_REPLAY_PROPS_ID, this.replayEditor.replayProperties, Icons.PROPERTIES, UIKeys.FILM_PANELS_REPLAY_PROPS);

        EditorLayoutNode initialRoot = this.getCurrentFilmLayoutRoot();
        if (EditorLayoutNode.containsPanel(initialRoot, PANEL_POSE_TIMELINE_ID) && !this.isSeparateFormTimeline())
        {
            BBSSettings.editorSeparateFormTimeline.set(true);

            if (isRootDirectPanel(initialRoot, PANEL_POSE_TIMELINE_ID))
            {
                initialRoot = EditorLayoutNode.copyWithRemovedPanel(initialRoot, PANEL_POSE_TIMELINE_ID);
                this.setCurrentFilmLayoutRoot(initialRoot);
            }
        }

        this.dock.mount();
        this.editor.add(this.dock);

        this.updateCameraTimelineMounting(false);
        BBSSettings.editorSeparateCameraTimeline.postCallback((v, f) -> this.updateCameraTimelineMounting(true));

        this.updateFormTimelineMounting(false);
        BBSSettings.editorSeparateFormTimeline.postCallback((v, f) -> this.updateFormTimelineMounting(true));

        this.fill(null);

        this.flightEditTime.mark();

        this.panels.add(this.cameraEditor);
        this.panels.add(this.replayEditor);

        this.secretPlay = new UIElement();
        this.secretPlay.keys().register(Keys.PLAUSE, this::togglePlayback).active(() -> !this.isFlying() && !this.canBeSeen() && this.data != null).category(editor);

        this.setUndoId("film_panel");
        this.cameraEditor.setUndoId("camera_editor");
        this.replayEditor.setUndoId("replay_editor");
        this.actionEditor.setUndoId("action_editor");

        UIElement element = new UIElement()
        {
            @Override
            protected boolean subMouseScrolled(UIContext context)
            {
                if (Window.isCtrlPressed() && !UIFilmPanel.this.isFlying() && UIFilmPanel.this.isCursorOverTimeline(context))
                {
                    int magnitude = Window.isShiftPressed() ? BBSSettings.editorJump.get() : 1;
                    int newCursor = UIFilmPanel.this.getCursor() + (int) Math.copySign(magnitude, context.mouseWheel);

                    UIFilmPanel.this.setCursor(newCursor);

                    return true;
                }

                return super.subMouseScrolled(context);
            }
        };

        this.add(element);
        this.add(new UIUndoKeys(this::undo, this::redo).full(this));

        IValueListener refreshPreviewOnVideoResolution = (v, f) ->
        {
            if (this.isVisible()) this.preview.applySize();
        };
        BBSSettings.videoWidth.postCallback(refreshPreviewOnVideoResolution);
        BBSSettings.videoHeight.postCallback(refreshPreviewOnVideoResolution);
        BBSSettings.editorPreviewSizeMode.postCallback(refreshPreviewOnVideoResolution);
        BBSSettings.editorPreviewCustomWidth.postCallback(refreshPreviewOnVideoResolution);
        BBSSettings.editorPreviewCustomHeight.postCallback(refreshPreviewOnVideoResolution);
        BBSSettings.editorPreviewResolutionScale.postCallback(refreshPreviewOnVideoResolution);

        this.mountLanding();

        this.onOpen(this::pickUpRecording);
        this.onAppear(this::enterEditing);
        this.onDisappear(this::leaveEditing);
        this.onClose(this::leaveScreen);
    }

    private boolean isCursorOverTimeline(UIContext context)
    {
        return this.isCursorOverClipsTimeline(this.cameraEditor, context)
            || this.isCursorOverClipsTimeline(this.actionEditor, context)
            || this.isCursorOverReplayTimeline(context)
            || this.isCursorOverPoseTimeline(context);
    }

    private boolean isCursorOverClipsTimeline(UIClipsPanel panel, UIContext context)
    {
        return panel != null
            && panel.isVisible()
            && panel.clips != null
            && panel.clips.isVisible()
            && panel.clips.area.isInside(context);
    }

    private boolean isCursorOverReplayTimeline(UIContext context)
    {
        return this.replayEditor != null
            && this.replayEditor.isVisible()
            && this.replayEditor.keyframeEditor != null
            && this.replayEditor.keyframeEditor.view != null
            && this.replayEditor.keyframeEditor.view.isVisible()
            && this.replayEditor.keyframeEditor.view.area.isInside(context);
    }

    private boolean isCursorOverPoseTimeline(UIContext context)
    {
        return this.isSeparateFormTimeline()
            && this.replayEditor != null
            && this.replayEditor.getPoseKeyframeEditor() != null
            && this.replayEditor.getPoseKeyframeEditor().view != null
            && this.replayEditor.getPoseKeyframeEditor().view.isVisible()
            && this.replayEditor.getPoseKeyframeEditor().view.area.isInside(context);
    }

    @Override
    public IKey getNewTabLabel()
    {
        return UIKeys.FILM_TABS_NEW_TAB;
    }

    @Override
    public Icon getTabIcon(String id)
    {
        return id == null ? Icons.SEARCH : Icons.FILM;
    }

    public void updateTabVisibility()
    {
        this.dock.refreshVisibility();
    }

    /** Runs after every dock layout pass; the dock owns panel visibility, this owns what's inside them. */
    private void onDockLayoutChanged()
    {
        this.refreshMainEditorVisibility(this.hasFilmInCurrentTab());
        this.syncLanding();
    }

    private boolean hasFilmInCurrentTab()
    {
        return this.tabs.getCurrentId() != null;
    }

    /**
     * Runs {@link #updateMainEditorVisibility(boolean)} (including any addon mixins targeting its TAIL)
     * and then ensures that in dual-timeline mode, an addon editor shown in {@code main} (such as the
     * POV editor) keeps its timeline visible when {@code selectedMainEditorPanel} temporarily switches
     * to {@code cameraEditor} while inspecting a camera clip in the separate camera window.
     */
    private void refreshMainEditorVisibility(boolean hasFilm)
    {
        this.updateMainEditorVisibility(hasFilm);

        if (hasFilm
            && this.dock != null
            && this.isSeparateCameraTimeline()
            && this.dock.isPanelActive(PANEL_MAIN_ID)
            && this.selectedMainEditorPanel == this.cameraEditor)
        {
            UIElement mainSelected = this.lastMainEditorPanel != null ? this.lastMainEditorPanel : this.replayEditor;

            if (mainSelected != null && mainSelected != this.cameraEditor && mainSelected != this.replayEditor && !mainSelected.isVisible())
            {
                mainSelected.setVisible(true);

                try
                {
                    java.lang.reflect.Method setTimelineVisible = mainSelected.getClass().getMethod("setTimelineVisible", boolean.class);

                    setTimelineVisible.invoke(mainSelected, true);
                }
                catch (Throwable ignored)
                {}
            }
        }
    }

    private void updateMainEditorVisibility(boolean hasFilm)
    {
        if (this.dock == null)
        {
            return;
        }

        this.discoverMainEditors();

        boolean mainActive = this.dock.isPanelActive(PANEL_MAIN_ID);
        boolean editAreaActive = this.dock.isPanelActive(PANEL_EDIT_AREA_ID);

        if (this.isSeparateCameraTimeline())
        {
            boolean cameraActive = this.dock.isPanelActive(PANEL_CAMERA_TIMELINE_ID);
            boolean isCamera = this.selectedMainEditorPanel == this.cameraEditor;

            this.cameraEditor.setVisible(hasFilm && cameraActive);
            this.cameraEditor.setTimelineVisible(hasFilm && cameraActive);
            this.cameraEditor.setPropertiesVisible(hasFilm && editAreaActive && isCamera);

            UIElement mainSelected = this.selectedMainEditorPanel == null || this.selectedMainEditorPanel == this.cameraEditor
                ? (this.lastMainEditorPanel != null ? this.lastMainEditorPanel : this.replayEditor)
                : this.selectedMainEditorPanel;

            boolean replayActive = mainActive && (mainSelected == this.replayEditor);

            this.replayEditor.setVisible(hasFilm && replayActive);
            this.replayEditor.setTimelineVisible(hasFilm && replayActive);
            this.replayEditor.setPropertiesVisible(hasFilm && editAreaActive && !isCamera && (mainSelected == this.replayEditor));

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && panel != this.replayEditor)
                {
                    boolean active = hasFilm && mainActive && (mainSelected == panel);

                    panel.setVisible(active);
                }
            }
        }
        else
        {
            if (this.cameraEditor.getTarget() != this.editArea)
            {
                this.cameraEditor.setTarget(this.editArea);
            }

            UIElement selected = this.selectedMainEditorPanel == null ? this.cameraEditor : this.selectedMainEditorPanel;
            boolean visible = hasFilm && (mainActive || editAreaActive);
            boolean cameraVisible = visible && selected == this.cameraEditor;
            boolean replayVisible = visible && selected == this.replayEditor;

            this.cameraEditor.setVisible(cameraVisible);
            this.replayEditor.setVisible(replayVisible);

            this.cameraEditor.setTimelineVisible(mainActive && cameraVisible);
            this.cameraEditor.setPropertiesVisible(editAreaActive && cameraVisible);

            /* The recording editor toggles internally between its keyframe and action
             * timelines; both share main (timeline) and editArea (parameters). */
            this.replayEditor.setTimelineVisible(mainActive && replayVisible);
            this.replayEditor.setPropertiesVisible(editAreaActive && replayVisible);

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && panel != this.replayEditor)
                {
                    panel.setVisible(visible && selected == panel);
                }
            }
        }

        if (this.isSeparateFormTimeline())
        {
            boolean poseActive = this.dock.isPanelActive(PANEL_POSE_TIMELINE_ID);

            this.poseTimeline.setVisible(hasFilm && poseActive);
            if (this.replayEditor != null)
            {
                this.replayEditor.setPoseTimelineVisible(hasFilm && poseActive);
            }
        }
        else
        {
            this.poseTimeline.setVisible(false);
            if (this.replayEditor != null)
            {
                this.replayEditor.setPoseTimelineVisible(false);
            }
        }
    }

    private ValueEditorLayout getFilmLayoutSettings()
    {
        return BBSSettings.editorLayoutSettings;
    }

    private void toggleLayoutLock()
    {
        this.dock.toggleLock();
        this.getFilmLayoutSettings().setDockUnlocked(ValueEditorLayout.FILM, !this.dock.isLocked());
    }

    /**
     * Whether the replay editor is the chosen main editor, as opposed to the camera one.
     * Deliberately not {@code replayEditor.isVisible()}: that also goes false when both
     * dock panels are collapsed for a full-screen preview, which is precisely when
     * dragging an actor around in the viewport is most useful.
     */
    public boolean isReplayEditorSelected()
    {
        return this.selectedMainEditorPanel == this.replayEditor
            || (this.isSeparateCameraTimeline() && this.replayEditor != null && this.replayEditor.isVisible());
    }

    public UIElement getSelectedMainEditorPanel()
    {
        return this.selectedMainEditorPanel;
    }

    public UIElement getLastMainEditorPanel()
    {
        return this.lastMainEditorPanel;
    }

    public UIElement getActiveNonCameraEditor()
    {
        if (this.isSeparateCameraTimeline())
        {
            if (this.selectedMainEditorPanel != null && this.selectedMainEditorPanel != this.cameraEditor)
            {
                return this.selectedMainEditorPanel;
            }

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && panel.isVisible())
                {
                    return panel;
                }
            }

            if (this.lastMainEditorPanel != null && this.lastMainEditorPanel != this.cameraEditor)
            {
                return this.lastMainEditorPanel;
            }

            return this.replayEditor;
        }

        return this.selectedMainEditorPanel == null ? this.cameraEditor : this.selectedMainEditorPanel;
    }

    /** Which editor's own layout id the current view corresponds to. */
    private String currentEditorLayoutId()
    {
        return this.selectedMainEditorPanel == this.replayEditor
            ? ValueEditorLayout.FILM_REPLAY
            : ValueEditorLayout.FILM_CAMERA;
    }

    /** Bound editors read and write their own tree; the rest share one. */
    private String currentLayoutId()
    {
        String id = this.currentEditorLayoutId();

        return this.getFilmLayoutSettings().isBound(id) ? id : ValueEditorLayout.FILM;
    }

    private EditorLayoutNode getCurrentFilmLayoutRoot()
    {
        return this.getFilmLayoutSettings().getLayout(this.currentLayoutId(), EditorLayoutNode::defaultFilmLayout);
    }

    private void setCurrentFilmLayoutRoot(EditorLayoutNode root)
    {
        this.getFilmLayoutSettings().setLayout(this.currentLayoutId(), root);
    }

    private boolean isCurrentFilmLayoutBound()
    {
        return this.getFilmLayoutSettings().isBound(this.currentEditorLayoutId());
    }

    private void toggleCurrentFilmLayoutBinding()
    {
        ValueEditorLayout layout = this.getFilmLayoutSettings();
        String id = this.currentEditorLayoutId();

        /* Binding starts from whatever is on screen rather than from the default. */
        layout.setBound(id, !layout.isBound(id), this.getCurrentFilmLayoutRoot());
        this.dock.refresh();
    }

    /**
     * Which layout tree the dock reads and writes. The camera and recording editors can each be
     * bound to their own tree, so the source resolves per call rather than being swapped out.
     */
    private ILayoutSource createLayoutSource()
    {
        return new ILayoutSource()
        {
            @Override
            public EditorLayoutNode getRoot()
            {
                return UIFilmPanel.this.getCurrentFilmLayoutRoot();
            }

            @Override
            public void setRoot(EditorLayoutNode root)
            {
                UIFilmPanel.this.setCurrentFilmLayoutRoot(root);
            }

            @Override
            public EditorLayoutNode getDefault()
            {
                return UIFilmPanel.this.isSeparateCameraTimeline()
                    ? EditorLayoutNode.dualTimelineFilmLayout()
                    : EditorLayoutNode.defaultFilmLayout();
            }

            @Override
            public Set<String> getHiddenPanels()
            {
                return UIFilmPanel.this.getFilmLayoutSettings().getHiddenPanels(UIFilmPanel.this.currentLayoutId());
            }

            @Override
            public void setHiddenPanels(Set<String> hidden)
            {
                UIFilmPanel.this.getFilmLayoutSettings().setHiddenPanels(UIFilmPanel.this.currentLayoutId(), hidden);
            }
        };
    }

    private MapType getFilmLayoutPresetData()
    {
        MapType data = new MapType();

        data.put("film_layout", this.dock.getLayoutRoot().toData());

        return data;
    }

    /** A layout preset from outside the preset menu — the welcome screen offers the shipped ones. */
    public void applyLayoutPreset(MapType data)
    {
        this.applyFilmLayoutFromPreset(data, 0, 0);
    }

    private void applyFilmLayoutFromPreset(MapType data, int mouseX, int mouseY)
    {
        BaseType layoutData = data.get("film_layout");
        if (layoutData == null)
        {
            return;
        }

        EditorLayoutNode root = EditorLayoutNode.fromData(layoutData);

        if (EditorLayoutNode.containsPanel(root, PANEL_CAMERA_TIMELINE_ID) && !this.isSeparateCameraTimeline())
        {
            BBSSettings.editorSeparateCameraTimeline.set(true);
        }

        if (EditorLayoutNode.containsPanel(root, PANEL_POSE_TIMELINE_ID) && !this.isSeparateFormTimeline())
        {
            BBSSettings.editorSeparateFormTimeline.set(true);
        }

        this.dock.applyLayoutRoot(root);
    }

    private void resetFilmLayout()
    {
        this.dock.resetLayout();
    }

    /**
     * Preferred placement for the recording panels when an older layout, saved before they existed,
     * is loaded: the replay list under the edit area, its properties to the right of the list. A
     * panel the user hid stays hidden.
     */
    private EditorLayoutNode ensureFilmLayoutPanels(EditorLayoutNode root)
    {
        HashSet<String> ids = new HashSet<>();
        EditorLayoutNode.collectPanelIds(root, ids);
        ids.addAll(this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId()));

        boolean hasList = ids.contains(PANEL_REPLAYS_LIST_ID);
        boolean hasProps = ids.contains(PANEL_REPLAY_PROPS_ID);

        EditorLayoutNode out = root;

        if (!hasList)
        {
            out = EditorLayoutNode.copyWithInsertSplitAt(out, PANEL_EDIT_AREA_ID, PANEL_REPLAYS_LIST_ID, EditorLayoutNode.EDGE_BOTTOM);
        }

        if (!hasProps)
        {
            out = EditorLayoutNode.copyWithInsertSplitAt(out, PANEL_REPLAYS_LIST_ID, PANEL_REPLAY_PROPS_ID, EditorLayoutNode.EDGE_RIGHT);
        }

        if (EditorLayoutNode.containsPanel(out, "cameraProps"))
        {
            if (!ids.contains(PANEL_CAMERA_TIMELINE_ID) && !EditorLayoutNode.containsPanel(out, PANEL_CAMERA_TIMELINE_ID))
            {
                out = EditorLayoutNode.copyWithSwappedPanels(out, "cameraProps", PANEL_CAMERA_TIMELINE_ID);
            }
            out = EditorLayoutNode.copyWithRemovedPanel(out, "cameraProps");
        }
        this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId()).remove("cameraProps");

        if (this.isSeparateCameraTimeline())
        {
            Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
            if (hidden.remove(PANEL_CAMERA_TIMELINE_ID))
            {
                this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
            }

            ids.clear();
            EditorLayoutNode.collectPanelIds(out, ids);

            boolean hasCamera = ids.contains(PANEL_CAMERA_TIMELINE_ID);

            if (!hasCamera)
            {
                out = EditorLayoutNode.copyWithInsertSplitAt(out, PANEL_MAIN_ID, PANEL_CAMERA_TIMELINE_ID, EditorLayoutNode.EDGE_TOP);
            }
        }
        else
        {
            if (EditorLayoutNode.containsPanel(out, PANEL_CAMERA_TIMELINE_ID))
            {
                out = EditorLayoutNode.copyWithRemovedPanel(out, PANEL_CAMERA_TIMELINE_ID);
            }
            Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
            if (hidden.add(PANEL_CAMERA_TIMELINE_ID))
            {
                this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
            }
        }

        if (this.isSeparateFormTimeline())
        {
            Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
            if (hidden.remove(PANEL_POSE_TIMELINE_ID))
            {
                this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
            }

            ids.clear();
            EditorLayoutNode.collectPanelIds(out, ids);

            boolean hasPose = ids.contains(PANEL_POSE_TIMELINE_ID);

            if (!hasPose)
            {
                out = EditorLayoutNode.copyWithInsertSplitAt(out, PANEL_MAIN_ID, PANEL_POSE_TIMELINE_ID, EditorLayoutNode.EDGE_BOTTOM);
            }
        }
        else
        {
            if (EditorLayoutNode.containsPanel(out, PANEL_POSE_TIMELINE_ID))
            {
                out = EditorLayoutNode.copyWithRemovedPanel(out, PANEL_POSE_TIMELINE_ID);
            }
            Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
            if (hidden.add(PANEL_POSE_TIMELINE_ID))
            {
                this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
            }
        }

        return out;
    }

    private static boolean isRootDirectPanel(EditorLayoutNode root, String panelId)
    {
        if (root instanceof EditorLayoutNode.SplitterNode splitter)
        {
            if (splitter.getFirst() instanceof EditorLayoutNode.PanelNode panel && panelId.equals(panel.getPanelId()))
            {
                return true;
            }
            if (splitter.getSecond() instanceof EditorLayoutNode.PanelNode panel && panelId.equals(panel.getPanelId()))
            {
                return true;
            }
        }

        return false;
    }

    public boolean isSeparateCameraTimeline()
    {
        return BBSSettings.editorSeparateCameraTimeline != null && BBSSettings.editorSeparateCameraTimeline.get();
    }

    public void toggleSeparateCameraTimeline()
    {
        boolean current = this.isSeparateCameraTimeline();

        BBSSettings.editorSeparateCameraTimeline.set(!current);
    }

    public boolean isSeparateFormTimeline()
    {
        return BBSSettings.editorSeparateFormTimeline != null && BBSSettings.editorSeparateFormTimeline.get();
    }

    public void toggleSeparateFormTimeline()
    {
        boolean current = this.isSeparateFormTimeline();

        BBSSettings.editorSeparateFormTimeline.set(!current);
    }

    public void updateFormTimelineMounting(boolean userToggled)
    {
        boolean separate = this.isSeparateFormTimeline();

        if (separate)
        {
            this.replayEditor.mountPoseTimeline(this.poseTimeline);

            if (this.dock != null && userToggled)
            {
                Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
                if (hidden.remove(PANEL_POSE_TIMELINE_ID))
                {
                    this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
                }

                EditorLayoutNode root = this.getCurrentFilmLayoutRoot();
                HashSet<String> ids = new HashSet<>();
                EditorLayoutNode.collectPanelIds(root, ids);

                if (!ids.contains(PANEL_POSE_TIMELINE_ID))
                {
                    this.dock.applyLayoutRoot(EditorLayoutNode.copyWithInsertSplitAt(root, PANEL_MAIN_ID, PANEL_POSE_TIMELINE_ID, EditorLayoutNode.EDGE_BOTTOM));
                }
            }
        }
        else
        {
            this.replayEditor.unmountPoseTimeline(this.poseTimeline);

            if (this.dock != null && userToggled)
            {
                Set<String> hidden = this.getFilmLayoutSettings().getHiddenPanels(this.currentLayoutId());
                if (hidden.add(PANEL_POSE_TIMELINE_ID))
                {
                    this.getFilmLayoutSettings().setHiddenPanels(this.currentLayoutId(), hidden);
                }

                EditorLayoutNode root = this.getCurrentFilmLayoutRoot();

                if (EditorLayoutNode.containsPanel(root, PANEL_POSE_TIMELINE_ID))
                {
                    this.dock.applyLayoutRoot(EditorLayoutNode.copyWithRemovedPanel(root, PANEL_POSE_TIMELINE_ID));
                }
            }
        }

        if (this.replayEditor != null)
        {
            this.replayEditor.updateChannelsList();
        }

        if (this.dock != null)
        {
            this.dock.refresh();
        }

        this.resize();
    }

    public void showPoseTimeline()
    {
        if (this.isSeparateFormTimeline() && this.dock != null)
        {
            this.dock.unhidePanel(PANEL_POSE_TIMELINE_ID);
        }
    }

    public void updateCameraTimelineMounting(boolean userToggled)
    {
        boolean separate = this.isSeparateCameraTimeline();

        this.discoverMainEditors();

        this.cameraEditor.removeFromParent();
        this.replayEditor.removeFromParent();

        if (separate)
        {
            this.cameraEditor.full(this.cameraTimeline);
            this.cameraTimeline.add(this.cameraEditor);

            this.replayEditor.full(this.main);
            this.main.add(this.replayEditor);

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && panel != this.replayEditor)
                {
                    if (panel.getParent() != this.main)
                    {
                        panel.removeFromParent();
                        this.main.add(panel);
                    }

                    if (panel.getFlex().relative == this.cameraEditor.area || panel.getFlex().relative != this.main.area)
                    {
                        panel.full(this.main);
                    }
                }
            }

            if (this.dock != null && userToggled)
            {
                EditorLayoutNode root = this.getCurrentFilmLayoutRoot();
                HashSet<String> ids = new HashSet<>();
                EditorLayoutNode.collectPanelIds(root, ids);

                if (!ids.contains(PANEL_CAMERA_TIMELINE_ID))
                {
                    this.dock.applyLayoutRoot(EditorLayoutNode.copyWithInsertSplitAt(root, PANEL_MAIN_ID, PANEL_CAMERA_TIMELINE_ID, EditorLayoutNode.EDGE_TOP));
                }
            }
        }
        else
        {
            this.cameraEditor.full(this.main);
            this.replayEditor.full(this.main);
            this.main.add(this.cameraEditor, this.replayEditor);

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && panel != this.replayEditor)
                {
                    if (panel.getParent() != this.main)
                    {
                        panel.removeFromParent();
                        this.main.add(panel);
                    }

                    if (panel.getFlex().relative == this.cameraEditor.area || panel.getFlex().relative != this.main.area)
                    {
                        panel.full(this.main);
                    }
                }
            }

            if (this.dock != null && userToggled)
            {
                EditorLayoutNode root = this.getCurrentFilmLayoutRoot();

                if (EditorLayoutNode.containsPanel(root, PANEL_CAMERA_TIMELINE_ID))
                {
                    this.dock.applyLayoutRoot(EditorLayoutNode.copyWithRemovedPanel(root, PANEL_CAMERA_TIMELINE_ID));
                }
            }
        }

        this.refreshMainEditorVisibility(this.hasFilmInCurrentTab());

        if (this.dock != null)
        {
            this.dock.refresh();
        }

        this.resize();
    }

    private void fillFilmContextMenu(ContextMenuManager menu)
    {
        /* The film list, saving and the layout lock are buttons of the action bar, not entries here */
        menu.action(Icons.LAYOUT, UIKeys.FILM_LAYOUT_PRESETS, this::openLayoutPresetsMenu);
        menu.action(Icons.LINK, UIKeys.FILM_LAYOUT_BIND_TO_EDITOR, this.isCurrentFilmLayoutBound(), this::toggleCurrentFilmLayoutBinding);
        menu.action(Icons.REFRESH, UIKeys.FILM_LAYOUT_RESET, this::resetFilmLayout);
        this.dock.fillHiddenPanelsMenu(menu);
        menu.action(Icons.FRUSTUM, UIKeys.FILM_SEPARATE_CAMERA_TIMELINE, this.isSeparateCameraTimeline(), this::toggleSeparateCameraTimeline);
        menu.action(Icons.MORPH, UIKeys.FILM_SEPARATE_FORM_TIMELINE, this.isSeparateFormTimeline(), this::toggleSeparateFormTimeline);

        menu.action(Icons.LIST, UIKeys.FILM_OPEN_HISTORY, () ->
        {
            this.flushUndo();

            UIOverlay.addOverlay(this.getContext(), new UIUndoHistoryOverlay(UIKeys.FILM_HISTORY_TITLE, this.getUndoHandler().getUndoManager(), this::getData, null));
        });

        menu.action(Icons.ARROW_RIGHT, UIKeys.FILM_MOVE_TITLE, () ->
        {
            UIFilmMoveOverlayPanel panel = new UIFilmMoveOverlayPanel((vector) ->
            {
                int topLayer = this.data.camera.getTopLayer() + 1;
                int duration = this.data.camera.calculateDuration();
                double dx = vector.x;
                double dy = vector.y;
                double dz = vector.z;

                BaseValue.edit(this.data, (__) ->
                {
                    TranslateClip clip = new TranslateClip();

                    clip.layer.set(topLayer);
                    clip.duration.set(duration);
                    clip.translate.get().set(dx, dy, dz);
                    __.camera.addClip(clip);

                    for (Replay replay : __.replays.getList())
                    {
                        for (Keyframe<Double> keyframe : replay.keyframes.x.getKeyframes()) keyframe.setValue(keyframe.getValue() + dx);
                        for (Keyframe<Double> keyframe : replay.keyframes.y.getKeyframes()) keyframe.setValue(keyframe.getValue() + dy);
                        for (Keyframe<Double> keyframe : replay.keyframes.z.getKeyframes()) keyframe.setValue(keyframe.getValue() + dz);

                        replay.actions.shift(dx, dy, dz);
                    }
                });
            });

            panel.difference(this::getMoveToPlayerOffset);

            UIOverlay.addOverlay(this.getContext(), panel);
        });

        menu.action(Icons.TIME, UIKeys.FILM_INSERT_SPACE_TITLE, () ->
        {
            UINumberPopup panel = new UINumberPopup(UIKeys.FILM_INSERT_SPACE_TITLE, UIKeys.FILM_INSERT_SPACE_DESCRIPTION, (d) ->
            {
                int tick = this.getCursor();
                int ticks = d.intValue();

                if (ticks > 0)
                {
                    BaseValue.edit(this.data, (film) -> film.insertSpace(tick, ticks));
                }
            });

            panel.value.limit(1).integer().setValue(1D);

            this.getContext().replaceContextMenu(panel);
        });

        menu.action(Icons.GEAR, UIKeys.FILM_PLAYER_SETTINGS, () ->
        {
            UIOverlay.addOverlay(this.getContext(), new UIFilmPlayerSettingsOverlayPanel(this.getData(), this.getCursor()));
        });

        menu.action(Icons.HELP, L10n.lang("bbs.ui.film.details.button"), () ->
        {
            UIOverlay.addOverlay(this.getContext(), new UIFilmDetailsOverlayPanel(this.getData()));
        });
    }

    /**
     * Relative move that snaps the scene's first position keyframe onto the
     * player's current position ({@code round} optionally snaps the player's
     * position to whole coordinates) — offered through the move overlay's menu.
     */
    private Vector3d getMoveToPlayerOffset(boolean round)
    {
        ClientPlayerEntity player = MinecraftClient.getInstance().player;

        if (player == null)
        {
            return new Vector3d();
        }

        Vector3d first = this.getFirstReplayPosition();
        double px = round ? Math.round(player.getX()) : player.getX();
        double py = round ? Math.round(player.getY()) : player.getY();
        double pz = round ? Math.round(player.getZ()) : player.getZ();

        return new Vector3d(px - first.x, py - first.y, pz - first.z);
    }

    private Vector3d getFirstReplayPosition()
    {
        Replay selected = this.replayEditor.getReplay();

        if (selected != null && (!selected.keyframes.x.isEmpty() || !selected.keyframes.y.isEmpty() || !selected.keyframes.z.isEmpty()))
        {
            return new Vector3d(
                selected.keyframes.x.isEmpty() ? 0 : selected.keyframes.x.get(0).getValue(),
                selected.keyframes.y.isEmpty() ? 0 : selected.keyframes.y.get(0).getValue(),
                selected.keyframes.z.isEmpty() ? 0 : selected.keyframes.z.get(0).getValue()
            );
        }

        for (Replay replay : this.data.replays.getList())
        {
            if (!replay.keyframes.x.isEmpty() || !replay.keyframes.y.isEmpty() || !replay.keyframes.z.isEmpty())
            {
                return new Vector3d(
                    replay.keyframes.x.isEmpty() ? 0 : replay.keyframes.x.get(0).getValue(),
                    replay.keyframes.y.isEmpty() ? 0 : replay.keyframes.y.get(0).getValue(),
                    replay.keyframes.z.isEmpty() ? 0 : replay.keyframes.z.get(0).getValue()
                );
            }
        }

        return new Vector3d();
    }

    private void openLayoutPresetsMenu()
    {
        this.ensurePresetFiles();

        UIContext context = this.getContext();

        this.layoutPresetsController.openPresets(context, context.mouseX, context.mouseY);
    }

    private void ensurePresetFiles()
    {
        File folder = PresetManager.LAYOUTS.getFolder();

        if (folder != null)
        {
            File file = new File(folder, "dual_timeline.json");

            if (!file.exists())
            {
                try
                {
                    String content = IOUtils.readText(BBSMod.getProvider().getAsset(Link.assets("presets/layouts/dual_timeline.json")));

                    IOUtils.writeText(file, content);
                }
                catch (Exception e)
                {
                    // ignore
                }
            }
        }
    }

    @Override
    public void resize()
    {
        super.resize();
        this.updateTabVisibility();

        if (!this.recorder.isExporting() && !this.dock.isAnySplitterDragging()
            && this.preview.area.w >= 2 && this.preview.area.h >= 2)
        {
            this.preview.applySize();
        }
    }

    /**
     * Builds a queue exporter from all currently-open film tabs and starts it.
     * If a single-film export is already in progress, or no tabs hold a film,
     * the call is a no-op and notifies the user.
     */
    public void startQueueExportFromOpenTabs()
    {
        UIContext context = this.getContext();

        if (this.recorder.isExporting() || this.queueExporter != null)
        {
            return;
        }

        FilmQueueExporter exporter = FilmQueueExporter.fromOpenTabs(this);

        if (exporter == null)
        {
            if (context != null)
            {
                context.notifyError(UIKeys.FILM_RENDER_QUEUE_EMPTY);
            }

            return;
        }

        this.queueExporter = exporter;

        if (context != null)
        {
            context.notifyInfo(UIKeys.FILM_RENDER_QUEUE_STARTED.format(exporter.totalCount()));
        }

        exporter.start();
    }

    /**
     * Invoked by {@link FilmQueueExporter} once it has fully shut down.
     * Guarded so a stale exporter cannot clear a newer one.
     */
    public void clearQueueExporter(FilmQueueExporter exporter)
    {
        if (this.queueExporter == exporter)
        {
            this.queueExporter = null;
        }
    }

    /**
     * Sets BBS fake window size to export resolution (from video settings).
     * Use when starting record, or when entering F1 fullscreen in film panel.
     */
    public static void applyExportSizeToBBS()
    {
        int w = Math.max(2, BBSSettings.videoWidth.get());
        int h = Math.max(2, BBSSettings.videoHeight.get());
        if (w % 2 != 0) w++;
        if (h % 2 != 0) h++;
        BBSRendering.setCustomSize(true, w, h);
    }

    /**
     * Restores BBS fake window size to the preview block size. Call after recording
     * ends so the preview is no longer at export resolution.
     */
    public void restorePreviewSize()
    {
        this.applyPreviewSizeToBBS();
    }

    public boolean isActivelyEditing()
    {
        return this.getContext() != null
            && this.dashboard != null
            && this.dashboard.getPanels() != null
            && this.dashboard.getPanels().panel == this
            && this.canBeSeen();
    }

    /**
     * Applies the preview or export size to BBSRendering. When the camera editor is
     * visible, uses export resolution so the preview matches export proportions.
     * Otherwise uses the UI preview area size. Called when the user finishes resizing
     * the preview, when the panel is laid out, and when switching to/from camera editor.
     */
    private void applyPreviewSizeToBBS()
    {
        if (this.recorder.isExporting() || BBSRendering.isHoldingExportFrame())
        {
            return;
        }

        if (!this.isActivelyEditing())
        {
            return;
        }

        int w;
        int h;

        int previewMode = BBSSettings.editorPreviewSizeMode.get();

        if (previewMode == 1)
        {
            w = Math.max(2, BBSSettings.videoWidth.get());
            h = Math.max(2, BBSSettings.videoHeight.get());
        }
        else if (previewMode == 2)
        {
            w = Math.max(2, BBSSettings.editorPreviewCustomWidth.get());
            h = Math.max(2, BBSSettings.editorPreviewCustomHeight.get());
        }
        else
        {
            float scale = BBSSettings.editorPreviewResolutionScale.get();

            if (this.cameraEditor.isVisible())
            {
                int previewW = Math.max(2, this.preview.area.w);
                int previewH = Math.max(2, this.preview.area.h);
                int exportW = Math.max(2, BBSSettings.videoWidth.get());
                int exportH = Math.max(2, BBSSettings.videoHeight.get());
                Vector2i resized = Vectors.resize(exportW / (float) exportH, previewW, previewH);

                w = Math.max(2, (int) (resized.x * scale));
                h = Math.max(2, (int) (resized.y * scale));
            }
            else
            {
                int previewW = this.preview.area.w;
                int previewH = this.preview.area.h;
                w = Math.max(2, (int) (previewW * scale));
                h = Math.max(2, (int) (previewH * scale));
            }
        }

        if (w % 2 != 0) w++;
        if (h % 2 != 0) h++;

        boolean applied = w != BBSRendering.getVideoWidth() || h != BBSRendering.getVideoHeight();

        if (applied)
        {
            BBSRendering.setCustomSize(true, w, h);
        }
    }
    public void pickClip(Clip clip, UIClipsPanel panel)
    {
        if (panel == this.cameraEditor)
        {
            this.setFlight(false);

            if (clip != null && this.controller != null && this.controller.getPovMode() == UIFilmController.CAMERA_MODE_FREE)
            {
                this.controller.setPov(UIFilmController.CAMERA_MODE_CAMERA);
            }

            if (this.isSeparateCameraTimeline())
            {
                this.selectedMainEditorPanel = this.cameraEditor;
                this.refreshMainEditorVisibility(this.hasFilmInCurrentTab());
            }
        }
    }

    public void registerEditor(UIElement editor)
    {
        if (editor != null && !this.panels.contains(editor))
        {
            this.panels.add(editor);
        }
    }

    private void discoverMainEditors()
    {
        if (this.main != null)
        {
            for (IUIElement child : this.main.getChildren())
            {
                if (child instanceof UIElement element && element != this.cameraEditor)
                {
                    if (!this.panels.contains(element))
                    {
                        this.panels.add(element);
                    }

                    /* Addons (like BBS-POV) commonly size their editor with .full(this.cameraEditor),
                     * which breaks when cameraEditor is mounted in the separate cameraTimeline dock.
                     * Re-anchor any non-camera main editor panel to this.main so it lays out inside main. */
                    if (element != this.replayEditor && this.cameraEditor != null && element.getFlex().relative == this.cameraEditor.area)
                    {
                        element.full(this.main);
                        element.resize();
                    }
                }
            }
        }
    }

    private boolean isPovEditorVisible()
    {
        return this.selectedMainEditorPanel != null
            && this.selectedMainEditorPanel != this.cameraEditor
            && this.selectedMainEditorPanel != this.replayEditor
            && this.selectedMainEditorPanel.isVisible()
            && "Glaxium.POV.editor.UIPovEditor".equals(this.selectedMainEditorPanel.getClass().getName());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void selectPovSection(String sectionName)
    {
        if (!this.isPovEditorVisible())
        {
            return;
        }

        try
        {
            Class<?> editorClass = this.selectedMainEditorPanel.getClass();
            Class<?> sectionClass = Class.forName("Glaxium.POV.editor.UIPovEditor$Section", false, editorClass.getClassLoader());
            Object section = Enum.valueOf((Class<? extends Enum>) sectionClass, sectionName);
            java.lang.reflect.Method setSection = editorClass.getDeclaredMethod("setSection", sectionClass);

            setSection.setAccessible(true);
            setSection.invoke(this.selectedMainEditorPanel, section);
            UIUtils.playClick();
        }
        catch (Throwable ignored)
        {}
    }

    public void cycleEditors()
    {
        this.discoverMainEditors();

        if (this.isSeparateCameraTimeline())
        {
            List<UIElement> nonCameraPanels = new ArrayList<>();

            for (UIElement panel : this.panels)
            {
                if (panel != this.cameraEditor && !nonCameraPanels.contains(panel))
                {
                    nonCameraPanels.add(panel);
                }
            }

            if (nonCameraPanels.isEmpty())
            {
                return;
            }

            UIElement current = this.getActiveNonCameraEditor();
            int currentIndex = nonCameraPanels.indexOf(current);
            int nextIndex = currentIndex >= 0 ? (currentIndex + 1) % nonCameraPanels.size() : 0;

            this.showPanel(nonCameraPanels.get(nextIndex));
        }
        else
        {
            this.showPanel(MathUtils.cycler(this.getPanelIndex() + 1, this.panels));
        }
    }

    public int getPanelIndex()
    {
        this.discoverMainEditors();

        if (this.isSeparateCameraTimeline() && this.selectedMainEditorPanel != null)
        {
            int index = this.panels.indexOf(this.selectedMainEditorPanel);

            if (index >= 0)
            {
                return index;
            }
        }

        for (int i = 0; i < this.panels.size(); i++)
        {
            UIElement panel = this.panels.get(i);

            if (this.isSeparateCameraTimeline() && panel == this.cameraEditor)
            {
                continue;
            }

            if (panel.isVisible())
            {
                return i;
            }
        }

        return -1;
    }

    public void showPanel(int index)
    {
        this.discoverMainEditors();

        if (index >= 0 && index < this.panels.size())
        {
            this.showPanel(this.panels.get(index));
        }
    }

    public void showPanel(UIElement element)
    {
        this.discoverMainEditors();
        this.cameraEditor.clips.embedView(null);

        EditorLayoutNode previousRoot = this.getCurrentFilmLayoutRoot();
        UIElement previousPanel = null;
        int index = this.getPanelIndex();

        if (index >= 0 && index < this.panels.size())
        {
            previousPanel = this.panels.get(index);
        }
        else if (this.isSeparateCameraTimeline())
        {
            previousPanel = this.getActiveNonCameraEditor();
        }

        if (previousPanel != null)
        {
            this.captureTimelineViewport(previousPanel);
        }

        this.selectedMainEditorPanel = element;
        if (element != this.cameraEditor)
        {
            this.lastMainEditorPanel = element;
        }

        if (this.isSeparateCameraTimeline())
        {
            String targetPanelId = element == this.cameraEditor ? PANEL_CAMERA_TIMELINE_ID : PANEL_MAIN_ID;

            if (!this.dock.isPanelActive(targetPanelId))
            {
                this.dock.unhidePanel(targetPanelId);
            }
        }

        /* Switching editors switches the layout tree too when each one is bound to its own. */
        if (previousRoot != this.getCurrentFilmLayoutRoot())
        {
            this.dock.refresh();
        }
        else
        {
            this.refreshMainEditorVisibility(this.hasFilmInCurrentTab());
        }

        this.applyTimelineViewport(element);
        this.preview.applySize();

        this.resize();

        if (this.isFlying())
        {
            this.toggleFlight();
        }
    }

    public List<UIElement> getPanels()
    {
        return new ArrayList<>(this.panels);
    }

    public double getTimelineXMin()
    {
        return this.timelineXMin;
    }

    public double getTimelineXMax()
    {
        return this.timelineXMax;
    }

    public void setTimelineViewport(double min, double max)
    {
        this.timelineXMin = min;
        this.timelineXMax = max;
    }

    public UITimelineCanvas getActiveTimeline(UIElement panel)
    {
        if (panel instanceof ITimelineProvider provider)
        {
            return provider.getActiveTimeline();
        }

        if (panel == this.cameraEditor)
        {
            return this.cameraEditor != null ? this.cameraEditor.clips : null;
        }

        if (panel == this.replayEditor)
        {
            return this.replayEditor != null ? this.replayEditor.getActiveTimeline() : null;
        }

        if (panel != null)
        {
            try
            {
                java.lang.reflect.Method method = panel.getClass().getMethod("getActiveTimeline");
                Object result = method.invoke(panel);
                if (result instanceof UITimelineCanvas canvas)
                {
                    return canvas;
                }
            }
            catch (Throwable ignored)
            {}
        }

        return null;
    }

    public void captureTimelineViewport(UIElement panel)
    {
        UITimelineCanvas timeline = this.getActiveTimeline(panel);

        if (timeline != null && timeline.getXAxis() != null)
        {
            timeline.getXAxis().updateZoom();
            timeline.getXAxis().stopZoom();
            this.timelineXMin = timeline.getXAxis().getMinValue();
            this.timelineXMax = timeline.getXAxis().getMaxValue();
        }
    }

    public void applyTimelineViewport(UIElement panel)
    {
        if (Double.isNaN(this.timelineXMin) || Double.isNaN(this.timelineXMax) || this.timelineXMin >= this.timelineXMax)
        {
            return;
        }

        if (panel instanceof ITimelineProvider provider)
        {
            provider.applyTimelineView(this.timelineXMin, this.timelineXMax);
            return;
        }

        UITimelineCanvas timeline = this.getActiveTimeline(panel);

        if (timeline != null && timeline.getXAxis() != null)
        {
            timeline.getXAxis().stopZoom();
            timeline.getXAxis().view(this.timelineXMin, this.timelineXMax);
        }

        if (panel == this.replayEditor && this.isSeparateFormTimeline() && this.replayEditor.getPoseKeyframeEditor() != null)
        {
            this.replayEditor.getPoseKeyframeEditor().view.getXAxis().stopZoom();
            this.replayEditor.getPoseKeyframeEditor().view.getXAxis().view(this.timelineXMin, this.timelineXMax);
        }
    }

    private void captureTimelineScroll()
    {
        if (this.data == null || this.data.getId() == null)
        {
            return;
        }

        String id = this.data.getId();

        this.cameraScrolls.save(id, this.cameraEditor.clips.vertical.getScroll());
        this.actionScrolls.save(id, this.actionEditor.clips.vertical.getScroll());

        if (this.replayEditor.keyframeEditor != null)
        {
            this.replayScrolls.save(id, this.replayEditor.keyframeEditor.view.getDopeSheet().getYAxis().getScroll());
        }

        if (this.isSeparateFormTimeline() && this.replayEditor.getPoseKeyframeEditor() != null)
        {
            this.poseScrolls.save(id, this.replayEditor.getPoseKeyframeEditor().view.getDopeSheet().getYAxis().getScroll());
        }
    }

    private void restoreTimelineScroll()
    {
        if (this.data == null || this.data.getId() == null)
        {
            return;
        }

        String id = this.data.getId();

        if (this.cameraScrolls.has(id))
        {
            this.restoreClipsScroll(this.cameraEditor.clips, this.cameraScrolls.get(id));
        }

        if (this.actionScrolls.has(id))
        {
            this.restoreClipsScroll(this.actionEditor.clips, this.actionScrolls.get(id));
        }

        if (this.replayScrolls.has(id) && this.replayEditor.keyframeEditor != null)
        {
            this.replayEditor.keyframeEditor.view.getDopeSheet().getYAxis().setScroll(this.replayScrolls.get(id));
        }

        if (this.isSeparateFormTimeline() && this.poseScrolls.has(id) && this.replayEditor.getPoseKeyframeEditor() != null)
        {
            this.replayEditor.getPoseKeyframeEditor().view.getDopeSheet().getYAxis().setScroll(this.poseScrolls.get(id));
        }
    }

    private void restoreClipsScroll(UIClips clips, double scroll)
    {
        if (clips.getClips() == null)
        {
            return;
        }

        /* Scroll size depends on the freshly loaded clips, so recompute it before clamping the restored scroll. */
        clips.updateScrollSize();
        clips.vertical.setScroll(scroll);
    }

    public UIFilmController getController()
    {
        return this.controller;
    }

    public UIFilmUndoHandler getUndoHandler()
    {
        return this.undoHandler;
    }

    public RunnerCameraController getRunner()
    {
        return this.runner;
    }

    @Override
    protected UICRUDOverlayPanel createOverlayPanel()
    {
        UIFilmOverlayPanel crudPanel = new UIFilmOverlayPanel(this.getTitle(), this, this::pickData);

        this.duplicateFilm = new UIIcon(Icons.SCENE, (b) ->
        {
            UIPromptPopup panel = new UIPromptPopup(
                UIKeys.GENERAL_DUPE,
                UIKeys.PANELS_MODALS_DUPE,
                (str) -> this.dupeData(crudPanel.namesList.getPath(str).toString())
            );

            panel.verb(UIKeys.GENERAL_DUPE);
            panel.text.setText(crudPanel.namesList.getCurrentFirst().getLast());
            panel.text.filename();

            this.getContext().replaceContextMenu(panel);
        });

        crudPanel.icons.add(this.duplicateFilm);

        return crudPanel;
    }

    private void dupeData(String name)
    {
        if (this.getData() != null && !this.overlay.namesList.hasInHierarchy(name))
        {
            this.save();
            this.overlay.namesList.addFile(name);

            Film data = this.createDuplicateFilm(name, this.data);

            this.fill(data);
            this.setCursor(0);
            this.save();
        }
    }

    private Film createDuplicateFilm(String name, Film source)
    {
        Film data = new Film();
        int tick = this.getCursor();

        data.setId(name);
        data.stampCreationTimeNow();

        data.hp.set(source.hp.get());
        data.hunger.set(source.hunger.get());
        data.xpLevel.set(source.xpLevel.get());
        data.xpProgress.set(source.xpProgress.get());
        data.mobRecordingRadius.set(source.mobRecordingRadius.get());
        data.replayCategories.copy(source.replayCategories);

        /* Trim and shift camera and audio clips */
        this.trimAndShiftClips(source.camera, data.camera, tick);

        boolean hasCameraClip = false;

        for (Clip clip : data.camera.getClips(0))
        {
            if (!(clip instanceof AudioClip))
            {
                hasCameraClip = true;
                break;
            }
        }

        if (!hasCameraClip)
        {
            Position position = new Position();
            IdleClip idle = new IdleClip();

            position.set(this.getCamera());
            idle.duration.set(BBSSettings.getDefaultDuration());
            idle.position.set(position);
            idle.layer.set(data.camera.findFreeLayer(idle));
            data.camera.addClip(idle);
        }

        /* Shift markers */
        for (FilmMarker marker : source.markers.getAllTyped())
        {
            if (marker.tick.get() >= tick)
            {
                FilmMarker copy = data.markers.addMarker(marker.tick.get() - tick, IKey.constant(marker.title.get()));
                copy.title.set(marker.title.get());
                copy.color.set(marker.color.get());
            }
        }

        /* Trim and shift replays */
        for (Replay replay : source.replays.getList())
        {
            Replay copy = new Replay(replay.getId());

            copy.form.set(FormUtils.copy(replay.form.get()));
            copy.label.set(replay.label.get());
            copy.category.set(replay.category.get());
            copy.nameTag.set(replay.nameTag.get());
            copy.nameTagHeight.set(replay.nameTagHeight.get());
            copy.enabled.set(replay.enabled.get());
            copy.actor.set(replay.actor.get());
            copy.actorPickup.set(replay.actorPickup.get());
            copy.fp.set(replay.fp.get());
            copy.relative.set(replay.relative.get());
            copy.relativeOffset.set(replay.relativeOffset.get().copy());
            copy.shadow.set(replay.shadow.get());
            copy.shadowSize.set(replay.shadowSize.get());
            copy.shadowFollow.set(replay.shadowFollow.get());
            copy.shadowOffset.set(replay.shadowOffset.get().copy());
            copy.looping.set(replay.looping.get());
            copy.anchor.set(replay.anchor.get().copy());
            copy.axesPreview.set(replay.axesPreview.get());
            copy.axesPreviewBone.set(replay.axesPreviewBone.get());

            for (KeyframeChannel<?> channel : replay.keyframes.getChannels())
            {
                if (!channel.isEmpty())
                {
                    KeyframeChannel newChannel = (KeyframeChannel) copy.keyframes.get(channel.getId());
                    trimAndShiftChannel(channel, newChannel, tick);
                }
            }

            for (Map.Entry<TrackId, KeyframeChannel> entry : replay.properties.tracks.entrySet())
            {
                KeyframeChannel channel = entry.getValue();

                if (channel.isEmpty())
                {
                    continue;
                }

                KeyframeChannel newChannel = new KeyframeChannel(channel.getId(), channel.getFactory());
                trimAndShiftChannel(channel, newChannel, tick);

                if (!newChannel.isEmpty())
                {
                    copy.properties.put(entry.getKey(), newChannel);
                }
            }

            this.trimAndShiftClips(replay.actions, copy.actions, tick);

            data.replays.add(copy);
        }

        return data;
    }

    private void trimAndShiftClips(Clips sourceClips, Clips targetClips, int splitTick)
    {
        for (Clip clip : sourceClips.get())
        {
            int start = clip.tick.get();
            int dur = clip.duration.get();
            int end = start + dur;

            if (end <= splitTick)
            {
                continue;
            }

            if (start >= splitTick)
            {
                Clip copy = clip.copy();
                copy.tick.set(start - splitTick);
                targetClips.addClip(copy);
            }
            else
            {
                int offset = splitTick - start;
                Clip breakdown = clip.breakDown(offset);

                if (breakdown != null)
                {
                    breakdown.tick.set(0);
                    targetClips.addClip(breakdown);
                }
                else
                {
                    Clip copy = clip.copy();
                    copy.tick.set(0);
                    copy.duration.set(end - splitTick);
                    targetClips.addClip(copy);
                }
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void trimAndShiftChannel(KeyframeChannel sourceChannel, KeyframeChannel targetChannel, int splitTick)
    {
        if (sourceChannel.isEmpty())
        {
            return;
        }

        Object valueAtSplit = sourceChannel.interpolate(splitTick);
        KeyframeSegment segment = sourceChannel.findSegment(splitTick);
        int firstIndex = targetChannel.insert(0, valueAtSplit);
        Keyframe firstKf = (Keyframe) targetChannel.get(firstIndex);

        if (firstKf != null && segment != null && segment.a != null)
        {
            firstKf.copyOverExtra(segment.a);
        }

        for (Object obj : sourceChannel.getKeyframes())
        {
            Keyframe kf = (Keyframe) obj;

            if (kf.getTick() > splitTick)
            {
                float newTick = kf.getTick() - splitTick;
                Object val = kf.getFactory() != null ? kf.getFactory().copy(kf.getValue()) : kf.getValue();
                int idx = targetChannel.insert(newTick, val);
                Keyframe inserted = (Keyframe) targetChannel.get(idx);

                if (inserted != null)
                {
                    inserted.copyOverExtra(kf);
                }
            }
        }

        for (Object obj : sourceChannel.getLoops())
        {
            KeyframeLoop loop = (KeyframeLoop) obj;

            if (loop.end() <= splitTick)
            {
                continue;
            }

            float start = Math.max(0, loop.start() - splitTick);
            float sourceEnd = Math.max(0, loop.sourceEnd() - splitTick);
            float end = loop.end() - splitTick;
            KeyframeLoop newLoop = new KeyframeLoop(loop.id(), start, sourceEnd, end);

            if (newLoop.isValid())
            {
                targetChannel.putLoop(newLoop);
            }
        }
    }

    /**
     * Runs for every panel the dashboard owns, not just the one being looked at - so nothing here may
     * touch the world. Playback is started from {@link #enterEditing()} instead: a film left open in
     * this panel used to be replayed into the world the moment any BBS screen was opened, damage
     * control and all, while the user was in the model editor.
     */
    private void pickUpRecording()
    {
        Recorder recorder = BBSModClient.getFilms().stopRecording();

        if (recorder != null && !recorder.hasNotStarted())
        {
            this.applyRecordedKeyframes(recorder, this.data);
        }
    }

    public void receiveActions(String filmId, int replayId, int tick, BaseType clips)
    {
        Film film = this.data;

        if (film != null && film.getId().equals(filmId) && CollectionUtils.inRange(film.replays.getList(), replayId))
        {
            BaseValue.edit(film.replays.getList().get(replayId), IValueListener.FLAG_UNMERGEABLE, (replay) ->
            {
                Clips newClips = new Clips("", BBSMod.getFactoryActionClips());

                newClips.fromData(clips);
                replay.actions.copyOver(newClips, tick);
            });
        }

        this.save();
    }

    public void applyRecordedKeyframes(Recorder recorder, Film film)
    {
        int replayId = recorder.exception;
        Replay rp = CollectionUtils.getSafe(film.replays.getList(), replayId);

        recorder.keyframes.compressItemChannels();

        if (rp != null)
        {
            BaseValue.edit(film, (f) ->
            {
                rp.keyframes.copyOver(recorder.keyframes, 0);
                rp.keyframes.syncFormArmorKeyframes(rp.form.get());

                f.hp.set(recorder.hp);
                f.hunger.set(recorder.hunger);
                f.xpLevel.set(recorder.xpLevel);
                f.xpProgress.set(recorder.xpProgress);
            });
        }

        this.applyRecordedMobs(recorder, film);
    }

    /**
     * Turn every mob captured during recording into its own replay (with a mob form
     * and the recorded position/rotation keyframes), then refresh the replay list.
     */
    private void applyRecordedMobs(Recorder recorder, Film film)
    {
        if (recorder.mobs.isEmpty())
        {
            return;
        }

        BaseValue.edit(film, (f) ->
        {
            for (Recorder.RecordedMob mob : recorder.mobs)
            {
                Replay replay = f.replays.addReplay();

                mob.keyframes.compressItemChannels();

                replay.category.set("");
                replay.form.set(mob.form);
                replay.keyframes.copyOver(mob.keyframes, 0);
            }
        });

        this.replayEditor.replaysList.replays.refreshReplayList();
        this.controller.createEntities();
    }

    private void enterEditing()
    {
        /* This also fires while the dashboard is being lazily constructed (the
         * teleport/record keybinds create it on first use), at which point there's no
         * context and the editor isn't actually shown. Running the side effects below
         * there leaks editor state into the plain world — most importantly it adds the
         * film camera controller (runner) to the GLOBAL camera controller, which then
         * hijacks the world view and is never removed (the screen is never closed),
         * freezing the screen until another BBS screen resets the camera controller.
         * So only do this once the panel is genuinely on screen. */
        if (this.getContext() == null)
        {
            return;
        }

        /* The editor renders the film itself again, so the frame it left standing in the world when
         * it last closed (see freezeFrame) has to go, or it would double every replay. */
        if (this.data != null)
        {
            BBSModClient.getFilms().unfreeze(this.data.getId());
        }

        BBSRendering.setCustomSize(true);
        MorphRenderer.hidePlayer = true;

        CameraController cameraController = this.getCameraController();

        this.fillData();
        this.setFlight(false);
        cameraController.add(this.runner);

        this.getContext().menu.getRoot().add(this.secretPlay);

        /* The server drives the film - actors, actions, damage control - only while the editor is the
         * panel on screen, so this is where playback is picked up and disappear() is where it is let go. */
        this.notifyServer(ActionState.RESTART);
        this.applyPreviewSizeToBBS();
    }

    /**
     * Leaving the screen. The world effects are not undone here: an editor that was on screen has
     * already been through {@link #leaveEditing()} by the time this runs (see
     * {@code UIDashboardPanels.close}), and one that was not never put them up.
     */
    private void leaveScreen()
    {
        this.setSequenceSound(null);

        if (this.queueExporter != null)
        {
            this.queueExporter.cancel();
        }

        if (this.recorder.isExporting())
        {
            this.recorder.cancel();
        }

        this.cameraEditor.embedView(null);
        this.replayEditor.close();

        this.freezeFrame();
    }

    /**
     * Opt-in: instead of vanishing with the editor, the tick that was on screen stays in the world,
     * handed over to a controller that keeps rendering it (see {@link FrozenFilmController}).
     *
     * <p>Only when the film editor is the panel being looked at &mdash; {@link #leaveScreen()} runs
     * for every panel the dashboard owns, so a film nobody had open must not pop into the world on
     * the way out of, say, the model editor. For the same reason a frame frozen on an earlier exit
     * is left alone there: it is taken down when the editor genuinely comes back (see
     * {@link #enterEditing()}).
     */
    private void freezeFrame()
    {
        /* No world to leave the frame in: the editor's screen is also torn down on disconnect, and
         * the replay entities the frozen controller builds would have nowhere to live. */
        if (this.data == null || MinecraftClient.getInstance().world == null || this.dashboard.getPanels().panel != this)
        {
            return;
        }

        if (BBSSettings.editorKeepFrameOnExit.get())
        {
            /* "Freeze when paused" ruled the forms on a stopped timeline while the editor was open,
             * so it rules them once the frame is left behind too — isPaused() is that toggle off. */
            BBSModClient.getFilms().freeze(this.data, this.getCursor(), this.controller.isPaused());
        }
        else
        {
            BBSModClient.getFilms().unfreeze(this.data.getId());
        }
    }

    private void leaveEditing()
    {
        if (this.sequenceSound != null)
        {
            this.sequenceSound.stop();
        }

        BBSRendering.setCustomSize(false);
        MorphRenderer.hidePlayer = false;

        this.setFlight(false);
        this.getCameraController().remove(this.runner);

        this.disableContext();
        this.secretPlay.removeFromParent();
        CameraFollow.stop();

        this.notifyServer(ActionState.STOP);
    }

    private void disableContext()
    {
        this.runner.getContext().shutdown();
    }

    @Override
    public boolean needsBackground()
    {
        return false;
    }

    @Override
    public boolean isOpaquePanel()
    {
        return true;
    }

    @Override
    public boolean canPause()
    {
        return false;
    }

    @Override
    public boolean canRefresh()
    {
        return false;
    }

    @Override
    public ContentType getType()
    {
        return ContentType.FILMS;
    }

    @Override
    public IKey getTitle()
    {
        return UIKeys.FILM_TITLE;
    }

    @Override
    public IKey getCreateLabel()
    {
        return UIKeys.FILM_LANDING_NEW;
    }

    @Override
    public IKey getListLabel()
    {
        return UIKeys.FILM_LANDING_LIST;
    }

    @Override
    public void fillDefaultData(Film data)
    {
        super.fillDefaultData(data);

        IdleClip clip = new IdleClip();
        Camera camera = new Camera();
        MinecraftClient mc = MinecraftClient.getInstance();

        camera.set(mc.player, MathUtils.toRad(mc.options.getFov().getValue()));

        clip.layer.set(8);
        clip.duration.set(BBSSettings.getDefaultDuration());
        clip.fromCamera(camera);
        data.camera.addClip(clip);

        data.stampCreationTimeNow();

        this.newFilm = true;
    }

    @Override
    public void fill(Film data)
    {
        this.notifyServer(ActionState.STOP);
        this.captureTimelineScroll();
        super.fill(data);
        this.restoreTimelineScroll();
        this.notifyServer(ActionState.RESTART);
    }

    @Override
    protected void fillData(Film data)
    {
        if (this.data != null)
        {
            this.disableContext();
        }

        if (data != null)
        {
            this.undoHandler = new UIFilmUndoHandler(this);

            data.preCallback(this.undoHandler::handlePreValues);
        }
        else
        {
            this.undoHandler = null;
        }

        /* Everything left in the film menu needs an open film, and so does the layout it locks */
        this.openFilmMenu.setEnabled(data != null);
        this.layoutLock.setEnabled(data != null);
        this.openCameraEditor.setEnabled(data != null);
        this.openReplayEditor.setEnabled(data != null);
        this.duplicateFilm.setEnabled(data != null);

        this.actionEditor.setClips(null);
        this.runner.setWork(data == null ? null : data.camera);
        this.cameraEditor.setClips(data == null ? null : data.camera);
        this.replayEditor.setFilm(data);
        this.cameraEditor.pickClip(null);

        this.fillData();
        this.controller.createEntities();

        if (this.newFilm)
        {
            Clip main = this.data.camera.get(0);

            this.cameraEditor.clips.setSelected(main);
            this.cameraEditor.pickClip(main);
        }

        this.entered = data != null;
        this.newFilm = false;

        if (data != null)
        {
            this.filmUserActivity.onFilmOpened();
            PlayerUtils.applyWorldTime(data.worldTime.get());
        }
        else
        {
            this.filmUserActivity.reset();
        }

        this.updateTabVisibility();
    }

    public void undo()
    {
        this.flushUndo();

        if (this.data != null && this.undoHandler.getUndoManager().undo(this.data)) UIUtils.playClick();
    }

    public void redo()
    {
        this.flushUndo();

        if (this.data != null && this.undoHandler.getUndoManager().redo(this.data)) UIUtils.playClick();
    }

    /**
     * Put a recording that is still being collected into the history before the history is walked
     * or shown — a take in flight is one entry, but it is not in the list until it is sealed.
     */
    public void flushUndo()
    {
        if (this.undoHandler != null)
        {
            this.undoHandler.submitUndo(true);
        }
    }

    public boolean isFlying()
    {
        return this.dashboard.orbitUI.canControl();
    }

    public void toggleFlight()
    {
        this.setFlight(!this.isFlying());
    }

    /**
     * Set flight mode
     */
    public void setFlight(boolean flight)
    {
        if (flight)
        {
            this.controller.stopGizmoInteraction();
        }

        if (!this.isRunning() || !flight)
        {
            if (!flight)
            {
                /* Only a flight over the editor's own view hands its FOV to the setting: flying
                 * the film's camera sets the clip's FOV, and the orbit keeps its own. Checked at
                 * both ends, so switching modes mid-flight doesn't carry it across either. */
                if (this.isFlying() && this.flightOverOrbit && this.controller.orbit.enabled)
                {
                    this.persistFlightFov();
                }

                if (this.undoHandler != null)
                {
                    this.undoHandler.getUndoManager().markLastUndoNoMerging();
                }
                else
                {
                    this.lastPosition.set(Position.ZERO);
                }
            }
            else
            {
                if (this.cameraEditor.getClip() != null && this.cameraEditor.isVisible() && (this.selectedMainEditorPanel == this.cameraEditor || !this.isSeparateCameraTimeline()) && this.controller.getPovMode() == UIFilmController.CAMERA_MODE_FREE)
                {
                    this.controller.setPov(UIFilmController.CAMERA_MODE_CAMERA);
                }

                this.flightOverOrbit = this.controller.orbit.enabled;
                this.lastPosition.set(Position.ZERO);
                this.dashboard.orbit.apply(this.position);
            }

            this.runner.setManual(flight ? this.position : null);
            this.dashboard.orbitUI.setControl(flight);

            if (flight && this.cameraEditor.getClip() != null && this.cameraEditor.isVisible() && (this.controller.getPovMode() != UIFilmController.CAMERA_MODE_FREE || this.selectedMainEditorPanel == this.cameraEditor))
            {
                Position current = new Position(this.getCamera());

                this.cameraEditor.editClip(current);
                this.lastPosition.set(current);
            }
        }
    }

    private void persistFlightFov()
    {
        if (BBSSettings.fov != null)
        {
            BBSSettings.fov.set(this.position.angle.fov);
        }
    }

    public Vector2i getLoopingRange()
    {
        Clip clip = this.cameraEditor.getClip();

        int min = -1;
        int max = -1;

        if (clip != null)
        {
            min = clip.tick.get();
            max = min + clip.duration.get();
        }

        UIClips clips = this.cameraEditor.clips;

        if (clips.loopMin != clips.loopMax && clips.loopMin >= 0 && clips.loopMin < clips.loopMax)
        {
            min = clips.loopMin;
            max = clips.loopMax;
        }

        max = Math.min(max, this.data.camera.calculateDuration());

        return new Vector2i(min, max);
    }

    @Override
    public void update()
    {
        if (this.getContext() != null && this.secretPlay.getParent() == null)
        {
            this.getContext().menu.getRoot().add(this.secretPlay);
        }

        this.playerToCamera = BBSSettings.editorPlayerFollowsCamera.get();
        this.controller.update();
        this.updateRestartOnSeek();

        if (!ExportPlayerLock.isLocked())
        {
            if (this.playerToCamera && this.data != null && !this.controller.isControlling())
            {
                CameraFollow.follow(this.getCamera());
            }
            else
            {
                CameraFollow.stop();
            }
        }

        super.update();
    }

    /* Rendering code */

    @Override
    public void renderPanelBackground(UIContext context)
    {
        super.renderPanelBackground(context);

        Texture texture = BBSRendering.getPreviewTexture();

        if (texture != null)
        {
            context.batcher.box(0, 0, context.menu.width, context.menu.height, Colors.A100);

            int w = context.menu.width;
            int h = context.menu.height;
            Vector2i resize = Vectors.resize(texture.width / (float) texture.height, w, h);
            Area area = new Area();

            area.setSize(resize.x, resize.y);
            area.setPos((w - area.w) / 2, (h - area.h) / 2);

            context.batcher.texturedBox(texture.id, Colors.WHITE, area.x, area.y, area.w, area.h, 0, texture.height, texture.width, 0, texture.width, texture.height);
        }

        this.updateLogic(context);
    }

    /**
     * Draw everything on the screen
     */
    @Override
    public void render(UIContext context)
    {
        if (this.lastTime == 0)
        {
            this.lastTime = System.currentTimeMillis();
        }

        long now = System.currentTimeMillis();
        long diff = now - this.lastTime;

        this.lastTime = now;

        if (this.getData() != null)
        {
            MinecraftClient mc = MinecraftClient.getInstance();

            if (this.filmUserActivity.shouldAccumulateActiveTime(mc, context, now))
            {
                this.timeSpentActiveAccumulator += diff;
            }

            /* Batch updates to once per second to avoid undo history pollution
             * and reduce set() overhead; display already refreshes every 1s */
            if (this.timeSpentActiveAccumulator >= 1000)
            {
                long ticks = (long) (this.timeSpentActiveAccumulator / 50);

                this.getData().timeSpentActive.set(this.getData().timeSpentActive.get() + ticks);
                this.timeSpentActiveAccumulator -= ticks * 50;
            }
        }

        /* The mouse is the flight camera's while free look is on: only in flight, and only
         * when nothing else needs it - an overlay that has to be clicked through, or an actor
         * whose head that very same movement would be turning. */
        this.dashboard.orbitUI.setFreeLook(this.isFlying()
            && BBSSettings.editorFlightFreeLook.get()
            && !this.controller.isControlling()
            && !UIOverlay.has(context));

        /* Both hide the pointer, so there is no cursor for the interface to answer to - a
         * button lighting up under a mouse that isn't there reads as a ghost. */
        if (this.controller.isControlling() || this.dashboard.orbitUI.isFreeLook())
        {
            context.mouseX = context.mouseY = -1;
        }

        this.controller.orbit.update(context);

        if (this.undoHandler != null)
        {
            this.undoHandler.submitUndo();
        }

        if (this.queueExporter != null)
        {
            this.queueExporter.tick(context);
        }

        this.updateLogic(context);
        this.followCursor(context);

        this.area.render(context.batcher, BBSSettings.baseSurface());

        if (this.editor.isVisible())
        {
            this.preview.area.render(context.batcher, Colors.A75);
        }

        BBSSettings.lightInputs = true;

        try
        {
            super.render(context);
        }
        finally
        {
            BBSSettings.lightInputs = false;
        }

        if (this.entered)
        {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            Vec3d pos = player.getPos();
            Vector3d cameraPos = this.camera.position;
            double distance = cameraPos.distance(pos.x, pos.y, pos.z);
            int value = MinecraftClient.getInstance().options.getViewDistance().getValue();

            if (distance > value * 12)
            {
                this.getContext().notifyError(UIKeys.FILM_TELEPORT_DESCRIPTION);
            }

            this.entered = false;
        }
    }

    /**
     * Update logic for such components as repeat fixture, minema recording,
     * sync mode, flight mode, etc.
     */
    private void updateLogic(UIContext context)
    {
        Clip clip = this.cameraEditor.getClip();

        /* Loop fixture */
        if (BBSSettings.editorLoop.get() && this.isRunning())
        {
            Vector2i loop = this.getLoopingRange();
            int min = loop.x;
            int max = loop.y;
            int ticks = this.getCursor();

            if (!this.recorder.isRecording() && !this.controller.isRecording() && min >= 0 && max >= 0 && min < max && (ticks >= max - 1 || ticks < min))
            {
                this.setCursor(min);
            }
        }

        /* Animate flight mode */
        if (this.dashboard.orbitUI.canControl())
        {
            this.dashboard.orbit.apply(this.position);

            Position current = new Position(this.getCamera());
            boolean check = this.flightEditTime.check();

            if (this.cameraEditor.getClip() != null && this.cameraEditor.isVisible() && (this.controller.getPovMode() != UIFilmController.CAMERA_MODE_FREE || this.selectedMainEditorPanel == this.cameraEditor))
            {
                if (this.selectedMainEditorPanel == this.cameraEditor && this.controller.getPovMode() == UIFilmController.CAMERA_MODE_FREE)
                {
                    this.controller.setPov(UIFilmController.CAMERA_MODE_CAMERA);
                }

                if (!this.lastPosition.equals(current) && check)
                {
                    this.cameraEditor.editClip(current);
                }
            }

            if (check)
            {
                this.lastPosition.set(current);
            }
        }
        else
        {
            this.dashboard.orbit.setup(this.getCamera());
        }

        /* Rewind playback back to 0 */
        if (this.lastRunning && !this.isRunning())
        {
            this.lastRunning = this.runner.isRunning();

            if (BBSSettings.editorRewind.get())
            {
                this.setCursor(0);
                this.notifyServer(ActionState.RESTART);
            }
        }
    }

    @Override
    public void startRenderFrame(float tickDelta)
    {
        super.startRenderFrame(tickDelta);

        this.controller.startRenderFrame(tickDelta);
    }

    /**
     * The camera the world on screen was drawn with: its projection, rotation and position as of
     * the last world pass. Overlays drawn over the picture in the interface pass (the motion path,
     * the camera's frustum, the markup) project through this one, not {@link #getCamera}: the
     * live camera's smoothing moves on in the interface pass, after the world was drawn, so an
     * overlay following it would run a frame ahead of the picture while the camera moves.
     */
    public Camera getDrawnCamera()
    {
        return this.hasDrawnCamera ? this.drawnCamera : this.getCamera();
    }

    @Override
    public void renderInWorld(WorldRenderContext context)
    {
        super.renderInWorld(context);

        if (!BBSRendering.isIrisShadowPass())
        {
            this.lastProjection.set(RenderSystem.getProjectionMatrix());
            this.lastView.set(context.matrixStack().peek().getPositionMatrix());

            Vec3d eye = context.camera().getPos();

            this.drawnCamera.copy(this.getCamera());
            this.drawnCamera.projection.set(this.lastProjection);
            this.drawnCamera.view.set(this.lastView);
            this.drawnCamera.position.set(eye.x, eye.y, eye.z);
            this.hasDrawnCamera = true;
        }

        this.controller.renderFrame(context);
    }

    /* The sound of a sequence */

    /**
     * Bring the sound of a sequence along (see {@link SequenceSound}), or take it away with null.
     */
    public void setSequenceSound(SequenceSound sound)
    {
        if (this.sequenceSound != null)
        {
            this.sequenceSound.stop();
        }

        this.sequenceSound = sound;
    }

    /**
     * Play the sequence's sound on the film's tick, while the film it was brought for is open.
     */
    public void applySequenceSound(int ticks, float transition, boolean playing)
    {
        if (this.sequenceSound == null)
        {
            return;
        }

        if (this.data != null && this.data.getId().equals(this.sequenceSound.filmId))
        {
            this.sequenceSound.apply(ticks, transition, playing);
        }
        else
        {
            this.sequenceSound.stop();
        }
    }

    /* IUICameraWorkDelegate implementation */

    public void notifyServer(ActionState state)
    {
        if (this.data == null || !ClientNetwork.isIsBBSModOnServer())
        {
            return;
        }

        String id = this.data.getId();
        int tick = this.getCursor();

        ClientNetwork.sendActionState(id, state, tick);
    }

    /* IUIClipsOwner implementation */

    @Override
    public Film getFilm()
    {
        return this.data;
    }

    @Override
    public void markLastUndoNoMerging()
    {
        this.undoHandler.getUndoManager().markLastUndoNoMerging();
    }

    @Override
    public Camera getCamera()
    {
        return this.camera;
    }

    public Camera getWorldCamera()
    {
        return BBSModClient.getCameraController().camera;
    }

    public CameraController getCameraController()
    {
        return BBSModClient.getCameraController();
    }

    @Override
    public int getCursor()
    {
        return this.runner.ticks;
    }

    @Override
    public void setCursor(int value)
    {
        this.setCursor((float) value);
    }

    @Override
    public float getCursor(float transition)
    {
        return this.runner.getCursor(transition);
    }

    @Override
    public void setCursor(float value)
    {
        int ticks = (int) Math.max(0F, value);
        boolean moved = ticks != this.runner.ticks;

        this.flightEditTime.mark();
        this.lastPosition.set(Position.ZERO);

        this.runner.setCursor(value);

        this.notifyServer(ActionState.SEEK);

        if (moved && BBSSettings.editorRestartOnSeek.get())
        {
            this.restartPending = true;
        }
    }

    /**
     * Drops a marker where the playhead stands, or opens the one already standing there &mdash;
     * pressing the key twice on the same tick is how you get to naming it without the mouse.
     */
    private void addMarkerAtCursor()
    {
        if (this.data == null)
        {
            return;
        }

        int tick = this.getCursor();
        FilmMarker marker = this.data.markers.getAt(tick);

        if (marker == null)
        {
            this.data.markers.addMarker(tick, UIKeys.FILM_MARKERS_NUMBER);
        }
        else
        {
            this.cameraEditor.clips.editMarker(marker);
        }
    }

    /**
     * Restart the actions and recreate the actors, the same way {@link Keys#FILM_CONTROLLER_RESTART_ACTIONS}
     * does it manually.
     */
    public void restartActions()
    {
        this.restartPending = false;

        this.notifyServer(ActionState.RESTART);
        this.controller.createEntities();
    }

    /**
     * Automatic restart of the actions upon scrubbing the cursor (see the "restart on seek" setting).
     * <p>
     * Both restarting the actions on the server and recreating the actors are way too expensive to
     * run them on every frame of a scrubbing drag, so the restart waits until the cursor stops
     * moving for a tick and only then fires once.
     */
    private void updateRestartOnSeek()
    {
        int cursor = this.getCursor();
        boolean settled = cursor == this.lastRestartCursor;

        this.lastRestartCursor = cursor;

        if (!this.restartPending || !settled)
        {
            return;
        }

        if (!BBSSettings.editorRestartOnSeek.get() || !this.canRestartOnSeek())
        {
            this.restartPending = false;

            return;
        }

        this.restartActions();
    }

    /**
     * Recreating the actors stops the recording and drops the character control, and both the
     * playback and the video export move the cursor on their own, so an automatic restart must
     * stay out of all of those.
     */
    private boolean canRestartOnSeek()
    {
        return this.data != null
            && !this.isRunning()
            && !this.controller.isRecording()
            && !this.controller.isControlling()
            && !this.recorder.isRecording()
            && !this.recorder.isExporting();
    }

    public boolean isRunning()
    {
        return this.runner.isRunning();
    }

    public void togglePlayback()
    {
        this.setFlight(false);

        this.runner.toggle(this.getCursor());
        this.lastRunning = this.runner.isRunning();

        /* While exporting, the timelines show the whole exported range instead */
        if (this.runner.isRunning() && !this.recorder.isExporting())
        {
            for (UITimelineCanvas timeline : this.getTimelines())
            {
                timeline.getXAxis().shiftIntoMiddle(this.getCursor());
            }
        }
    }

    /**
     * With "Follow the cursor" on, slide the timelines along with the playing playhead every
     * frame, holding it at three quarters of their width. A timeline being middle-dragged is
     * left to the user; an export lays its own range over them instead.
     */
    private void followCursor(UIContext context)
    {
        if (!BBSSettings.editorFollowCursor.get() || !this.isRunning() || this.recorder.isExporting())
        {
            return;
        }

        float cursor = this.getCursor(context.getTransition());
        boolean jumped = cursor < this.followedCursor;

        this.followedCursor = cursor;

        for (UITimelineCanvas timeline : this.getTimelines())
        {
            if (!timeline.isNavigating())
            {
                timeline.getXAxis().follow(cursor, 0.75D, jumped);
            }
        }
    }

    /**
     * The timelines that show the playhead: the camera clips and the replays' active timeline.
     */
    private UITimelineCanvas[] getTimelines()
    {
        return new UITimelineCanvas[] {this.cameraEditor.clips, this.replayEditor.getActiveTimeline()};
    }

    /**
     * Lay the exported range over the whole width of the timelines, so the playhead crosses
     * them edge to edge while the video records. {@link #restoreTimelineViews()} brings back
     * the views they had.
     */
    public void fitTimelinesToExport(int start, int end)
    {
        this.exportTimelineViews.clear();

        if (end <= start)
        {
            return;
        }

        for (UITimelineCanvas timeline : this.getTimelines())
        {
            Scale axis = timeline.getXAxis();

            this.exportTimelineViews.add(new Vector2d(axis.getMinValue(), axis.getMaxValue()));
            axis.view(start, end);
        }
    }

    public void restoreTimelineViews()
    {
        UITimelineCanvas[] timelines = this.getTimelines();

        for (int i = 0; i < Math.min(timelines.length, this.exportTimelineViews.size()); i++)
        {
            Vector2d view = this.exportTimelineViews.get(i);

            if (view.x < view.y)
            {
                timelines[i].getXAxis().view(view.x, view.y);
            }
        }

        this.exportTimelineViews.clear();
    }

    public boolean canUseKeybinds()
    {
        return !this.isFlying();
    }

    /**
     * Whether a visible clips timeline has a clip selected — i.e. the clip
     * keybinds (like {@code M} for duration) would claim the key. Preview
     * shortcuts that share a key with a clip keybind (the motion path toggle)
     * step aside when this is true, since the clips editor sits before the
     * controller in the key dispatch and would otherwise never see the press.
     */
    public boolean hasSelectedClip()
    {
        return (this.cameraEditor != null && this.cameraEditor.isVisible() && this.cameraEditor.getClip() != null)
            || (this.actionEditor != null && this.actionEditor.isVisible() && this.actionEditor.getClip() != null);
    }

    public void fillData()
    {
        this.cameraEditor.fillData();
        this.actionEditor.fillData();

        if (this.replayEditor.keyframeEditor != null && this.replayEditor.keyframeEditor.editor != null)
        {
            this.replayEditor.keyframeEditor.editor.update();
        }

        if (this.isSeparateFormTimeline() && this.replayEditor.getPoseKeyframeEditor() != null && this.replayEditor.getPoseKeyframeEditor().editor != null)
        {
            this.replayEditor.getPoseKeyframeEditor().editor.update();
        }
    }

    public void teleportToCamera()
    {
        CameraFollow.teleportToCamera(this.getCamera());
    }

    public void setPlayerToCamera(boolean value)
    {
        this.playerToCamera = value;
        BBSSettings.editorPlayerFollowsCamera.set(value);
    }

    public boolean checkShowNoCamera()
    {
        boolean noCamera = this.getData().camera.calculateDuration() <= 0;

        if (noCamera)
        {
            UIOverlay.addOverlay(this.getContext(), new UIMessageOverlayPanel(
                UIKeys.FILM_NO_CAMERA_TITLE,
                UIKeys.FILM_NO_CAMERA_DESCRIPTION
            ));
        }

        return noCamera;
    }

    public void updateActors(String filmId, Map<String, Integer> actors)
    {
        if (this.data != null && this.data.getId().equals(filmId))
        {
            this.controller.updateActors(actors);
        }
    }

    @Override
    public boolean handleKeyPressed(UIContext context)
    {
        return this.controller.orbit.keyPressed(context, this.preview.area);
    }

    @Override
    public void applyUndoData(MapType data)
    {
        super.applyUndoData(data);

        /* Only when it is another editor or another tick: showing the same panel again closed the
         * clips' embedded view and the flight, and seeking to the same tick still told the server. */
        int panel = data.getInt("panel");
        float tick = data.getFloat("tick");

        if (panel != this.getPanelIndex())
        {
            this.showPanel(panel);
        }

        if (tick != this.getCursor(0F))
        {
            this.setCursor(tick);
        }

        this.applyEntitiesAfterUndo(this.undoHandler == null ? null : this.undoHandler.getLastAppliedValues());
    }

    private void applyEntitiesAfterUndo(java.util.List<BaseValue> applied)
    {
        if (applied == null || applied.isEmpty())
        {
            this.controller.createEntities();

            return;
        }

        java.util.Set<Replay> formsToRefresh = null;

        for (BaseValue value : applied)
        {
            boolean handled = false;
            BaseValue cursor = value;

            while (cursor != null)
            {
                if (cursor instanceof mchorse.bbs_mod.film.replays.ReplayKeyframes
                    || cursor instanceof mchorse.bbs_mod.film.replays.FormProperties
                    || cursor instanceof mchorse.bbs_mod.utils.clips.Clips)
                {
                    handled = true;

                    break;
                }

                if (cursor.getParent() instanceof Replay owner
                    && (cursor == owner.anchor
                        || cursor == owner.label
                        || cursor == owner.category
                        || cursor == owner.nameTag
                        || cursor == owner.nameTagHeight
                        || cursor == owner.shadow
                        || cursor == owner.shadowSize
                        || cursor == owner.shadowFollow
                        || cursor == owner.shadowOffset
                        || cursor == owner.looping
                        || cursor == owner.relative
                        || cursor == owner.relativeOffset
                        || cursor == owner.axesPreview
                        || cursor == owner.axesPreviewBone
                        || cursor == owner.motionPaths))
                {
                    handled = true;

                    break;
                }

                if (cursor instanceof mchorse.bbs_mod.forms.forms.Form && cursor.getParent() instanceof Replay owner)
                {
                    if (formsToRefresh == null)
                    {
                        formsToRefresh = new java.util.LinkedHashSet<>();
                    }

                    formsToRefresh.add(owner);
                    handled = true;

                    break;
                }

                if (cursor.getParent() instanceof Replay owner && cursor == owner.form)
                {
                    if (formsToRefresh == null)
                    {
                        formsToRefresh = new java.util.LinkedHashSet<>();
                    }

                    formsToRefresh.add(owner);
                    handled = true;

                    break;
                }

                cursor = cursor.getParent();
            }

            if (!handled)
            {
                this.controller.createEntities();

                return;
            }
        }

        if (formsToRefresh != null)
        {
            for (Replay replay : formsToRefresh)
            {
                this.controller.refreshReplayForm(replay);
            }
        }

        if (this.data != null)
        {
            this.data.bumpChangeVersion();
        }

        this.controller.refreshEntitiesAfterUndo();
    }

    @Override
    public void collectUndoData(MapType data)
    {
        super.collectUndoData(data);

        data.putInt("panel", this.getPanelIndex());
        data.putFloat("tick", this.getCursor(0F));
    }

    @Override
    protected boolean canSave(UIContext context)
    {
        return !this.recorder.isRecording();
    }
}
