package mchorse.bbs_mod.forms.renderers;

import mchorse.bbs_mod.api.client.events.ModelMeshEvents;
import mchorse.bbs_mod.api.client.render.ModelMeshReplacement;
import mchorse.bbs_mod.api.client.events.FormPoseEvents;

import com.mojang.blaze3d.systems.RenderSystem;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.client.BBSRendering;
import mchorse.bbs_mod.client.BBSShaders;
import mchorse.bbs_mod.client.renderer.ItemPredicateDonor;
import mchorse.bbs_mod.client.renderer.ThirdPersonItemUse;
import mchorse.bbs_mod.client.renderer.entity.ActorEntityRenderer;
import mchorse.bbs_mod.cubic.IBoneHierarchy;
import mchorse.bbs_mod.cubic.ModelInstance;
import mchorse.bbs_mod.cubic.animation.ActionsConfig;
import mchorse.bbs_mod.cubic.animation.Animator;
import mchorse.bbs_mod.cubic.animation.IAnimator;
import mchorse.bbs_mod.cubic.animation.ItemUsePose;
import mchorse.bbs_mod.cubic.animation.ProceduralAnimator;
import mchorse.bbs_mod.cubic.data.animation.Animation;
import mchorse.bbs_mod.cubic.data.model.Model;
import mchorse.bbs_mod.cubic.data.model.ModelGroup;
import mchorse.bbs_mod.cubic.render.CarrierClip;
import mchorse.bbs_mod.cubic.ik.ModelIKDebug;
import mchorse.bbs_mod.cubic.ik.ModelIKRuntime;
import mchorse.bbs_mod.cubic.spline.ModelSplineRuntime;
import mchorse.bbs_mod.cubic.jem.CemAnimator;
import mchorse.bbs_mod.cubic.jem.CemVanillaStage;
import mchorse.bbs_mod.cubic.constraints.ModelConstraintsRuntime;
import mchorse.bbs_mod.cubic.physics.ModelPhysicsRuntime;
import mchorse.bbs_mod.cubic.rig.RigStep;
import mchorse.bbs_mod.cubic.shake.ModelShakeRuntime;
import mchorse.bbs_mod.cubic.model.ArmorSlot;
import mchorse.bbs_mod.cubic.model.ArmorType;
import mchorse.bbs_mod.cubic.model.bobj.BOBJModel;
import mchorse.bbs_mod.forms.CustomVertexConsumerProvider;
import mchorse.bbs_mod.forms.FormTranslucentQueue;
import mchorse.bbs_mod.forms.FormUtilsClient;
import mchorse.bbs_mod.forms.ITickable;
import mchorse.bbs_mod.forms.entities.IEntity;
import mchorse.bbs_mod.forms.entities.MCEntity;
import mchorse.bbs_mod.forms.entities.StubEntity;
import mchorse.bbs_mod.forms.forms.BodyPart;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.forms.forms.ParticleForm;
import mchorse.bbs_mod.forms.renderers.utils.FormColorBlend;
import mchorse.bbs_mod.utils.colors.OverlayBlend;
import mchorse.bbs_mod.utils.interps.Lerps;
import mchorse.bbs_mod.forms.renderers.utils.FormPbr;
import mchorse.bbs_mod.forms.renderers.utils.FramebufferDebug;
import mchorse.bbs_mod.forms.renderers.utils.MatrixCache;
import mchorse.bbs_mod.ui.utils.pose.PoseBones;
import mchorse.bbs_mod.forms.renderers.utils.MatrixCacheEntry;
import mchorse.bbs_mod.forms.renderers.utils.RenderFrame;
import mchorse.bbs_mod.forms.values.ValueShapeKeys;
import mchorse.bbs_mod.obj.shapes.ShapeKeys;
import mchorse.bbs_mod.math.Operation;
import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.settings.values.core.ValuePose;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.utils.StencilMap;
import mchorse.bbs_mod.ui.utils.Gizmo;
import mchorse.bbs_mod.utils.MathUtils;
import mchorse.bbs_mod.utils.MatrixStackUtils;
import mchorse.bbs_mod.utils.StringUtils;
import mchorse.bbs_mod.utils.colors.Color;
import mchorse.bbs_mod.utils.joml.Vectors;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import mchorse.bbs_mod.utils.profiler.BBSProfiler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import mchorse.bbs_mod.graphics.texture.Texture;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector3f;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

public class ModelFormRenderer extends FormRenderer<ModelForm> implements ITickable
{
    private static Matrix4f uiMatrix = new Matrix4f();

    public ModelForm getForm()
    {
        return this.form;
    }

    private MatrixCache bones = new MatrixCache();
    private ModelSplineRuntime.Motion splineMotion;

    /** Result of this form's latest evaluation, never stored on the shared model asset. */
    public ModelSplineRuntime.Motion getSplineMotion()
    {
        return this.splineMotion;
    }

    private ActionsConfig lastConfigs;
    private IAnimator animator;
    private ModelInstance lastModel;
    private boolean renderingArm;
    private boolean wasSnowballImpact;
    private float snowballExplodeTicks;
    private float lastSnowballImpactKeyTick = Float.NaN;


    private IEntity entity = new StubEntity();

    /* The shake's clock off the film: the entity's age, held while a transform gesture runs and
     * resumed from where it was held, so the bone under the gizmo stays still and then carries on
     * without a jump. The offset is how long it has been held in all. */
    private double shakeHeldAt = Double.NaN;
    private double shakeOffset;

    /* Cached shadow displacement so stationary/paused actors skip re-evaluating channels + captureMatrices. */
    private ModelInstance shadowCacheModel;
    private IEntity shadowCacheEntity;
    private int shadowCachePoseVersion;
    private int shadowCacheEntityAge;
    private float shadowCacheTransition = Float.NaN;
    private Float shadowCacheFilmTick;
    private Vector3f shadowCacheDisplacement;

    /* Cached merged render pose (base + overlays) so paused actors skip deep Pose.copy() every frame. */
    private Pose cachedMergedPose;
    private int cachedMergedPoseVersion = Integer.MIN_VALUE;
    private long cachedMergedInvalidateEpoch = Long.MIN_VALUE;

    /**
     * Render the bind pose alone — no actions, no default pose, no form pose: what the model editor
     * edits the model's geometry against.
     */
    private boolean rest;

    @Override
    protected void applyTransforms(MatrixStack stack, boolean origin, float transition)
    {
        super.applyTransforms(stack, origin, transition);

        ModelInstance model = this.getModel();

        if (model != null)
        {
            Vector3f scale = model.getScale();

            stack.scale(scale.x, scale.y, scale.z);
        }
    }

    @Override
    protected void applyTransforms(Matrix4f matrix, float transition)
    {
        super.applyTransforms(matrix, transition);

        ModelInstance model = this.getModel();

        if (model != null)
        {
            Vector3f scale = model.getScale();

            matrix.scale(scale.x, scale.y, scale.z);
        }
    }

    /** The model's own scale comes after the transform (see applyTransforms), so the frames are in its units. */
    @Override
    protected Vector3f getFramePivot()
    {
        Vector3f pivot = super.getFramePivot();
        ModelInstance model = this.getModel();

        if (model != null)
        {
            Vector3f scale = model.getScale();

            pivot.set(
                scale.x == 0F ? 0F : pivot.x / scale.x,
                scale.y == 0F ? 0F : pivot.y / scale.y,
                scale.z == 0F ? 0F : pivot.z / scale.z
            );
        }

        return pivot;
    }

    public static Matrix4f getUIMatrix(UIContext context, int x1, int y1, int x2, int y2)
    {
        float scale = (y2 - y1) / 2.5F;
        int x = x1 + (x2 - x1) / 2;
        float y = y1 + (y2 - y1) * 0.85F;
        float angle = MathUtils.toRad(context.mouseX - (x1 + x2) / 2) + MathUtils.PI;

        if (BBSSettings.freezeModels.get() || mchorse.bbs_mod.forms.FormThumbnailCache.capturingThumbnail)
        {
            angle = -MathUtils.PI + MathUtils.PI / 8;
        }

        uiMatrix.identity();
        uiMatrix.translate(x, y, 40);
        uiMatrix.scale(scale, -scale, scale);
        uiMatrix.rotateX(MathUtils.PI / 8);
        uiMatrix.rotateY(angle);

        return uiMatrix;
    }

    public static ModelInstance getModel(ModelForm form)
    {
        return BBSModClient.getModels().getModel(form.model.get());
    }

    public ModelFormRenderer(ModelForm form)
    {
        super(form);
    }

    public IAnimator getAnimator()
    {
        return this.animator;
    }

    public ModelInstance getModel()
    {
        return getModel(this.form);
    }

    @Override
    public IBoneHierarchy getBoneHierarchy()
    {
        ModelInstance model = this.getModel();

        return model == null ? null : model.model;
    }

