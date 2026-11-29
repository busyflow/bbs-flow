package mchorse.bbs_mod.cubic.animation;

import mchorse.bbs_mod.bobj.BOBJBone;
import mchorse.bbs_mod.cubic.IModel;
import mchorse.bbs_mod.cubic.IModelInstance;
import mchorse.bbs_mod.cubic.data.animation.Animation;
import mchorse.bbs_mod.cubic.data.animation.Animations;
import mchorse.bbs_mod.cubic.data.model.Model;
import mchorse.bbs_mod.cubic.data.model.ModelGroup;
import mchorse.bbs_mod.forms.entities.IEntity;
import mchorse.bbs_mod.utils.MathUtils;
import mchorse.bbs_mod.utils.joml.Matrices;
import mchorse.bbs_mod.utils.pose.Transform;
import mchorse.bbs_mod.utils.interps.Lerps;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.List;

public class ProceduralAnimator implements IAnimator
{
    /**
     * {@code BipedEntityModel.setAngles}' riding block, in vanilla's own terms - radians and
     * vanilla's signs - off the 1.20.4 bytecode, the same way the arm poses were taken. Each
     * rig converts them into its own units and directions where they're applied.
     */
    private static final float RIDING_ARM_PITCH = -0.62831855F;
    private static final float RIDING_LEG_PITCH = -1.4137167F;
    private static final float RIDING_LEG_YAW = 0.31415927F;
    private static final float RIDING_LEG_ROLL = 0.07853982F;

    public ActionPlayback basePre;
    public ActionPlayback basePost;

    private IModelInstance model;

    @Override
    public List<String> getActions()
    {
        return Arrays.asList("base_pre", "base_post");
    }

    @Override
    public void setup(IModelInstance model, ActionsConfig actions, boolean fade)
    {
        this.model = model;

        this.basePre = this.createAction(this.basePre, actions.getConfig("base_pre"), true);
        this.basePost = this.createAction(this.basePost, actions.getConfig("base_post"), true);
    }

    /**
     * Create an action with default priority
     */
    public ActionPlayback createAction(ActionPlayback old, ActionConfig config, boolean looping)
    {
        return this.createAction(old, config, looping, 1);
    }

    /**
     * Create an action playback based on given arguments. This method
     * is used for creating actions so it was easier to tell which
     * actions are missing. Besides that, you can pass an old action so
     * in form merging situation it wouldn't interrupt animation.
     */
    public ActionPlayback createAction(ActionPlayback old, ActionConfig config, boolean looping, int priority)
    {
        Animations animations = this.model == null ? null : this.model.getAnimations();

        if (animations == null)
        {
            return null;
        }

        Animation action = animations.get(config.name);

        /* If given action is missing, then omit creation of ActionPlayback */
        if (action == null)
        {
            return null;
        }

        /* If old is the same, then there is no point creating a new one */
        if (old != null && old.action == action)
        {
            old.config = config;
            old.setSpeed(1);

            return old;
        }

        return new ActionPlayback(action, config, looping, priority);
    }

    @Override
    public void update(IEntity entity)
    {
        /* Update primary actions */
        if (this.basePre != null)
        {
            this.basePre.update();
        }

        if (this.basePost != null)
        {
            this.basePost.update();
        }
    }