    @Override
    public Vector3f getHandItemOffset(String bone, boolean leftHand)
    {
        if (bone == null || bone.isEmpty())
        {
            return null;
        }

        ModelInstance model = this.getModel();

        if (model != null && model.model instanceof Model cubic)
        {
            List<ArmorSlot> slots = leftHand ? model.getItemsOff() : model.getItemsMain();
            ModelGroup clickedGroup = cubic.getGroup(bone);

            if (!slots.isEmpty() && clickedGroup != null)
            {
                for (ArmorSlot slot : slots)
                {
                    ModelGroup itemGroup = cubic.getGroup(slot.group);

                    if (itemGroup != null)
                    {
                        float dx = -(itemGroup.initial.translate.x - clickedGroup.initial.translate.x) / 16F;
                        float dy = (itemGroup.initial.translate.y - clickedGroup.initial.translate.y) / 16F;
                        float dz = -(itemGroup.initial.translate.z - clickedGroup.initial.translate.z) / 16F;

                        return new Vector3f(dx, dy, dz + 0.125F);
                    }
                }
            }
        }

        String lower = bone.toLowerCase(java.util.Locale.ROOT);

        if (lower.contains("item") || lower.contains("hand") || lower.contains("end"))
        {
            return new Vector3f(0F, 0F, 0.125F);
        }

        return new Vector3f(0F, -0.625F, 0.125F);
    }

    @Override
    public boolean supportsArmor()
    {
        ModelInstance model = this.getModel();

        return model != null && !model.getArmorSlots().isEmpty();
    }

    public Pose getPose()
    {
        this.form.syncOverlayTracks();
        BBSProfiler.count(BBSProfiler.Section.POSE_COPY);

        Pose pose = this.form.pose.get().copy();
        Pose overlay = this.form.poseOverlay.get();

        if (!overlay.transforms.isEmpty())
        {
            this.applyPose(pose, overlay);
        }

        for (int i = 0, size = this.form.additionalOverlays.size(); i < size; i++)
        {
            Pose extra = this.form.additionalOverlays.get(i).get();

            if (!extra.transforms.isEmpty())
            {
                this.applyPose(pose, extra);
            }
        }

        return pose;
    }

    private double lastReaperSalivaTick = Double.NaN;
    private double lastReaperDeathTick = Double.NaN;
    private boolean reaperDeathPoofFired = false;

    private void updateGreenReaperEffects(IEntity entity, float transition)
    {
        if (entity == null || !"green_reaper".equals(this.form.model.get()))
        {
            return;
        }

        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        net.minecraft.world.World world = mc != null ? mc.world : null;

        if (world == null)
        {
            return;
        }

        String idleAnim = this.form.actions.get().getConfig("idle").name;
        Float filmTick = RenderFrame.getFilmTick(this.form);
        double curTick = filmTick != null ? filmTick : (entity.getAge() + transition);

        double yawRad = Math.toRadians(entity.getBodyYaw());
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double baseX = entity.getX();
        double baseY = entity.getY();
        double baseZ = entity.getZ();

        /* 1. Purple saliva droplets dripping from the jaws while chewing */
        if ("chew".equalsIgnoreCase(idleAnim))
        {
            if (Double.isNaN(this.lastReaperSalivaTick) || Math.abs(curTick - this.lastReaperSalivaTick) >= 1.5D)
            {
                this.lastReaperSalivaTick = curTick;
                double mx = baseX + fwdX * 0.85;
                double my = baseY + 2.85;
                double mz = baseZ + fwdZ * 0.85;
                net.minecraft.particle.DustParticleEffect purpleDrop = new net.minecraft.particle.DustParticleEffect(
                    new org.joml.Vector3f(0.68F, 0.18F, 0.95F), 1.15F
                );

                for (int i = 0; i < 3; i++)
                {
                    double rx = (world.random.nextDouble() - 0.5) * 1.1;
                    double rz = (world.random.nextDouble() - 0.5) * 0.9;
                    world.addParticle(purpleDrop, mx + rx, my, mz + rz, 0D, -0.18D - world.random.nextDouble() * 0.12D, 0D);
                    if (i == 0)
                    {
                        world.addParticle(net.minecraft.particle.ParticleTypes.FALLING_OBSIDIAN_TEAR, mx + rx, my, mz + rz, 0D, -0.08D, 0D);
                    }
                }
            }
            this.reaperDeathPoofFired = false;
            return;
        }

        /* 2. Purple death poof + smooth Warden-inspired rising purple souls during death animation */
        if ("death".equalsIgnoreCase(idleAnim))
        {
            if (Double.isNaN(this.lastReaperDeathTick) || curTick < this.lastReaperDeathTick - 2.0D)
            {
                this.lastReaperDeathTick = curTick;
                this.reaperDeathPoofFired = false;
            }

            double elapsed = curTick - this.lastReaperDeathTick;
            double headX = baseX + fwdX * 1.1;
            double headY = baseY + 0.45;
            double headZ = baseZ + fwdZ * 1.1;

            if (!this.reaperDeathPoofFired && elapsed >= 18.0D)
            {
                this.reaperDeathPoofFired = true;
                net.minecraft.particle.DustParticleEffect poof = new net.minecraft.particle.DustParticleEffect(
                    new org.joml.Vector3f(0.76F, 0.25F, 1.0F), 2.2F
                );
                for (int i = 0; i < 36; i++)
                {
                    double a = (Math.PI * 2.0 * i) / 36.0;
                    double sp = 0.08 + world.random.nextDouble() * 0.18;
                    world.addParticle(poof, headX + Math.cos(a) * 0.4, headY + 0.2, headZ + Math.sin(a) * 0.4,
                        Math.cos(a) * sp, 0.06 + world.random.nextDouble() * 0.12, Math.sin(a) * sp);
                    if (i % 3 == 0)
                    {
                        world.addParticle(net.minecraft.particle.ParticleTypes.DRAGON_BREATH,
                            headX + Math.cos(a) * 0.5, headY + 0.15, headZ + Math.sin(a) * 0.5,
                            Math.cos(a) * 0.06, 0.05, Math.sin(a) * 0.06);
                    }
                }
            }

            if (elapsed >= 16.0D && elapsed <= 52.0D && (Double.isNaN(this.lastReaperSalivaTick) || Math.abs(curTick - this.lastReaperSalivaTick) >= 1.2D))
            {
                this.lastReaperSalivaTick = curTick;
                net.minecraft.particle.DustParticleEffect soulGlow = new net.minecraft.particle.DustParticleEffect(
                    new org.joml.Vector3f(0.84F, 0.42F, 1.0F), 1.65F
                );
                double spiral = elapsed * 0.35;
                for (int k = 0; k < 2; k++)
                {
                    double ang = spiral + k * Math.PI;
                    double r = 0.35 + (elapsed - 16.0D) * 0.015;
                    double sx = headX + Math.cos(ang) * r;
                    double sy = headY + 0.25 + (elapsed - 16.0D) * 0.04;
                    double sz = headZ + Math.sin(ang) * r;
                    world.addParticle(soulGlow, sx, sy, sz, -Math.sin(ang) * 0.03, 0.09, Math.cos(ang) * 0.03);
                    world.addParticle(net.minecraft.particle.ParticleTypes.WITCH, sx, sy, sz, 0D, 0.08D, 0D);
                }
            }
        }
        else
        {
            this.lastReaperDeathTick = Double.NaN;
            this.reaperDeathPoofFired = false;
        }
    }

    /** Read-only pose for rendering: skips deep-copying when no overlays exist or when poseVersion is unchanged. */
    private Pose getPoseForRender()
    {
        this.form.syncOverlayTracks();

        Pose overlay = this.form.poseOverlay.get();
        boolean hasOverlay = !overlay.transforms.isEmpty();

        if (!hasOverlay)
        {
            for (int i = 0, size = this.form.additionalOverlays.size(); i < size; i++)
            {
                if (!this.form.additionalOverlays.get(i).get().transforms.isEmpty())
                {
                    hasOverlay = true;
                    break;
                }
            }
        }

        if (!hasOverlay)
        {
            this.cachedMergedPose = null;

            return this.form.pose.get();
        }

        int poseVersion = this.form.getPoseVersion();
        long invalidateEpoch = RenderFrame.getInvalidateEpoch();

        if (!BBSRendering.isHoldingExportFrame()
            && this.cachedMergedPose != null
            && this.cachedMergedPoseVersion == poseVersion
            && this.cachedMergedInvalidateEpoch == invalidateEpoch)
        {
            return this.cachedMergedPose;
        }

        BBSProfiler.count(BBSProfiler.Section.POSE_COPY);

        Pose pose = this.form.pose.get().copy();
        this.applyPose(pose, overlay);

        for (int i = 0, size = this.form.additionalOverlays.size(); i < size; i++)
        {
            Pose extra = this.form.additionalOverlays.get(i).get();

            if (!extra.transforms.isEmpty())
            {
                this.applyPose(pose, extra);
            }
        }

        this.cachedMergedPose = pose;
        this.cachedMergedPoseVersion = poseVersion;
        this.cachedMergedInvalidateEpoch = invalidateEpoch;

        return pose;
    }

    /** The shape keys with every overlay track added on top; the base value itself when none holds anything. */
    public ShapeKeys getShapeKeys()
    {
        this.form.syncOverlayTracks();
        ShapeKeys keys = this.form.shapeKeys.get();
        ShapeKeys result = keys;

        result = addShapeKeys(keys, result, this.form.shapeKeysOverlay.get());

        for (ValueShapeKeys overlay : this.form.additionalShapeKeys)
        {
            result = addShapeKeys(keys, result, overlay.get());
        }

        return result;
    }

    private static ShapeKeys addShapeKeys(ShapeKeys base, ShapeKeys result, ShapeKeys overlay)
    {
        if (overlay.shapeKeys.isEmpty())
        {
            return result;
        }

        if (result == base)
        {
            result = base.copy();
        }

        for (Map.Entry<String, Float> entry : overlay.shapeKeys.entrySet())
        {
            result.shapeKeys.merge(entry.getKey(), entry.getValue(), Float::sum);
        }

        return result;
    }