    @Override
    public void applyActions(IEntity target, IModelInstance armature, float transition)
    {
        if (target == null)
        {
            return;
        }

        if (this.basePre != null)
        {
            this.basePre.apply(target, armature.getModel(), transition, 1F, false);
        }

        IModel model = armature.getModel();
        java.util.Map<String, String> assignments = armature.getProceduralBones();
        String headBone = ProceduralBone.HEAD.resolve(model, assignments);
        String torsoBone = ProceduralBone.TORSO.resolve(model, assignments);
        String rightArmBone = ProceduralBone.RIGHT_ARM.resolve(model, assignments);
        String leftArmBone = ProceduralBone.LEFT_ARM.resolve(model, assignments);
        String rightLegBone = ProceduralBone.RIGHT_LEG.resolve(model, assignments);
        String leftLegBone = ProceduralBone.LEFT_LEG.resolve(model, assignments);
        String anchorBone = ProceduralBone.ANCHOR.resolve(model, assignments);
        ItemStack main = target.getEquipmentStack(EquipmentSlot.MAINHAND);
        ItemStack offhand = target.getEquipmentStack(EquipmentSlot.OFFHAND);

        boolean isRolling = target.getRoll() > 4;
        boolean isInSwimmingPose = target.getEntityPose() == EntityPose.SWIMMING;

        /* Common variables */
        float handSwingProgress = target.getHandSwingProgress(transition);
        float age = target.getAge() + transition;
        float bodyYaw = Lerps.lerp(target.getPrevBodyYaw(), target.getBodyYaw(), transition);
        float headYaw = Lerps.lerp(target.getPrevHeadYaw(), target.getHeadYaw(), transition);
        float yaw = headYaw - bodyYaw;
        float pitch = Lerps.lerp(target.getPrevPitch(), target.getPitch(), transition);
        float limbSpeed = target.getLimbSpeed(transition);
        float limbPhase = target.getLimbPos(transition);
        float leaningPitch = target.getLeaningPitch(transition);

        /* Holding something up stops the swimming stroke - vanilla checks isUsingItem, and a
         * use pose is exactly what that resolves to here. */
        boolean usingItem = ItemUsePose.get(target, true) != null || ItemUsePose.get(target, false) != null;

        float coefficient = 1F;

        if (isRolling)
        {
            coefficient = (float) (target.getVelocity().lengthSquared() / 0.2D);
            coefficient = Math.max(1F, coefficient * coefficient * coefficient);
        }

        model.resetPose();

        if (target.isSneaking())
        {
            model.applyPose(armature.getSneakingPose());

            /* The code below finalizes bones in euler, and the sneaking pose fully lives in its euler
             * readback — drop the composed orientation so the euler writes stay authoritative. */
            for (ModelGroup group : model.getAllGroups())
            {
                group.orient = null;
            }

            for (BOBJBone bone : model.getAllBOBJBones())
            {
                bone.orient = null;
            }
        }

        /* For regular models */
        if (model instanceof Model cubic)
        {
            ModelGroup anchorGroup = anchorBone.isEmpty() ? null : cubic.getGroup(anchorBone);
            ModelGroup headGroup = headBone.isEmpty() ? null : cubic.getGroup(headBone);
            ModelGroup rightArm = rightArmBone.isEmpty() ? null : cubic.getGroup(rightArmBone);
            ModelGroup leftArm = leftArmBone.isEmpty() ? null : cubic.getGroup(leftArmBone);
            ModelGroup torso = torsoBone.isEmpty() ? null : cubic.getGroup(torsoBone);
            ModelGroup rightLeg = rightLegBone.isEmpty() ? null : cubic.getGroup(rightLegBone);
            ModelGroup leftLeg = leftLegBone.isEmpty() ? null : cubic.getGroup(leftLegBone);

            if (anchorGroup != null)
            {
                if (target.isUsingRiptide())
                {
                    /* Riptide spin was rotate.x·rotate2.y (a pitch then a Y spin
                     * composed after); with rotate2 gone, hold that exact
                     * composition as a quaternion (degrees for cubic current). */
                    anchorGroup.current.rotationMode = Transform.RotationMode.QUATERNION;
                    anchorGroup.current.quat.set(Matrices.toQuaternionZYXDegrees(-90.0F - pitch, 0F, 0F)
                        .mul(Matrices.toQuaternionZYXDegrees(0F, age * -75.0F, 0F)));
                }

                if (target.isFallFlying())
                {
                    float roll = target.getRoll() + transition;
                    float riptide = MathHelper.clamp(roll * roll / 100F, 0F, 1F);

                    if (!target.isUsingRiptide())
                    {
                        anchorGroup.current.rotate.x = riptide * (-90 - pitch);
                    }

                    Vec3d look = target.getRotationVec(transition);
                    Vec3d velocity = target.lerpVelocity(transition);
                    double vl = velocity.horizontalLengthSquared();
                    double ll = look.horizontalLengthSquared();

                    if (vl > 0 && ll > 0)
                    {
                        double m = (velocity.x * look.x + velocity.z * look.z) / Math.sqrt(vl * ll);
                        double n = velocity.x * look.z - velocity.z * look.x;

                        anchorGroup.current.rotate.y = MathUtils.toDeg((float)(Math.signum(n) * Math.acos(m)));
                    }
                }
                else if (leaningPitch > 0F)
                {
                    float newPitch = target.isTouchingWater() ? -90F - pitch : -90F;

                    anchorGroup.current.rotate.x = MathHelper.lerp(leaningPitch, 0F, newPitch);

                    if (target.getEntityPose() == EntityPose.SWIMMING)
                    {
                        anchorGroup.current.translate.y -= 0.5F * 16F;
                        anchorGroup.current.translate.z += 0.3F * 16F;
                    }
                }
            }

            if (headGroup != null && headGroup != anchorGroup)
            {
                /* The look direction must not erase the authored sneaking head offset. */
                float sneakX = target.isSneaking() ? headGroup.current.rotate.x - headGroup.initial.rotate.x : 0F;
                float sneakY = target.isSneaking() ? headGroup.current.rotate.y - headGroup.initial.rotate.y : 0F;
                if (target.isSneaking()) headGroup.current.rotate.x = headGroup.initial.rotate.x;
                headGroup.current.rotate.y = -yaw;

                if (isRolling)
                {
                    headGroup.current.rotate.x = 45;
                }
                else if (leaningPitch > 0F)
                {
                    headGroup.current.rotate.x = this.lerpAngle(leaningPitch, headGroup.current.rotate.x, isInSwimmingPose ? 45 : -pitch);
                }
                else
                {
                    headGroup.current.rotate.x = -pitch;
                }
                headGroup.current.rotate.x += sneakX;
                headGroup.current.rotate.y += sneakY;
            }
            else if (headGroup == anchorGroup)
            {
                headGroup = null;
            }

            if (rightArm != null && rightArm != anchorGroup && rightArm != headGroup)
            {
                rightArm.current.rotate.x += MathUtils.toDeg(MathHelper.cos(limbPhase * 0.6662F) * 2.0F * limbSpeed * 0.5F / coefficient);
                rightArm.current.rotate.z += MathUtils.toDeg(1F * (MathHelper.cos(-age * 0.09F) * 0.05F + 0.05F));
                rightArm.current.rotate.x += MathUtils.toDeg(1F * MathHelper.sin(-age * 0.067F) * 0.05F);
            }
            else
            {
                rightArm = null;
            }

            if (leftArm != null && leftArm != anchorGroup && leftArm != headGroup && leftArm != rightArm)
            {
                leftArm.current.rotate.x += MathUtils.toDeg(MathHelper.cos(limbPhase * 0.6662F + 3.1415927F) * 2.0F * limbSpeed * 0.5F / coefficient);
                leftArm.current.rotate.z += MathUtils.toDeg(-1F * (MathHelper.cos(-age * 0.09F) * 0.05F + 0.05F));
                leftArm.current.rotate.x += MathUtils.toDeg(-1F * MathHelper.sin(-age * 0.067F) * 0.05F);
            }
            else
            {
                leftArm = null;
            }

            if (torso == anchorGroup || torso == headGroup || torso == rightArm || torso == leftArm)
            {
                torso = null;
            }

            if (rightLeg != null && rightLeg != anchorGroup && rightLeg != headGroup && rightLeg != rightArm && rightLeg != leftArm && rightLeg != torso)
            {
                rightLeg.current.rotate.x = MathUtils.toDeg(MathHelper.cos(limbPhase * 0.6662F + 3.1415927F) * 1.4F * limbSpeed / coefficient);
            }
            else
            {
                rightLeg = null;
            }

            if (leftLeg != null && leftLeg != anchorGroup && leftLeg != headGroup && leftLeg != rightArm && leftLeg != leftArm && leftLeg != torso && leftLeg != rightLeg)
            {
                leftLeg.current.rotate.x = MathUtils.toDeg(MathHelper.cos(limbPhase * 0.6662F) * 1.4F * limbSpeed / coefficient);
            }
            else
            {
                leftLeg = null;
            }

            /* Vanilla seats a rider right here, after the base angles and before the arms are
             * posed: hips up, knees apart, arms dropped. Cubic bones are degrees and read
             * x = -pitch, y = -yaw, z = +roll. */
            if (target.isRiding())
            {
                if (rightArm != null) rightArm.current.rotate.x += -MathUtils.toDeg(RIDING_ARM_PITCH);
                if (leftArm != null) leftArm.current.rotate.x += -MathUtils.toDeg(RIDING_ARM_PITCH);

                if (rightLeg != null)
                {
                    rightLeg.current.rotate.x = -MathUtils.toDeg(RIDING_LEG_PITCH);
                    rightLeg.current.rotate.y = -MathUtils.toDeg(RIDING_LEG_YAW);
                    rightLeg.current.rotate.z = MathUtils.toDeg(RIDING_LEG_ROLL);
                }

                if (leftLeg != null)
                {
                    leftLeg.current.rotate.x = -MathUtils.toDeg(RIDING_LEG_PITCH);
                    leftLeg.current.rotate.y = MathUtils.toDeg(RIDING_LEG_YAW);
                    leftLeg.current.rotate.z = -MathUtils.toDeg(RIDING_LEG_ROLL);
                }
            }

            /* Vanilla poses the arms right here, after the base angles and before
             * the swing: an item lowers the arm, a drawn bow / raised shield /
             * charged crossbow take over both. Cubic bones are degrees and read
             * x = -pitch, y = -yaw (the terms above are written that way). */
            if (leftArm != null && rightArm != null)
            {
                ModelGroup head = headGroup;
                ModelGroup rightGroup = rightArm;
                ModelGroup leftGroup = leftArm;

                VanillaArmPoses.apply(
                    cubicBone(rightGroup), cubicBone(leftGroup),
                    head == null ? MathUtils.toRad(pitch) : -MathUtils.toRad(head.current.rotate.x),
                    head == null ? MathUtils.toRad(yaw) : -MathUtils.toRad(head.current.rotate.y),
                    main, offhand,
                    ItemUsePose.get(target, true), ItemUsePose.get(target, false),
                    target.isSneaking(), handSwingProgress > 0F
                );
            }

            if (handSwingProgress > 0F && torso != null && leftArm != null && rightArm != null)
            {
                ModelGroup group;
                float swingFactor = handSwingProgress;

                torso.current.rotate.y = -MathUtils.toDeg(MathHelper.sin(MathHelper.sqrt(swingFactor) * MathUtils.PI * 2F) * 0.2F);

                leftArm.current.translate.z += (float) Math.sin(MathUtils.toRad(torso.current.rotate.y)) * 5F;
                leftArm.current.translate.x += (float) Math.cos(MathUtils.toRad(torso.current.rotate.y)) * 5F - 5F;
                rightArm.current.translate.z -= (float) Math.sin(MathUtils.toRad(torso.current.rotate.y)) * 5F;
                rightArm.current.translate.x -= (float) Math.cos(MathUtils.toRad(torso.current.rotate.y)) * 5F - 5F;

                group = rightArm;
                group.current.rotate.y += torso.current.rotate.y;
                group = leftArm;
                group.current.rotate.y += torso.current.rotate.y;
                group = leftArm;
                group.current.rotate.x += torso.current.rotate.y;

                swingFactor = 1F - handSwingProgress;
                swingFactor *= swingFactor;
                swingFactor *= swingFactor;
                swingFactor = 1F - swingFactor;

                float headPitch = 0F;
                float swing1 = MathHelper.sin(swingFactor * MathUtils.PI);
                float swign2 = MathHelper.sin(handSwingProgress * MathUtils.PI) * -(headPitch - 0.7F) * 0.75F;
                rightArm.current.rotate.x = group.current.rotate.x + MathUtils.toDeg(swing1 * 1.2F + swign2);
                rightArm.current.rotate.y += torso.current.rotate.y * 2F;
                rightArm.current.rotate.z += MathUtils.toDeg(MathHelper.sin(handSwingProgress * MathUtils.PI) * -0.4F);
            }

            /* Last, the way vanilla does it: the stroke overrides the walk the limbs were given
             * above, weighted by how flat the body has gone. */
            if (leaningPitch > 0F)
            {
                VanillaSwimPose.apply(
                    cubicBone(rightArm), cubicBone(leftArm), cubicBone(rightLeg), cubicBone(leftLeg),
                    leaningPitch, limbPhase, handSwingProgress, usingItem
                );
            }
        }
        /* For BOBJ models */
        else
        {
            BOBJBone bobjLeftArm = null;
            BOBJBone bobjRightArm = null;
            BOBJBone bobjLeftLeg = null;
            BOBJBone bobjRightLeg = null;
            BOBJBone bobjHead = null;
            BOBJBone bobjTorso = null;

            for (BOBJBone bone : model.getAllBOBJBones())
            {
                if (!anchorBone.isEmpty() && bone.name.equals(anchorBone))
                {
                    if (target.isUsingRiptide())
                    {
                        /* See the cubic riptide above; BOBJ channels are radians. */
                        bone.transform.rotationMode = Transform.RotationMode.QUATERNION;
                        bone.transform.quat.set(Matrices.toQuaternionZYXRadians(MathUtils.toRad(-90.0F - pitch), 0F, 0F)
                            .mul(Matrices.toQuaternionZYXRadians(0F, MathUtils.toRad(age * -75.0F), 0F)));
                    }

                    if (target.isFallFlying())
                    {
                        float roll = target.getRoll() + transition;
                        float riptide = MathHelper.clamp(roll * roll / 100F, 0F, 1F);

                        if (!target.isUsingRiptide())
                        {
                            bone.transform.rotate.x = MathUtils.toRad(riptide * (-90 - pitch));
                        }

                        Vec3d look = target.getRotationVec(transition);
                        Vec3d velocity = target.lerpVelocity(transition);
                        double vl = velocity.horizontalLengthSquared();
                        double ll = look.horizontalLengthSquared();

                        if (vl > 0 && ll > 0)
                        {
                            double m = (velocity.x * look.x + velocity.z * look.z) / Math.sqrt(vl * ll);
                            double n = velocity.x * look.z - velocity.z * look.x;

                            bone.transform.rotate.y = (float)(Math.signum(n) * Math.acos(m));
                        }
                    }
                    else if (leaningPitch > 0F)
                    {
                        float newPitch = target.isTouchingWater() ? -90F - pitch : -90F;

                        bone.transform.rotate.x = MathUtils.toRad(MathHelper.lerp(leaningPitch, 0F, newPitch));

                        if (target.getEntityPose() == EntityPose.SWIMMING)
                        {
                            bone.transform.translate.y -= MathUtils.toRad(0.5F * 16F);
                            bone.transform.translate.z += MathUtils.toRad(0.3F * 16F);
                        }
                    }
                }
                else if (!torsoBone.isEmpty() && bone.name.equals(torsoBone))
                {
                    bobjTorso = bone;
                }
                else if (!headBone.isEmpty() && bone.name.equals(headBone))
                {
                    bobjHead = bone;
                    /* BOBJ pose offsets are already radians; its reset transform is identity. */
                    float sneakX = target.isSneaking() ? bone.transform.rotate.x : 0F;
                    float sneakY = target.isSneaking() ? bone.transform.rotate.y : 0F;
                    if (target.isSneaking()) bone.transform.rotate.x = 0F;
                    bone.transform.rotate.y = MathUtils.toRad(-yaw);

                    if (isRolling)
                    {
                        bone.transform.rotate.x = -MathUtils.toRad(45);
                    }
                    else if (leaningPitch > 0F)
                    {
                        bone.transform.rotate.x = -MathUtils.toRad(this.lerpAngle(leaningPitch, bone.transform.rotate.x, isInSwimmingPose ? 45 : -pitch));
                    }
                    else
                    {
                        bone.transform.rotate.x = -MathUtils.toRad(-pitch);
                    }
                    bone.transform.rotate.x += sneakX;
                    bone.transform.rotate.y += sneakY;
                }
                else if (!rightArmBone.isEmpty() && bone.name.equals(rightArmBone))
                {
                    bone.transform.rotate.x += MathHelper.cos(limbPhase * 0.6662F) * 2.0F * limbSpeed * 0.5F / coefficient;
                    bone.transform.rotate.z -= 1F * (MathHelper.cos(-age * 0.09F) * 0.05F + 0.05F);
                    bone.transform.rotate.x += 1F * MathHelper.sin(-age * 0.067F) * 0.05F;

                    bobjRightArm = bone;
                }
                else if (!leftArmBone.isEmpty() && bone.name.equals(leftArmBone))
                {
                    bone.transform.rotate.x += MathHelper.cos(limbPhase * 0.6662F + 3.1415927F) * 2.0F * limbSpeed * 0.5F / coefficient;
                    bone.transform.rotate.z -= -1F * (MathHelper.cos(-age * 0.09F) * 0.05F + 0.05F);
                    bone.transform.rotate.x += -1F * MathHelper.sin(-age * 0.067F) * 0.05F;

                    bobjLeftArm = bone;
                }
                else if (!rightLegBone.isEmpty() && bone.name.equals(rightLegBone))
                {
                    bone.transform.rotate.x = MathHelper.cos(limbPhase * 0.6662F + 3.1415927F) * 1.4F * limbSpeed / coefficient;

                    bobjRightLeg = bone;
                }
                else if (!leftLegBone.isEmpty() && bone.name.equals(leftLegBone))
                {
                    bone.transform.rotate.x = MathHelper.cos(limbPhase * 0.6662F) * 1.4F * limbSpeed / coefficient;

                    bobjLeftLeg = bone;
                }
            }

            /* Same seat for BOBJ rigs: already radians, and their limbs read x = -pitch,
             * y = +yaw, z = -roll (the arm bob above writes them that way). */
            if (target.isRiding())
            {
                if (bobjRightArm != null) bobjRightArm.transform.rotate.x += -RIDING_ARM_PITCH;
                if (bobjLeftArm != null) bobjLeftArm.transform.rotate.x += -RIDING_ARM_PITCH;

                if (bobjRightLeg != null)
                {
                    bobjRightLeg.transform.rotate.x = -RIDING_LEG_PITCH;
                    bobjRightLeg.transform.rotate.y = RIDING_LEG_YAW;
                    bobjRightLeg.transform.rotate.z = -RIDING_LEG_ROLL;
                }

                if (bobjLeftLeg != null)
                {
                    bobjLeftLeg.transform.rotate.x = -RIDING_LEG_PITCH;
                    bobjLeftLeg.transform.rotate.y = -RIDING_LEG_YAW;
                    bobjLeftLeg.transform.rotate.z = RIDING_LEG_ROLL;
                }
            }

            /* Same stage for BOBJ rigs: radians, and their arms read x = -pitch,
             * y = +yaw (the swing block below writes them that way), while their
             * head reads x = +pitch, y = -yaw. */
            if (bobjLeftArm != null && bobjRightArm != null)
            {
                BOBJBone head = bobjHead;

                VanillaArmPoses.apply(
                    bobjBone(bobjRightArm), bobjBone(bobjLeftArm),
                    head == null ? MathUtils.toRad(pitch) : head.transform.rotate.x,
                    head == null ? MathUtils.toRad(yaw) : -head.transform.rotate.y,
                    main, offhand,
                    ItemUsePose.get(target, true), ItemUsePose.get(target, false),
                    target.isSneaking(), handSwingProgress > 0F
                );
            }

            if (handSwingProgress > 0F && bobjLeftArm != null && bobjRightArm != null)
            {
                BOBJBone group;
                float swingFactor = handSwingProgress;
                float rotate = -MathUtils.toDeg(MathHelper.sin(MathHelper.sqrt(swingFactor) * MathUtils.PI * 2F) * 0.2F);

                if (bobjTorso != null) bobjTorso.transform.rotate.y = -MathUtils.toRad(rotate);

                bobjLeftArm.transform.translate.z -= ((float) Math.sin(MathUtils.toRad(rotate)) * 5F) / 16F;
                bobjLeftArm.transform.translate.x -= ((float) Math.cos(MathUtils.toRad(rotate)) * 5F - 5F) / 16F;
                bobjRightArm.transform.translate.z += ((float) Math.sin(MathUtils.toRad(rotate)) * 5F) / 16F;
                bobjRightArm.transform.translate.x += ((float) Math.cos(MathUtils.toRad(rotate)) * 5F - 5F) / 16F;

                group = bobjRightArm;
                group.transform.rotate.y -= MathUtils.toRad(rotate);
                group = bobjLeftArm;
                group.transform.rotate.y -= MathUtils.toRad(rotate);
                group = bobjLeftArm;
                group.transform.rotate.x += MathUtils.toRad(rotate);

                swingFactor = 1F - handSwingProgress;
                swingFactor *= swingFactor;
                swingFactor *= swingFactor;
                swingFactor = 1F - swingFactor;

                float headPitch = 0F;
                float swing1 = MathHelper.sin(swingFactor * MathUtils.PI);
                float swign2 = MathHelper.sin(handSwingProgress * MathUtils.PI) * -(headPitch - 0.7F) * 0.75F;
                bobjRightArm.transform.rotate.x = MathUtils.toRad(group.transform.rotate.x + MathUtils.toDeg(swing1 * 1.2F + swign2));
                bobjRightArm.transform.rotate.y -= MathUtils.toRad(rotate * 2F);
                bobjRightArm.transform.rotate.z -= MathHelper.sin(handSwingProgress * MathUtils.PI) * -0.4F;
            }

            if (leaningPitch > 0F)
            {
                VanillaSwimPose.apply(
                    bobjBone(bobjRightArm), bobjBone(bobjLeftArm), bobjBone(bobjRightLeg), bobjBone(bobjLeftLeg),
                    leaningPitch, limbPhase, handSwingProgress, usingItem
                );
            }
        }

        if (this.basePost != null)
        {
            this.basePost.postApply(target, armature.getModel(), transition);
        }
    }