    private void applyPose(Pose targetPose, Pose pose)
    {
        for (Map.Entry<String, PoseTransform> entry : pose.transforms.entrySet())
        {
            boolean had = targetPose.transforms.containsKey(entry.getKey());
            PoseTransform poseTransform = targetPose.getOrCreate(entry.getKey());
            PoseTransform value = entry.getValue();
            poseTransform.visible &= value.visible;

            if (!Operation.equals(value.fix, 0))
            {
                if (had)
                {
                    poseTransform.translate.lerp(value.translate, value.fix);
                    poseTransform.scale.lerp(value.scale, value.fix);
                    poseTransform.lerpRotation(value, value.fix);
                    poseTransform.color.set(
                        Lerps.lerp(poseTransform.color.r, value.color.r, value.fix),
                        Lerps.lerp(poseTransform.color.g, value.color.g, value.fix),
                        Lerps.lerp(poseTransform.color.b, value.color.b, value.fix),
                        Lerps.lerp(poseTransform.color.a, value.color.a, value.fix)
                    );
                    poseTransform.overlay.set(
                        Lerps.lerp(poseTransform.overlay.r, value.overlay.r, value.fix),
                        Lerps.lerp(poseTransform.overlay.g, value.overlay.g, value.fix),
                        Lerps.lerp(poseTransform.overlay.b, value.overlay.b, value.fix),
                        Lerps.lerp(poseTransform.overlay.a, value.overlay.a, value.fix)
                    );
                    poseTransform.lighting = Lerps.lerp(poseTransform.lighting, value.lighting, value.fix);
                }
                else
                {
                    poseTransform.translate.set(value.translate);
                    poseTransform.scale.set(value.scale);
                    poseTransform.copyRotation(value);
                    poseTransform.color.copy(value.color);
                    poseTransform.overlay.copy(value.overlay);
                    poseTransform.lighting = value.lighting;
                }

                poseTransform.fix = Math.max(poseTransform.fix, value.fix);
            }
            else
            {
                poseTransform.translate.add(value.translate);
                poseTransform.scale.add(value.scale).sub(1, 1, 1);
                poseTransform.addRotation(value);
                poseTransform.color.mul(value.color);
                OverlayBlend.stack(poseTransform.overlay, value.overlay);
                poseTransform.lighting += value.lighting;
            }
        }
    }

    public void resetAnimator()
    {
        this.animator = null;
        this.lastModel = null;
        this.wasSnowballImpact = false;
        this.snowballExplodeTicks = 0F;
        this.lastSnowballImpactKeyTick = Float.NaN;
    }

    public void setRest(boolean rest)
    {
        this.rest = rest;
    }

    /**
     * The channels phase of the bone pipeline (rest &rarr; actions &rarr; pose &rarr; shake): resets
     * every bone to its bind pose, applies the animator's actions, then the form's pose stack. After
     * this the channels are the FK truth; the rig's other steps run on top of it per pass
     * ({@link #runSteps}) and write only evaluated orientations, never the channels.
     */
    private void evaluateChannels(IEntity entity, ModelInstance model, float transition)
    {
        this.splineMotion = null;
        /* The asset already holds this exact evaluation (same form, entity, transition, frame
         * and pose version) — every render pass of a frame used to redo it: the main render,
         * the shadow displacement's two samples, the stencil pass, the Iris shadow pass.
         * Skipping rewinds the constraint stack's orient/offset writes to the channels-phase
         * snapshot, because IK/physics blend FROM the evaluated state and must not stack on
         * their own previous output. Both skeleton flavours keep such a snapshot. */
        if (this.rest)
        {
            /* Nothing stamped: the cached evaluation is of the posed model, and leaving rest must not restore it. */
            model.model.resetPose();
            model.clearChannels();

            return;
        }

        boolean cacheable = this.form != null && model.model != null && RenderFrame.isEnabled();
        int poseVersion = cacheable ? this.form.getPoseVersion() : 0;
        int entityAge = entity != null ? entity.getAge() : 0;
        Float filmTick = cacheable && !this.form.isSnowballModel() ? RenderFrame.getFilmTick(this.form) : null;

        if (cacheable && model.matchesChannels(this.form, entity, transition, RenderFrame.getEpoch(), RenderFrame.getInvalidateEpoch(), poseVersion, entityAge, filmTick))
        {
            BBSProfiler.count(BBSProfiler.Section.CHANNELS_SKIPPED);

            model.model.restoreChannels();

            return;
        }

        BBSProfiler.count(BBSProfiler.Section.EVALUATE_CHANNELS);

        model.model.resetPose();

        /* The states a CEM pack asks about that only the form can answer — sitting, tamed, angry. Read
         * here rather than kept in sync, so a keyframe on one of them lands the frame it changes. */
        if (this.animator instanceof CemAnimator cem)
        {
            cem.status.read(this.form);
        }

        this.animator.applyActions(entity, model, transition);

        if (this.form.isSnowballModel())
        {
            this.syncSnowballParts();

            if (this.form.snowballImpact.get() && model.getAnimations() != null)
            {
                Animation explode = model.getAnimations().get("explode");

                if (explode != null)
                {
                    float explodeTick = Math.min(this.snowballExplodeTicks + (this.wasSnowballImpact ? transition : 0F), explode.getLengthInTicks());

                    model.model.apply(entity, explode, explodeTick, 1F, transition, false, false);
                }
            }
        }

        /* The config's default pose sits under the form's, the same additive layer: the posture the
         * model has before anything of the form is applied, whichever animator drove it. */
        model.model.applyPose(model.getDefaultPose());
        model.model.applyPose(this.getPoseForRender());

        /* The shake belongs to the pose: IK, physics, limits and every reader of the channels see
         * the bones where they are drawn. */
        this.runSteps(RigStep.CHANNELS, entity, model, transition, null, null);
        this.updateGreenReaperEffects(entity, transition);

        if (cacheable)
        {
            model.model.snapshotChannels();
            model.stampChannels(this.form, entity, transition, RenderFrame.getEpoch(), RenderFrame.getInvalidateEpoch(), poseVersion, entityAge, filmTick);
        }
        else
        {
            model.clearChannels();
        }
    }

    /**
     * The tick the shake is sampled at. In a film it is the film's own tick, so a frame shakes the
     * same way however it is reached; anywhere else the entity's age keeps it going.
     */
    private double getShakeTime(IEntity entity, float transition)
    {
        Float filmTick = RenderFrame.getFilmTick(this.form);

        if (filmTick != null)
        {
            return filmTick;
        }

        IEntity clock = entity == null ? this.entity : entity;
        double time = clock.getAge() + transition - this.shakeOffset;

        if (Gizmo.INSTANCE.getTrackedGesture() != null)
        {
            if (Double.isNaN(this.shakeHeldAt))
            {
                this.shakeHeldAt = time;
            }

            return this.shakeHeldAt;
        }

        if (!Double.isNaN(this.shakeHeldAt))
        {
            this.shakeOffset += time - this.shakeHeldAt;
            time = this.shakeHeldAt;
            this.shakeHeldAt = Double.NaN;
        }

        return time;
    }

    public void ensureAnimator(float transition)
    {
        ModelInstance model = this.getModel();
        ActionsConfig actionsConfig = this.form.actions.get();

        if (model == null || this.lastModel == model)
        {
            /* Update the config */
            if (this.animator != null && !Objects.equals(actionsConfig, this.lastConfigs))
            {
                this.animator.setup(model, actionsConfig, true);

                this.lastConfigs = new ActionsConfig();
                this.lastConfigs.copy(actionsConfig);
            }

            return;
        }

        this.animator = createAnimator(model);
        this.animator.setup(model, actionsConfig, false);

        this.lastConfigs = new ActionsConfig();
        this.lastConfigs.copy(actionsConfig);
        this.lastModel = model;
    }

    /**
     * The animator stage for a model: a .jem's live CEM program drives it, otherwise the config's
     * choice between vanilla-like procedural and keyframe actions.
     */
    private static IAnimator createAnimator(ModelInstance model)
    {
        if (model.cemAnimation != null)
        {
            if (model.config.cemAnimation.get())
            {
                return new CemAnimator(model.cemAnimation, new CemVanillaStage(model.cemAnimation.jem));
            }

            /* CEM drove the bones' visibility and nothing else resets it: switched off, every bone shows again. */
            for (ModelGroup group : model.model.getAllGroups())
            {
                group.visible = true;
            }
        }

        return model.isProcedural() ? new ProceduralAnimator() : new Animator();
    }

    @Override
    public List<String> getBones()
    {
        ModelInstance model = this.getModel();

        if (model == null)
        {
            return Collections.emptyList();
        }

        List<String> bones = new ArrayList<>(model.model.getGroupKeysInHierarchyOrder());
        bones.removeIf((bone) -> PoseBones.isHidden(model.getDisabledBones(), bone));

        return bones;
    }