    /**
     * A cubic bone spoken in vanilla: degrees flipped into radians, x = -pitch, y = -yaw,
     * z = +roll (the arm bob above writes the roll that way).
     */
    private static VanillaBone cubicBone(ModelGroup group)
    {
        if (group == null)
        {
            return null;
        }

        return new VanillaBone()
        {
            @Override
            public float pitch()
            {
                return -MathUtils.toRad(group.current.rotate.x);
            }

            @Override
            public void pitch(float pitch)
            {
                group.current.rotate.x = -MathUtils.toDeg(pitch);
            }

            @Override
            public float yaw()
            {
                return -MathUtils.toRad(group.current.rotate.y);
            }

            @Override
            public void yaw(float yaw)
            {
                group.current.rotate.y = -MathUtils.toDeg(yaw);
            }

            @Override
            public float roll()
            {
                return MathUtils.toRad(group.current.rotate.z);
            }

            @Override
            public void roll(float roll)
            {
                group.current.rotate.z = MathUtils.toDeg(roll);
            }
        };
    }

    /**
     * A BOBJ bone spoken in vanilla: already radians, x = -pitch, y = +yaw, z = -roll.
     */
    private static VanillaBone bobjBone(BOBJBone bone)
    {
        if (bone == null)
        {
            return null;
        }

        return new VanillaBone()
        {
            @Override
            public float pitch()
            {
                return -bone.transform.rotate.x;
            }

            @Override
            public void pitch(float pitch)
            {
                bone.transform.rotate.x = -pitch;
            }

            @Override
            public float yaw()
            {
                return bone.transform.rotate.y;
            }

            @Override
            public void yaw(float yaw)
            {
                bone.transform.rotate.y = yaw;
            }

            @Override
            public float roll()
            {
                return -bone.transform.rotate.z;
            }

            @Override
            public void roll(float roll)
            {
                bone.transform.rotate.z = -roll;
            }
        };
    }

    @Override
    public void playAnimation(String name)
    {}

    protected float lerpAngle(float a, float b, float magnitude)
    {
        float factor = (magnitude - b) % (360);

        if (factor < -180) factor += 360;
        if (factor >= 180) factor -= 360;

        return b + a * factor;
    }
}