    @Override
    public void renderInUI(UIContext context, int x1, int y1, int x2, int y2)
    {
        this.splineMotion = null;
        context.batcher.flush();

        this.ensureAnimator(context.getTransition());

        ModelInstance model = this.getModel();

        if (this.animator != null && model != null)
        {
            MatrixStack stack = context.batcher.getContext().getMatrices();

            stack.push();

            Matrix4f uiMatrix = this.getPreviewMatrix(context, x1, y1, x2, y2);

            this.applyTransforms(uiMatrix, context.getTransition());

            Link link = this.form.texture.get();
            Link texture = link == null ? model.getTexture() : link;
            Color contextColor = Color.white();
            Color formColor = this.form.color.get();

            this.evaluateChannels(null, model, context.getTransition());

            MatrixStackUtils.multiply(stack, uiMatrix);

            BBSModClient.getTextures().bindTexture(FormPbr.resolveAlbedo(this.form, "", texture, BBSModClient.getTextures().getTexture(texture)));
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);

            Supplier<ShaderProgram> mainShader = BBSRendering.isIrisWorldShadersEnabled() || !model.isVAORendered()
                ? GameRenderer::getRenderTypeEntityTranslucentCullProgram
                : BBSShaders::getModel;

            for (EquipmentSlot slot : Form.ARMOR_SLOTS)
            {
                this.entity.setEquipmentStack(slot, this.form.getConfiguredArmor(slot).copy());
            }

            this.renderModel(this.entity, mainShader, stack, model, LightmapTextureManager.pack(15, 15), OverlayTexture.DEFAULT_UV, contextColor, formColor, true, null, context.getTransition(), null);

            /* Render body parts */
            stack.push();
            stack.peek().getNormalMatrix().getScale(Vectors.EMPTY_3F);
            stack.peek().getNormalMatrix().scale(1F / Vectors.EMPTY_3F.x, -1F / Vectors.EMPTY_3F.y, 1F / Vectors.EMPTY_3F.z);

            this.renderBodyParts(new FormRenderingContext()
                .set(FormRenderType.ENTITY, this.entity, stack, LightmapTextureManager.pack(15, 15), OverlayTexture.DEFAULT_UV, context.getTransition())
                .inUI());

            stack.pop();
            stack.pop();

            RenderSystem.depthFunc(GL11.GL_ALWAYS);
        }
    }

    private final Color renderFinalColor = new Color();
    private final MatrixStack renderModelStack = new MatrixStack();
    private final Matrix4f renderBaseTransform = new Matrix4f();
    private final Color renderContextColor = new Color();
    private final List<mchorse.bbs_mod.cubic.data.model.ModelGroup> shadowBoneChain = new ArrayList<>();

    private void renderModel(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color contextColor, Color formColor, boolean ui, StencilMap stencilMap, float transition, MatrixStack world)
    {
        Color finalColor = this.renderFinalColor;
        finalColor.copy(contextColor);
        FormColorBlend.blend(finalColor, formColor);

        if (!model.isCulling())
        {
            RenderSystem.disableCull();
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        GameRenderer gameRenderer = MinecraftClient.getInstance().gameRenderer;

        gameRenderer.getLightmapTextureManager().enable();
        gameRenderer.getOverlayTexture().setupOverlayColor();

        MatrixStack newStack = this.renderModelStack;
        newStack.push();
        newStack.peek().getPositionMatrix().set(stack.peek().getPositionMatrix());
        newStack.peek().getNormalMatrix().set(stack.peek().getNormalMatrix());

        if (ui)
        {
            newStack.peek().getNormalMatrix().getScale(Vectors.EMPTY_3F);
            newStack.peek().getNormalMatrix().scale(1F / Vectors.EMPTY_3F.x, -1F / Vectors.EMPTY_3F.y, 1F / Vectors.EMPTY_3F.z);
        }

        /* Strictly the world frame: it's what places the model in the world for the simulating subsystems
         * (bone physics resolves gravity, wind and its collisions against it), so falling back to the render
         * stack when there is no world stack — the first person arm — resolved them against the camera
         * instead, and gravity pulled toward the bottom of the screen. Without a world frame there is no
         * honest answer, so they run model-local, as they do in the UI. */
        Matrix4f baseTransform = ui || world == null ? null : this.renderBaseTransform.set(world.peek().getPositionMatrix());

        RepeatedFormRender repeated = RepeatedFormRender.current();
        if (repeated == null || repeated.pose(this) == null)
        {
            this.runSteps(RigStep.RENDER, target, model, transition, baseTransform, FormPoseEvents.Pass.RENDER);
            if (repeated != null) repeated.capture(this, model, this.splineMotion);
        }
        this.applySplineMotion(newStack);

        /* Default texture for materials without their own: the form's texture override, else the
         * model's default. Per-material textures (folder defaults now, animation tracks later)
         * layer on top via the resolver. */
        Link defaultTexture = this.form.texture.get();

        if (defaultTexture == null)
        {
            defaultTexture = model.getTexture();
        }

        final Link resolvedDefault = defaultTexture;

        /* A model with at most one material ignores the material system entirely: a single texture
         * (form.texture, else the model's base texture) covers the whole model, regardless of any
         * per-material folder/Kd default, editor pick, or animation track. Only with multiple materials
         * is the Default ambiguous - it's hidden in the editor then and must not affect them here either,
         * so they fall back to the model base texture. */
        final boolean ignoreMaterials = model.materials.size() <= 1;
        final Link materialFallback = ignoreMaterials ? resolvedDefault : model.getTexture();

        /* What an addon draws itself of this form, asked once the pose is final. */
        ModelMeshReplacement meshes = model.model instanceof Model cubic ? ModelMeshEvents.REPLACE.invoker().replace(this.form, cubic, transition) : null;

        model.render(newStack, program, finalColor, light, overlay, stencilMap, this.getShapeKeys(), (material) ->
        {
            if (ignoreMaterials)
            {
                return resolvedDefault;
            }

            /* Resolution order: animated per-material track > editor-picked static per-material
             * texture > the material's loaded default (folder/Kd) > the model base texture. */
            Link override = this.form.materialTextureOverrides.get(material);

            if (override != null)
            {
                return override;
            }

            Link picked = this.form.materialTextures.getLink(material);

            if (picked != null)
            {
                return picked;
            }

            return model.getMaterialTexture(material, materialFallback);
        }, meshes);

        if (stencilMap == null && !this.renderingArm && this.form != null)
        {
            ModelIKDebug.capture(newStack, model.model, this.form);
        }

        newStack.pop();

        gameRenderer.getLightmapTextureManager().disable();
        gameRenderer.getOverlayTexture().teardownOverlayColor();
        RenderSystem.disableBlend();

        if (!model.isCulling())
        {
            RenderSystem.enableCull();
        }

        /* Render items. The capture allocates ~4 matrices per bone, and its only readers here
         * are the item/armor block right below (skipped in the picking pass and whenever nothing
         * is actually equipped) and renderBodyParts afterwards - so an unarmed/unarmored actor
         * with no body parts pays for neither. */
        boolean hasEquipped = stencilMap == null && hasEquippedItemsOrArmor(target, model);
        boolean hasBodyParts = this.form != null && !this.form.parts.getAllTyped().isEmpty();

        if (hasBodyParts || hasEquipped)
        {
            this.captureMatrices(model, false);
        }

        if (hasEquipped)
        {
            if (!model.getItemsMain().isEmpty())
            {
                this.renderItems(target, model, stack, EquipmentSlot.MAINHAND, ModelTransformationMode.THIRD_PERSON_RIGHT_HAND, model.getItemsMain(), finalColor, overlay, light);
            }

            if (!model.getItemsOff().isEmpty())
            {
                this.renderItems(target, model, stack, EquipmentSlot.OFFHAND, ModelTransformationMode.THIRD_PERSON_LEFT_HAND, model.getItemsOff(), finalColor, overlay, light);
            }

            if (!model.getArmorSlots().isEmpty())
            {
                for (Map.Entry<ArmorType, ArmorSlot> entry : model.getArmorSlots().entrySet())
                {
                    if (!target.getEquipmentStack(entry.getKey().slot).isEmpty())
                    {
                        this.renderArmor(target, stack, entry.getKey(), entry.getValue(), finalColor, overlay, light);
                    }
                }
            }
        }
    }

    private static boolean hasEquippedItemsOrArmor(IEntity target, ModelInstance model)
    {
        if (target == null)
        {
            return false;
        }

        if (!model.getItemsMain().isEmpty() && !target.getEquipmentStack(EquipmentSlot.MAINHAND).isEmpty())
        {
            return true;
        }

        if (!model.getItemsOff().isEmpty() && !target.getEquipmentStack(EquipmentSlot.OFFHAND).isEmpty())
        {
            return true;
        }

        if (!model.getArmorSlots().isEmpty())
        {
            for (ArmorType type : model.getArmorSlots().keySet())
            {
                if (!target.getEquipmentStack(type.slot).isEmpty())
                {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * The channels phase for a reader outside the render: poses the model for the entity the
     * way the render does (rest &rarr; actions &rarr; pose) and leaves it there — the FK truth
     * the constraint stack starts from. {@code null} when the form has no model. A reader's
     * sample is never a repeat of the frame's evaluation, so the frame stamp is dropped first
     * and the evaluation always runs.
     */
    public ModelInstance evaluateChannels(IEntity entity, float transition)
    {
        this.ensureAnimator(transition);

        ModelInstance model = this.getModel();

        if (this.animator == null || model == null || model.model == null)
        {
            return null;
        }

        model.clearChannels();
        this.evaluateChannels(entity, model, transition);

        return model;
    }

    /**
     * The IK stage on the model as it stands (see {@link #evaluateChannels(IEntity, float)}):
     * the form's chains solved onto the bones' orientations, exactly as the render does before
     * drawing. {@code entityWorld} is the frame the film stands the entity in — what
     * {@code FilmEntityRenderer} renders it under — so the film's world-space targets are brought
     * into the model the way the render brings them; {@code null} solves against the model alone.
     */
    public void solveIK(ModelInstance model, Matrix4f entityWorld, float transition)
    {
        Matrix4f base = null;

        if (entityWorld != null)
        {
            /* The model's frame as the render establishes it: the entity's, then the form's own
             * transform and the model's scale, then the half turn every model renders under. */
            base = new Matrix4f(entityWorld);

            this.applyTransforms(base, transition);
            base.rotateY(MathUtils.PI);
        }

        this.runSteps(RigStep.BAKE, null, model, transition, base, null);
    }

    /**
     * Runs the rig's steps a pass asks for, in the frame's one order (see {@link RigStep}).
     * {@code world} is the model's world frame, {@code null} to run them model-local (the UI, the
     * matrix readers, the first person arm); {@code hook} is the pass the addons' pose hook is told.
     */
    private void runSteps(Set<RigStep> steps, IEntity entity, ModelInstance model, float transition, Matrix4f world, FormPoseEvents.Pass hook)
    {
        for (RigStep step : steps)
        {
            switch (step)
            {
                case SHAKE -> ModelShakeRuntime.apply(model.model, this.form, this.getShakeTime(entity, transition));
                case IK -> this.applyIK(model, world);
                case HOOK -> FormPoseEvents.MODEL_POSE.invoker().apply(this.form, entity, model, transition, world, hook);
                case PHYSICS -> this.applyPhysics(entity, model, transition, world);
                case SPLINE -> this.applySpline(model);
                case LIMITS -> this.applyConstraints(model);
                case WELDS -> model.followWelds();
            }
        }
    }

    private void applyIK(ModelInstance model, Matrix4f baseTransform)
    {
        model.form = this.form;

        boolean hasOverrides = baseTransform != null && this.form != null
            && (!this.form.ikTargetOverrides.isEmpty() || !this.form.poleTargetOverrides.isEmpty());

        if (!hasOverrides)
        {
            ModelIKRuntime.apply(model, null, null);
            return;
        }

        Matrix4f inv = new Matrix4f(baseTransform).invert();
        Map<String, Vector3f> local = toModelSpace(this.form.ikTargetOverrides, inv);
        Map<String, Vector3f> poleLocal = toModelSpace(this.form.poleTargetOverrides, inv);

        if (local.isEmpty() && poleLocal.isEmpty())
        {
            ModelIKRuntime.apply(model, null, null);
            return;
        }

        ModelIKRuntime.apply(model, local.isEmpty() ? null : local, poleLocal.isEmpty() ? null : poleLocal);
    }

    private void applySpline(ModelInstance model)
    {
        this.splineMotion = this.rest ? null : ModelSplineRuntime.apply(model, this.form);
    }

    private void applySplineMotion(MatrixStack stack)
    {
        if (this.splineMotion != null)
        {
            Matrix4f motion = this.splineMotion.matrix();
            stack.peek().getPositionMatrix().mul(motion);
            /* A scaled parent can make the conjugated motion affine, so preserve its shear
             * and use the inverse transpose for normals instead of decomposing it to TRS. */
            stack.peek().getNormalMatrix().mul(motion.normal(new Matrix3f()));
        }
    }

    /** World-space target overrides into the model's local space (the space the solver and pivot frames use). */
    private static Map<String, Vector3f> toModelSpace(Map<String, Vector3f> world, Matrix4f inv)
    {
        Map<String, Vector3f> local = new HashMap<>(world.size() * 2);

        for (Map.Entry<String, Vector3f> entry : world.entrySet())
        {
            String key = entry.getKey();
            Vector3f worldPos = entry.getValue();

            if (key == null || key.isEmpty() || worldPos == null)
            {
                continue;
            }

            Vector3f pos = new Vector3f(worldPos);
            inv.transformPosition(pos);
            local.put(key, pos);
        }

        return local;
    }

    private void applyPhysics(IEntity target, ModelInstance model, float transition, Matrix4f baseTransform)
    {
        model.lastBaseTransform = baseTransform;
        model.form = this.form;
        ModelPhysicsRuntime.apply(target, model, transition, baseTransform);
    }

    private void applyConstraints(ModelInstance model)
    {
        ModelConstraintsRuntime.apply(model);
    }

    private void renderArmor(IEntity target, MatrixStack stack, ArmorType type, ArmorSlot armorSlot, Color color, int overlay, int light)
    {
        Matrix4f matrix = this.bones.get(armorSlot.group).matrix();

        if (matrix != null)
        {
            CustomVertexConsumerProvider consumers = FormUtilsClient.getProvider();

            stack.push();
            MatrixStackUtils.multiply(stack, matrix);
            MatrixStackUtils.applyTransform(stack, armorSlot.transform);
            stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180F));

            CustomVertexConsumerProvider.hijackVertexFormat((l) -> RenderSystem.enableBlend());

            /* Translucent armor layers ride the deferred sorted pass (see
             * CustomVertexConsumerProvider#draw(RenderLayer)); only reached outside picking. */
            Vector3f armorOrigin = stack.peek().getPositionMatrix().getTranslation(new Vector3f());

            FormTranslucentQueue.setSortOrigin(new Matrix4f(RenderSystem.getModelViewMatrix()).transformPosition(armorOrigin));

            ActorEntityRenderer.armorRenderer.renderArmorSlot(stack, consumers, target, type.slot, type, light);
            consumers.draw();
            FormTranslucentQueue.setSortOrigin(null);

            CustomVertexConsumerProvider.clearRunnables();

            stack.pop();

            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
        }
    }

    private void renderItems(IEntity target, ModelInstance model, MatrixStack stack, EquipmentSlot slot, ModelTransformationMode mode, List<ArmorSlot> items, Color color, int overlay, int light)
    {
        ItemStack itemStack = target.getEquipmentStack(slot);

        if (itemStack != null && itemStack.isEmpty())
        {
            return;
        }

        /* The film's use state makes the vanilla item model predicates fire in
         * the third person too: a drawn bow bends and shows its arrow, a shield
         * blocks, a trident lifts. The donor must hold the very stack instance
         * being rendered - the predicates compare by identity. */
        ItemUsePose.Use use = ThirdPersonItemUse.get(target, slot == EquipmentSlot.MAINHAND);
        LivingEntity holder = use == null ? liveHolder(target) : ItemPredicateDonor.get(itemStack, use);

        for (ArmorSlot armorSlot : items)
        {
            Matrix4f matrix = this.bones.get(armorSlot.group).matrix();

            if (matrix != null)
            {
                CustomVertexConsumerProvider consumers = FormUtilsClient.getProvider();

                stack.push();
                MatrixStackUtils.multiply(stack, matrix);
                stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90F));
                stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180F));
                stack.translate(0F, 0.125F, 0F);
                MatrixStackUtils.applyTransform(stack, armorSlot.transform);

                PoseTransform itemPoseTr = this.form.itemPose.get().transforms.get(slot == EquipmentSlot.MAINHAND ? "main_hand" : "off_hand");
                if (itemPoseTr != null)
                {
                    if (!itemPoseTr.visible)
                    {
                        stack.pop();
                        continue;
                    }

                    MatrixStackUtils.applyTransform(stack, itemPoseTr);
                }

                CustomVertexConsumerProvider.hijackVertexFormat((l) -> RenderSystem.enableBlend());

                /* Translucent item layers (potions, glass blocks in hand) ride the deferred
                 * sorted pass; only reached outside picking. */
                Vector3f itemOrigin = stack.peek().getPositionMatrix().getTranslation(new Vector3f());

                FormTranslucentQueue.setSortOrigin(new Matrix4f(RenderSystem.getModelViewMatrix()).transformPosition(itemOrigin));

                consumers.setSubstitute(BBSRendering.getColorConsumer(color));

                /* For some reason, due to Sodium and my color consumer, in some cases items like Trident,
                 * shield, etc. not get rendered, but if in another arm there is another item, it does render...
                 * So, I render a 0 size oak button to circumvent that bug! */
                if (model.model instanceof BOBJModel)
                {
                    stack.push();
                    stack.scale(0F, 0F, 0F);
                    MinecraftClient.getInstance().getItemRenderer().renderItem(null, new ItemStack(Items.OAK_BUTTON), mode, mode == ModelTransformationMode.THIRD_PERSON_LEFT_HAND, stack, consumers, target.getWorld(), light, overlay, 0);
                    consumers.draw();
                    stack.pop();
                }

                MinecraftClient.getInstance().getItemRenderer().renderItem(holder, itemStack, mode, mode == ModelTransformationMode.THIRD_PERSON_LEFT_HAND, stack, consumers, target.getWorld(), light, overlay, 0);
                consumers.draw();
                consumers.setSubstitute(null);
                FormTranslucentQueue.setSortOrigin(null);

                CustomVertexConsumerProvider.clearRunnables();

                stack.pop();

                RenderSystem.enableDepthTest();
            }
        }
    }

    private void collectHandMatrix(MatrixCache matrices, MatrixStack stack, String prefix, String key, List<ArmorSlot> items)
    {
        if (items == null || items.isEmpty())
        {
            return;
        }

        ArmorSlot armorSlot = items.get(0);
        MatrixCacheEntry entry = this.bones.get(armorSlot.group);
        if (entry == null || entry.matrix() == null)
        {
            return;
        }

        stack.push();
        MatrixStackUtils.multiply(stack, entry.matrix());
        stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90F));
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180F));
        stack.translate(0F, 0.125F, 0F);
        MatrixStackUtils.applyTransform(stack, armorSlot.transform);

        Matrix4f origin = new Matrix4f(stack.peek().getPositionMatrix());

        PoseTransform itemPoseTr = this.form.itemPose.get().transforms.get(key);
        if (itemPoseTr != null)
        {
            MatrixStackUtils.applyTransform(stack, itemPoseTr);
        }

        Matrix4f matrix = new Matrix4f(stack.peek().getPositionMatrix());
        stack.pop();

        matrices.put(StringUtils.combinePaths(prefix, key), matrix, origin);
    }

    /**
     * Outside of a film - a player morphed into a form, or the one being
     * recorded - the entity holding the item is real and knows what it is doing,
     * so vanilla's model predicates get it as is. The film's own actors never
     * reach here: their state comes from the clips through the donor above.
     */
    private static LivingEntity liveHolder(IEntity target)
    {
        return target instanceof MCEntity mc && mc.getMcEntity() instanceof LivingEntity living ? living : null;
    }

    @Override
    public boolean renderArm(MatrixStack matrices, int light, AbstractClientPlayerEntity player, Hand hand)
    {
        if (this.renderFirstPersonHand(matrices, light, hand))
        {
            return true;
        }

        return super.renderArm(matrices, light, player, hand);
    }

    /**
     * Vanilla's frame for an empty first-person hand — {@code HeldItemRenderer#renderArmHoldingItem}
     * with no swing and no equip progress, up to where {@code PlayerEntityRenderer#renderArm} (and so
     * {@link #renderArm} above) is entered. This is what the model editor's first-person preview
     * multiplies before {@link #renderFirstPersonHand}, so the preview matches the game. The main hand
     * is the right arm; a left-handed player is not modelled here.
     */
    public static void applyFirstPersonArm(MatrixStack stack, boolean mainHand)
    {
        float f = mainHand ? 1F : -1F;

        stack.translate(f * 0.64F, -0.6F, -0.72F);
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(f * 45F));
        stack.translate(f * -1F, 3.6F, 3.5F);
        stack.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(f * 120F));
        stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(200F));
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(f * -135F));
        stack.translate(f * 5.6F, 0F, 0F);
    }

    /**
     * The model's first-person hand: only the branch under the slot's bone, placed by the slot's
     * transform in the arm frame the caller has set up (the game's own, or
     * {@link #applyFirstPersonArm}). Shared by the in-game arm and the model editor's preview.
     * Returns false when the model has no slot for that hand.
     */
    public boolean renderFirstPersonHand(MatrixStack matrices, int light, Hand hand)
    {
        ModelInstance model = this.getModel();

        if (this.animator != null && model != null)
        {
            ArmorSlot slot = hand == Hand.MAIN_HAND ? model.getFpMain() : model.getFpOffhand();

            if (slot == null)
            {
                return false;
            }

            Link link = this.form.texture.get();
            Link texture = link == null ? model.getTexture() : link;
            Color contextColor = Color.white();
            Color formColor = this.form.color.get();

            for (ModelGroup group : model.getModel().getAllGroups())
            {
                ModelGroup g = group;
                boolean visible = false;

                while (g != null)
                {
                    if (g.id.equals(slot.group))
                    {
                        visible = true;

                        break;
                    }

                    g = g.parent;
                }

                group.visible = visible;
            }

            /* The cached channel evaluation is of the posed model, and this reset leaves the
             * bind pose behind: a stamp left standing would have the next pass restore only
             * the constraint writes on top of it - see evaluateChannels' own rest branch. */
            model.model.resetPose();
            model.clearChannels();

            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
            MatrixStackUtils.applyTransform(matrices, slot.transform);

            BBSModClient.getTextures().bindTexture(FormPbr.resolveAlbedo(this.form, "", texture, BBSModClient.getTextures().getTexture(texture)));

            Supplier<ShaderProgram> mainShader = BBSRendering.isIrisWorldShadersEnabled() || !model.isVAORendered()
                ? GameRenderer::getRenderTypeEntityTranslucentCullProgram
                : BBSShaders::getModel;

            RenderSystem.enableDepthTest();
            RenderSystem.enableBlend();

            this.renderingArm = true;

            /* Vanilla's renderArm zeroes the arm's pitch: the first person arm
             * is never bent by the use poses, they belong to the third person. */
            ItemUsePose.setSuppressed(true);

            try
            {
                this.renderModel(this.entity, mainShader, matrices, model, light, OverlayTexture.DEFAULT_UV, contextColor, formColor, false, null, 0F, null);
            }
            finally
            {
                this.renderingArm = false;
                ItemUsePose.setSuppressed(false);
            }

            for (ModelGroup group : model.getModel().getAllGroups())
            {
                group.visible = true;
            }

            matrices.pop();

            return true;
        }

        return false;
    }

    @Override
    public void render3D(FormRenderingContext context)
    {
        this.splineMotion = null;
        this.ensureAnimator(context.getTransition());

        ModelInstance model = this.getModel();

        if (this.animator != null && model != null)
        {
            Link link = this.form.texture.get();
            Link texture = link == null ? model.getTexture() : link;
            Color contextColor = this.renderContextColor.set(context.color, true);
            Color formColor = this.form.color.get();

            if (context.isPicking())
            {
                contextColor.mul(formColor);
                formColor = Color.white();
            }
            RepeatedFormRender repeated = RepeatedFormRender.current();
            RepeatedFormRender.ModelPose pose = repeated == null ? null : repeated.pose(this);
            if (pose == null) this.evaluateChannels(context.entity, model, context.getTransition());
            else
            {
                pose.restore();
                this.splineMotion = pose.motion;
            }

            context.stack.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
            if (context.world != null)
            {
                context.world.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
            }

            Texture textureObject = BBSModClient.getTextures().getTexture(texture);

            BBSModClient.getTextures().bindTexture(FormPbr.resolveAlbedo(this.form, "", texture, textureObject));

            /* Deliberately the wider question - "is a pack loaded at all" - and not
             * isIrisWorldShadersEnabled(). What hangs off this below is the alpha handling, and
             * that has to stay put where a pack can see the result. Inside a framebuffer form
             * the pack stops shading, but the pixels still end up in its world: dropping the
             * cutout degrade there turns blending back on, the parts land in the buffer
             * premultiplied with alpha squared, and the quad multiplies by alpha once more. */
            boolean irisWorld = BBSRendering.isIrisShadersEnabled() && BBSRendering.isRenderingWorld();

            /* Under shaders we can't split opaque/translucent per pixel (Iris strips our PassMode),
             * so a texture with semi-transparent texels would either hide what's behind it or drop
             * the whole model out of Photon's translucent handling. Degrade gracefully to alpha
             * cutout: the cutout program's baked alpha test turns fully-transparent texels into
             * proper holes and draws the rest as a solid, normally-shaded entity. Only for texture
             * translucency at full colour — a uniform colour fade must stay translucent, or the
             * cutout test would erase the whole faded model.
             *
             * The material tab's explicit render layer overrides the heuristic: SOLID and CUTOUT
             * draw immediately with blending off (CUTOUT rides the cutout program's alpha test
             * under Iris; without Iris the BBS shader's own discard covers it), TRANSLUCENT forbids
             * the cutout degrade so the model stays in the pack's translucent phase. */
            int renderLayer = this.form.renderLayer.get();
            boolean cutout = renderLayer == Form.LAYER_AUTO
                ? irisWorld && textureObject != null && textureObject.hasTranslucency()
                    && contextColor.a >= 1F && formColor.a >= 1F && !model.hasTranslucency()
                : renderLayer == Form.LAYER_CUTOUT && irisWorld;
            boolean noBlend = cutout || renderLayer == Form.LAYER_SOLID
                || (renderLayer == Form.LAYER_CUTOUT && !irisWorld);
            boolean suspendQueue = irisWorld || renderLayer == Form.LAYER_SOLID || renderLayer == Form.LAYER_CUTOUT;

            /* The program, unlike the alpha handling above, does follow whether the pack is
             * shading this very draw: off-screen it has stopped, and our own is the better one. */
            Supplier<ShaderProgram> mainShader = cutout
                ? GameRenderer::getRenderTypeEntityCutoutProgram
                : (BBSRendering.isIrisWorldShadersEnabled() || !model.isVAORendered())
                    ? GameRenderer::getRenderTypeEntityTranslucentCullProgram
                    : BBSShaders::getModel;
            Supplier<ShaderProgram> shader = this.getShader(context, mainShader, BBSShaders::getPickerModelsProgram);

            if (FramebufferDebug.inside())
            {
                FramebufferDebug.log("model", "shader=" + FramebufferDebug.shader(shader.get())
                    + " irisWorld=" + irisWorld + " shadingThisDraw=" + BBSRendering.isIrisWorldShadersEnabled()
                    + " vao=" + model.isVAORendered() + " cutout=" + cutout + " noBlend=" + noBlend + " suspendQueue=" + suspendQueue
                    + " picking=" + context.isPicking() + " renderLayer=" + renderLayer
                    + " texture=" + (textureObject == null ? "null" : textureObject.id + "/translucent=" + textureObject.hasTranslucency())
                    + " alpha=" + contextColor.a + "/" + formColor.a
                    + " | " + FramebufferDebug.bindings());
            }

            boolean wasActive = false;

            if (suspendQueue)
            {
                /* Under Iris the model always draws right now, in the phase its program is meant
                 * for. The end-of-frame replay runs after a deferred pack's shading composite —
                 * Photon never shades it and the model vanishes (a 1% colour fade used to fall
                 * into that path). Vanilla translucent entities don't sort either: vanilla-level
                 * blending is the ceiling under shaders, the sorted queue stays a no-shader
                 * feature. The explicit SOLID/CUTOUT layers opt out of the queue too. */
                wasActive = FormTranslucentQueue.suspend();
            }

            if (noBlend)
            {
                /* Blend off to match the vanilla cutout render type: semi-transparent texels
                 * draw solid instead of smearing over the gbuffer. */
                RenderSystem.disableBlend();
            }

            try
            {
                this.renderModel(context.entity, shader, context.stack, model, context.light, context.overlay, contextColor, formColor, false, context.stencilMap, context.getTransition(), context.world);
            }
            finally
            {
                if (FramebufferDebug.inside())
                {
                    FramebufferDebug.log("model", "after draw | " + FramebufferDebug.bindings());
                    FramebufferDebug.log("model", "after draw | " + FramebufferDebug.glState());
                    FramebufferDebug.log("model", "after draw | " + FramebufferDebug.samplers());
                }

                if (noBlend)
                {
                    RenderSystem.enableBlend();
                }

                if (suspendQueue)
                {
                    FormTranslucentQueue.restore(wasActive);
                }
            }
        }
    }

    @Override
    protected void updateStencilMap(FormRenderingContext context)
    {
        ModelInstance model = this.getModel();

        if (model == null || model.model == null || context.stencilMap == null)
        {
            return;
        }

        model.fillStencilMap(context.stencilMap, this.form);
    }

    private void captureMatrices(ModelInstance model)
    {
        this.captureMatrices(model, true);
    }

    private void captureMatrices(ModelInstance model, boolean includeEvaluatedRotation)
    {
        this.bones.clear();
        model.captureMatrices(this.bones, includeEvaluatedRotation);
        if (this.splineMotion != null)
        {
            for (Map.Entry<String, MatrixCacheEntry> entry : this.bones.entrySet())
            {
                this.splineMotion.matrix().mul(entry.getValue().matrix(), entry.getValue().matrix());
                this.splineMotion.matrix().mul(entry.getValue().origin(), entry.getValue().origin());
            }
        }
    }

    @Override
    public void renderBodyParts(FormRenderingContext context)
    {
        List<BodyPart> parts = this.form.parts.getAllTyped();

        if (!parts.isEmpty())
        {
            context.stack.push();
            if (context.world != null)
            {
                context.world.push();
            }

            ModelInstance carrier = this.getModel();
            Matrix4f root = new Matrix4f(context.stack.peek().getPositionMatrix());

            for (int i = 0, c = parts.size(); i < c; i++)
            {
                BodyPart part = parts.get(i);
                boolean snowballParticle = this.form.isSnowballModel()
                    && part.getForm() instanceof ParticleForm pf
                    && ("snowball_trail".equals(pf.effect.get()) || "snowball_impact".equals(pf.effect.get()));
                Matrix4f bone = this.bones.get(part.bone.get()).matrix();
                Matrix4f matrix = part.filterBoneMatrix(bone);

                context.stack.push();
                if (context.world != null)
                {
                    context.world.push();
                }

                if (snowballParticle)
                {
                    /* Keep snowball trail/impact particles at full size even when the snowball's
                     * own Transform is scaled to 0 (e.g. hiding the snowball body on impact). */
                    Matrix4f stackMat = context.stack.peek().getPositionMatrix();
                    stackMat.translation(stackMat.m30(), stackMat.m31(), stackMat.m32());
                    context.stack.peek().getNormalMatrix().identity();

                    if (context.world != null)
                    {
                        Matrix4f worldMat = context.world.peek().getPositionMatrix();
                        worldMat.translation(worldMat.m30(), worldMat.m31(), worldMat.m32());
                        context.world.peek().getNormalMatrix().identity();
                    }
                }
                else if (matrix != null)
                {
                    MatrixStackUtils.multiply(context.stack, matrix);
                    if (context.world != null)
                    {
                        MatrixStackUtils.multiply(context.world, matrix);
                    }
                }
                else
                {
                    this.applySplineMotion(context.stack);
                    context.stack.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
                    if (context.world != null)
                    {
                        this.applySplineMotion(context.world);
                        context.world.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
                    }
                }

                /* The bone the part is worn on, whole (not filtered like the part's frame), as a box to stay in. */
                CarrierClip.push(carrier != null && carrier.model instanceof Model cubic ? CarrierClip.of(cubic, part.bone.get(), root, bone) : null);
                this.renderBodyPart(part, context);
                CarrierClip.pop();

                context.stack.pop();
                if (context.world != null)
                {
                    context.world.pop();
                }
            }

            context.stack.pop();
            if (context.world != null)
            {
                context.world.pop();
            }
        }

        this.bones.clear();
    }

    @Override
    public void collectMatrices(IEntity entity, MatrixStack stack, MatrixCache matrices, String prefix, float transition)
    {
        this.splineMotion = null;
        FormPoseEvents.PARENT_FRAME.invoker().capture(this.form, entity, stack.peek().getPositionMatrix(), prefix, transition);

        ModelInstance model = this.getModel();
        Matrix4f mm = new Matrix4f();
        Matrix4f oo = new Matrix4f();

        stack.push();
        this.applyTransforms(stack, true, transition);
        oo.set(stack.peek().getPositionMatrix());
        stack.pop();

        stack.push();
        this.applyTransforms(stack, false, transition);
        mm.set(stack.peek().getPositionMatrix());

        matrices.putForm(prefix, mm, oo, this.getFramePivot());

        /* Collect bones and add them to matrix list */
        if (this.animator != null && model != null)
        {
            this.evaluateChannels(entity, model, transition);

            /* Solve IK here too, so a bone anchored to an IK-driven bone (a head pinned to
             * body_upper) rides the solved pose — these matrices feed the anchor system, the
             * gizmo and trackers, which otherwise see the FK-only pose the render path moved
             * past. The live-drag world-space target overrides need a base transform this
             * local pass doesn't carry, so the config/`ik`-track solve runs (controllers
             * keyed into the pose are already baked in and reached). */
            this.runSteps(RigStep.READERS, entity, model, transition, null, FormPoseEvents.Pass.MATRICES);

            stack.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
            this.captureMatrices(model);
        }

        for (Map.Entry<String, MatrixCacheEntry> entry : this.bones.entrySet())
        {
            Matrix4f matrix = new Matrix4f();
            Matrix4f o = new Matrix4f();

            stack.push();
            MatrixStackUtils.multiply(stack, entry.getValue().matrix());
            matrix.set(stack.peek().getPositionMatrix());
            stack.pop();

            stack.push();
            MatrixStackUtils.multiply(stack, entry.getValue().origin());
            o.set(stack.peek().getPositionMatrix());
            stack.pop();

            matrices.put(StringUtils.combinePaths(prefix, entry.getKey()), matrix, o, entry.getValue().evaluatedRotation(), entry.getValue().offBody());
        }

        if (model != null)
        {
            this.collectHandMatrix(matrices, stack, prefix, "main_hand", model.getItemsMain());
            this.collectHandMatrix(matrices, stack, prefix, "off_hand", model.getItemsOff());
        }

        /* Recursively do the same thing with body parts */
        for (BodyPart part : this.form.parts.getAllTyped())
        {
            Form form = part.getForm();

            if (form != null)
            {
                Matrix4f matrix = part.filterBoneMatrix(this.bones.get(part.bone.get()).matrix());

                stack.push();

                if (matrix != null)
                {
                    MatrixStackUtils.multiply(stack, matrix);
                }
                else
                {
                    this.applySplineMotion(stack);
                    stack.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
                }

                MatrixStackUtils.applyTransform(stack, part.transform.get());

                FormRenderer formRenderer = FormUtilsClient.getRenderer(form);

                if (formRenderer != null)
                {
                    formRenderer.collectMatrices(part.getRenderEntity(entity), stack, matrices, StringUtils.combinePaths(prefix, part.getId()), transition);
                }

                stack.pop();
            }
        }

        stack.pop();

        this.bones.clear();
    }

    /**
     * Form-local displacement that drags the shadow under the model's perceived position: how far the
     * model has moved from its bind pose, counting BOTH the form's own transform (its keyframes) and
     * the anchor bone's root motion. Falls back to the base form-transform displacement when there's
     * no model or no anchor bone, so every form still shifts its shadow by its transform.
     */
    @Override
    public Vector3f getShadowDisplacement(IEntity entity, float transition)
    {
        ModelInstance model = this.getModel();

        if (model == null)
        {
            return super.getShadowDisplacement(entity, transition);
        }

        String anchor = model.getAnchor();

        if (anchor == null || anchor.isEmpty())
        {
            List<mchorse.bbs_mod.cubic.spline.SplineIK> splines = this.form.splines.getAllTyped();

            for (int i = 0, c = splines.size(); i < c; i++)
            {
                mchorse.bbs_mod.cubic.spline.SplineIK spline = splines.get(i);

                if (spline.moveModel.get() && this.form.splineIK.get().get(spline.getId()).influence > 0F)
                {
                    this.ensureAnimator(transition);
                    Vector3f movedOrigin = this.sampleBoneOrigin(entity, transition, null, false);
                    if (movedOrigin != null) return movedOrigin;
                    break;
                }
            }

            return super.getShadowDisplacement(entity, transition);
        }

        int poseVersion = this.form.getPoseVersion();
        int entityAge = entity == null ? 0 : entity.getAge();
        Float filmTick = RenderFrame.getFilmTick(this.form);

        if (this.shadowCacheDisplacement != null
            && this.shadowCacheModel == model
            && this.shadowCacheEntity == entity
            && this.shadowCachePoseVersion == poseVersion
            && this.shadowCacheEntityAge == entityAge
            && Float.compare(this.shadowCacheTransition, transition) == 0
            && Objects.equals(this.shadowCacheFilmTick, filmTick))
        {
            return new Vector3f(this.shadowCacheDisplacement);
        }

        Vector3f rest = model.getCachedRestAnchorOrigin(anchor);

        if (rest == null)
        {
            rest = this.sampleBoneOrigin(entity, transition, anchor, true);

            if (rest != null)
            {
                model.cacheRestAnchorOrigin(anchor, rest);
            }
        }

        Vector3f current = this.sampleBoneOrigin(entity, transition, anchor, false);

        if (current == null || rest == null)
        {
            return super.getShadowDisplacement(entity, transition);
        }

        Vector3f result = current.sub(rest);

        this.shadowCacheModel = model;
        this.shadowCacheEntity = entity;
        this.shadowCachePoseVersion = poseVersion;
        this.shadowCacheEntityAge = entityAge;
        this.shadowCacheTransition = transition;
        this.shadowCacheFilmTick = filmTick;
        this.shadowCacheDisplacement = new Vector3f(result);

        return result;
    }

    /**
     * Capture a bone's origin translation in form-local space, either in the current animated pose
     * ({@code rest = false}) or the model's rest/bind pose ({@code rest = true}). Mirrors the root-form
     * portion of {@link #collectMatrices} so both samples share the same frame and the form's own
     * transform cancels out when they are subtracted.
     */
    private Vector3f sampleBoneOrigin(IEntity entity, float transition, String bone, boolean rest)
    {
        this.splineMotion = null;
        ModelInstance model = this.getModel();

        if (model == null)
        {
            return null;
        }

        MatrixStack stack = new MatrixStack();

        stack.push();

        /* The current sample includes the form's own transform (so its keyframes move the shadow); the
         * rest sample omits it and stays in the bind pose, so subtracting the two yields the full
         * displacement of the model from rest — form transform plus anchor-bone root motion. The
         * model's default scale is static, though, so it must be applied to BOTH samples or it won't
         * cancel and the bind pose ends up at a different height (a constant ~1/16 shadow sink). */
        if (rest)
        {
            Vector3f scale = model.getScale();

            stack.scale(scale.x, scale.y, scale.z);
        }
        else
        {
            this.applyTransforms(stack, false, transition);
        }

        if (rest || this.animator == null)
        {
            /* Same as above: the rest sample wipes the live channels the posed evaluation left,
             * so the stamp must go with them - otherwise the render that follows this sampling
             * hits the cache and draws the bind pose (the form's pose silently gone). */
            model.model.resetPose();
            model.clearChannels();
        }
        else
        {
            this.evaluateChannels(entity, model, transition);

            /* Only a spline moves the sampled origin off the channels (it may carry the whole
             * model), so only with one does the pose of the matrix readers run, including an
             * IK-driven parent of the travelling chain and addon pose contributions. */
            if (!this.form.splines.getAllTyped().isEmpty())
            {
                this.runSteps(RigStep.READERS, entity, model, transition, null, FormPoseEvents.Pass.MATRICES);
            }
        }

        stack.multiply(RotationAxis.POSITIVE_Y.rotation(MathUtils.PI));
        if (bone == null)
        {
            this.applySplineMotion(stack);
            Vector3f origin = stack.peek().getPositionMatrix().getTranslation(new Vector3f());
            stack.pop();
            return origin;
        }

        /* Fast path for cubic models: walk only the anchor bone's ancestor chain (1-3 bones)
         * instead of capturing full matrices for every bone in the skeleton into a HashMap. */
        if (model.model instanceof Model cubicModel)
        {
            mchorse.bbs_mod.cubic.data.model.ModelGroup target = null;
            List<mchorse.bbs_mod.cubic.data.model.ModelGroup> ordered = cubicModel.getOrderedGroups();

            for (int i = 0, size = ordered.size(); i < size; i++)
            {
                mchorse.bbs_mod.cubic.data.model.ModelGroup g = ordered.get(i);

                if (bone.equals(g.id))
                {
                    target = g;
                    break;
                }
            }

            if (target == null)
            {
                stack.pop();
                return null;
            }

            this.shadowBoneChain.clear();

            for (mchorse.bbs_mod.cubic.data.model.ModelGroup cur = target; cur != null; cur = cur.parent)
            {
                this.shadowBoneChain.add(cur);
            }

            for (int i = this.shadowBoneChain.size() - 1; i >= 1; i--)
            {
                mchorse.bbs_mod.cubic.data.model.ModelGroup ancestor = this.shadowBoneChain.get(i);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.offsetGroup(stack, ancestor);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.translateGroup(stack, ancestor);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.moveToGroupPivot(stack, ancestor);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.rotateGroup(stack, ancestor);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.scaleGroup(stack, ancestor);
                mchorse.bbs_mod.cubic.render.ICubicRenderer.moveBackFromGroupPivot(stack, ancestor);
            }

            mchorse.bbs_mod.cubic.render.ICubicRenderer.offsetGroup(stack, target);
            mchorse.bbs_mod.cubic.render.ICubicRenderer.translateGroup(stack, target);
            stack.translate(target.initial.translate.x / 16F, target.initial.translate.y / 16F, target.initial.translate.z / 16F);

            Vector3f result = stack.peek().getPositionMatrix().getTranslation(new Vector3f());
            this.shadowBoneChain.clear();
            stack.pop();

            return result;
        }

        this.captureMatrices(model);

        Vector3f result = null;
        MatrixCacheEntry entry = this.bones.get(bone);

        if (entry != null)
        {
            stack.push();
            MatrixStackUtils.multiply(stack, entry.origin());
            result = stack.peek().getPositionMatrix().getTranslation(new Vector3f());
            stack.pop();
        }

        this.bones.clear();
        stack.pop();

        return result;
    }

    private void syncSnowballParts()
    {
        if (!this.form.isSnowballModel())
        {
            return;
        }

        this.form.ensureSnowballParts();

        boolean trailActive = this.form.snowTrail.get() && !this.form.snowballImpact.get();
        boolean impactActive = this.form.snowballImpact.get();

        for (BodyPart part : this.form.parts.getAllTyped())
        {
            if (part.getForm() instanceof ParticleForm particle)
            {
                String effect = particle.effect.get();

                if ("snowball_trail".equals(effect))
                {
                    particle.paused.set(!trailActive);
                    float size = this.form.snowTrailSize.get();
                    particle.transform.get().scale.set(size, size, size);
                }
                else if ("snowball_impact".equals(effect))
                {
                    particle.paused.set(!impactActive);
                    float size = this.form.snowballImpactSize.get();
                    particle.transform.get().scale.set(size, size, size);
                }
            }
        }
    }

    private void triggerSnowballImpact()
    {
        this.form.ensureSnowballParts();

        for (BodyPart part : this.form.parts.getAllTyped())
        {
            if (part.getForm() instanceof ParticleForm particle && "snowball_impact".equals(particle.effect.get()))
            {
                particle.paused.set(false);

                if (FormUtilsClient.getRenderer(particle) instanceof ParticleFormRenderer renderer)
                {
                    renderer.triggerBurst();
                }
            }
        }
    }

    @Override
    public void tick(IEntity entity)
    {
        this.ensureAnimator(0F);

        if (this.animator != null)
        {
            this.animator.update(entity);
        }

        if (this.form.isSnowballModel())
        {
            float keyTick = this.form.snowballImpactKeyTick;
            boolean impactActive = this.form.snowballImpact.get();
            boolean keyTriggered = impactActive && !Float.isNaN(keyTick) && Float.compare(keyTick, this.lastSnowballImpactKeyTick) != 0;
            boolean edgeTriggered = impactActive && Float.isNaN(keyTick) && !this.wasSnowballImpact;

            if (keyTriggered || edgeTriggered)
            {
                this.wasSnowballImpact = true;
                this.lastSnowballImpactKeyTick = keyTick;
                this.snowballExplodeTicks = 0F;
                this.triggerSnowballImpact();
            }
            else if (impactActive)
            {
                this.wasSnowballImpact = true;
                ModelInstance model = this.getModel();

                if (model != null && model.getAnimations() != null)
                {
                    Animation explode = model.getAnimations().get("explode");

                    if (explode != null)
                    {
                        this.snowballExplodeTicks = Math.min(this.snowballExplodeTicks + 1F, explode.getLengthInTicks());
                    }
                }
            }
            else
            {
                this.wasSnowballImpact = false;
                this.snowballExplodeTicks = 0F;

                if (Float.isNaN(keyTick))
                {
                    this.lastSnowballImpactKeyTick = Float.NaN;
                }
            }

            this.syncSnowballParts();
        }
    }
}
