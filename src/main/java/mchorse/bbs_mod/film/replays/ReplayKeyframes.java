package mchorse.bbs_mod.film.replays;

import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.forms.entities.EntityState;
import mchorse.bbs_mod.forms.entities.IEntity;
import mchorse.bbs_mod.forms.entities.ReplayEntity;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.utils.Anchor;
import mchorse.bbs_mod.settings.values.base.BaseValue;
import mchorse.bbs_mod.settings.values.core.ValueGroup;
import mchorse.bbs_mod.utils.MathUtils;
import mchorse.bbs_mod.utils.interps.IInterp;
import mchorse.bbs_mod.utils.interps.Interpolations;
import mchorse.bbs_mod.utils.keyframes.Keyframe;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;
import mchorse.bbs_mod.utils.keyframes.KeyframeSegment;
import mchorse.bbs_mod.utils.keyframes.factories.KeyframeFactories;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import org.joml.Vector2d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class ReplayKeyframes extends ValueGroup
{
    public static final String GROUP_POSITION = "position";
    public static final String GROUP_ROTATION = "rotation";
    public static final String GROUP_HEAD = "head";
    public static final String GROUP_LEFT_STICK = "lstick";
    public static final String GROUP_RIGHT_STICK = "rstick";
    public static final String GROUP_TRIGGERS = "triggers";
    public static final String GROUP_EXTRA1 = "extra1";
    public static final String GROUP_EXTRA2 = "extra2";

    /**
     * Vanilla's per-tick gravity step (0.08 damped by 0.98). A grounded entity in
     * vanilla spends every tick trying to fall by this much and colliding with the
     * floor, which is what makes {@link net.minecraft.entity.Entity#move} flag it as
     * on the ground. Keyframe playback teleports instead of walking, so the vertical
     * delta is zero and vanilla concludes the entity is sliding through the air -
     * killing step sounds, step game events and landing effects. Applying a frame
     * with a grounded flag subtracts this from the movement delta as a probe; the
     * exact frame position is snapped back right after, so it costs nothing
     * positionally and doesn't inflate the step cadence (move zeroes the vertical
     * component before accumulating the stride distance, unless the block is
     * climbable).
     */
    public static final double GRAVITY_PROBE = 0.0784D;

    /**
     * Hotbar cells the replay records, all of them in each key of {@link #hotbar}. The item in
     * the entity's main hand isn't stored anywhere: it's the cell {@link #selectedSlot} points
     * at, which is what keeps a hotbar cell from having two owners.
     */
    public static final int HOTBAR_SIZE = 9;
    private static final EntityState[] ENTITY_STATES = EntityState.values();
    private final Vector2d tempPrev = new Vector2d();

    public static final List<String> CURATED_CHANNELS = buildCuratedChannels();

    /**
     * The states sit together in one run rather than scattered through the list, so the timeline
     * groups them the way {@link EntityState} does - and so adding a state doesn't mean
     * remembering to name it here as well.
     */
    private static List<String> buildCuratedChannels()
    {
        List<String> channels = new ArrayList<>(Arrays.asList("x", "y", "z", "pitch", "yaw", "headYaw", "bodyYaw", "anchor"));

        for (EntityState state : EntityState.values())
        {
            channels.add(state.id);
        }

        channels.addAll(Arrays.asList("hotbar", "item_off_hand", "item_head", "item_chest", "item_legs", "item_feet", "selected_slot", "stick_lx", "stick_ly", "stick_rx", "stick_ry", "trigger_l", "trigger_r", "extra1_x", "extra1_y", "extra2_x", "extra2_y", "damage", "vX", "vY", "vZ"));

        return channels;
    }

    public final KeyframeChannel<Double> x = new KeyframeChannel<>("x", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Anchor> anchor = new KeyframeChannel<>("anchor", KeyframeFactories.ANCHOR);
    public final KeyframeChannel<Double> y = new KeyframeChannel<>("y", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> z = new KeyframeChannel<>("z", KeyframeFactories.DOUBLE);

    public final KeyframeChannel<Double> vX = new KeyframeChannel<>("vX", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> vY = new KeyframeChannel<>("vY", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> vZ = new KeyframeChannel<>("vZ", KeyframeFactories.DOUBLE);

    public final KeyframeChannel<Double> yaw = new KeyframeChannel<>("yaw", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> pitch = new KeyframeChannel<>("pitch", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> headYaw = new KeyframeChannel<>("headYaw", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> bodyYaw = new KeyframeChannel<>("bodyYaw", KeyframeFactories.DOUBLE);

    /**
     * One channel per {@link EntityState}, keyed by the state and named after it. The fields
     * below are the same channels under the names the rest of the mod already asks for.
     */
    public final Map<EntityState, KeyframeChannel<Double>> states = new EnumMap<>(EntityState.class);

    public final KeyframeChannel<Double> sneaking = this.state(EntityState.SNEAKING);
    public final KeyframeChannel<Double> sprinting = this.state(EntityState.SPRINTING);
    public final KeyframeChannel<Double> grounded = this.state(EntityState.GROUNDED);
    public final KeyframeChannel<Double> fall = new KeyframeChannel<>("fall", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> damage = new KeyframeChannel<>("damage", KeyframeFactories.DOUBLE);

    /**
     * Two states vanilla counts up a tick at a time rather than switching: how far the body has
     * leant into a swim, and how long a glide or a riptide has been going (which ramps the
     * elytra's dive). A timeline is random access - scrub into the middle of a swim and there
     * were no ticks to count - so they are written down like everything else instead of derived.
     */
    public final KeyframeChannel<Double> leaning = new KeyframeChannel<>("leaning", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> roll = new KeyframeChannel<>("roll", KeyframeFactories.DOUBLE);

    public final KeyframeChannel<Double> stickLeftX = new KeyframeChannel<>("stick_lx", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> stickLeftY = new KeyframeChannel<>("stick_ly", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> stickRightX = new KeyframeChannel<>("stick_rx", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> stickRightY = new KeyframeChannel<>("stick_ry", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> triggerLeft = new KeyframeChannel<>("trigger_l", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> triggerRight = new KeyframeChannel<>("trigger_r", KeyframeFactories.DOUBLE);

    /* Miscellaneous animatable keyframe channels */
    public final KeyframeChannel<Double> extra1X = new KeyframeChannel<>("extra1_x", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> extra1Y = new KeyframeChannel<>("extra1_y", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> extra2X = new KeyframeChannel<>("extra2_x", KeyframeFactories.DOUBLE);
    public final KeyframeChannel<Double> extra2Y = new KeyframeChannel<>("extra2_y", KeyframeFactories.DOUBLE);

    public final KeyframeChannel<Hotbar> hotbar = new KeyframeChannel<>("hotbar", KeyframeFactories.HOTBAR);

    public final KeyframeChannel<ItemStack> offHand = new KeyframeChannel<>("item_off_hand", KeyframeFactories.ITEM_STACK);
    public final KeyframeChannel<ItemStack> armorHead = new KeyframeChannel<>("item_head", KeyframeFactories.ITEM_STACK);
    public final KeyframeChannel<ItemStack> armorChest = new KeyframeChannel<>("item_chest", KeyframeFactories.ITEM_STACK);
    public final KeyframeChannel<ItemStack> armorLegs = new KeyframeChannel<>("item_legs", KeyframeFactories.ITEM_STACK);
    public final KeyframeChannel<ItemStack> armorFeet = new KeyframeChannel<>("item_feet", KeyframeFactories.ITEM_STACK);
    public final KeyframeChannel<Integer> selectedSlot = new KeyframeChannel<>("selected_slot", KeyframeFactories.INTEGER);

    public ReplayKeyframes(String id)
    {
        super(id);

        this.add(this.x);
        this.add(this.anchor);
        this.add(this.y);
        this.add(this.z);
        this.add(this.vX);
        this.add(this.vY);
        this.add(this.vZ);
        this.add(this.yaw);
        this.add(this.pitch);
        this.add(this.headYaw);
        this.add(this.bodyYaw);

        for (EntityState state : EntityState.values())
        {
            this.add(this.state(state));
        }

        this.add(this.fall);
        this.add(this.damage);
        this.add(this.leaning);
        this.add(this.roll);
        this.add(this.stickLeftX);
        this.add(this.stickLeftY);
        this.add(this.stickRightX);
        this.add(this.stickRightY);
        this.add(this.triggerLeft);
        this.add(this.triggerRight);
        this.add(this.extra1X);
        this.add(this.extra1Y);
        this.add(this.extra2X);
        this.add(this.extra2Y);

        this.add(this.hotbar);
        this.add(this.offHand);
        this.add(this.armorHead);
        this.add(this.armorChest);
        this.add(this.armorLegs);
        this.add(this.armorFeet);
        this.add(this.selectedSlot);
    }

    /** The channel a state is recorded into, created on first ask. */
    public KeyframeChannel<Double> state(EntityState state)
    {
        return this.states.computeIfAbsent(state, (s) -> new KeyframeChannel<>(s.id, KeyframeFactories.DOUBLE));
    }

    public List<KeyframeChannel<?>> getChannels()
    {
        ArrayList<KeyframeChannel<?>> channels = new ArrayList<>();

        for (BaseValue baseValue : this.getAll())
        {
            if (baseValue instanceof KeyframeChannel<?> channel)
            {
                channels.add(channel);
            }
        }

        return channels;
    }

    /** Equipment the replay dresses an entity in, beside the hotbar. */
    public static final EquipmentSlot[] DRESS_SLOTS = {EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public KeyframeChannel<ItemStack> getEquipmentChannel(EquipmentSlot slot)
    {
        switch (slot)
        {
            case OFFHAND: return this.offHand;
            case HEAD: return this.armorHead;
            case CHEST: return this.armorChest;
            case LEGS: return this.armorLegs;
            case FEET: return this.armorFeet;
        }

        return null;
    }

    /**
     * Dress the entity for given tick: nine hotbar cells, the armour and the off hand.
     *
     * A channel with no keys says nothing, so its cells are left alone rather than emptied:
     * whatever the world puts there during playback - an item picked up off the ground, say -
     * stays visible.
     *
     * The main hand is only handed over to those who keep it in a slot of its own - an actor,
     * a mob, a preview stub. Where it's a view of the hotbar it has already been laid out, and
     * writing it again would put the frame's item into whatever cell is selected at that
     * instant - which, mid-switch, is still the previous one.
     */
    public void syncFormArmorKeyframes(Form form)
    {
        if (form == null)
        {
            return;
        }

        for (EquipmentSlot slot : Form.ARMOR_SLOTS)
        {
            ItemStack armor = form.getConfiguredArmor(slot);

            if (!armor.isEmpty())
            {
                KeyframeChannel<ItemStack> channel = this.getEquipmentChannel(slot);

                if (channel != null)
                {
                    if (channel.isEmpty())
                    {
                        channel.insert(0F, armor.copy());
                    }
                    else if (channel.getKeyframes().size() == 1 && channel.get(0).getValue().isEmpty())
                    {
                        channel.get(0).setValue(armor.copy());
                    }
                }
            }
        }
    }

    public void applyFormArmorKeyframes(Form form)
    {
        if (form == null)
        {
            return;
        }

        for (EquipmentSlot slot : Form.ARMOR_SLOTS)
        {
            ItemStack armor = form.getConfiguredArmor(slot);
            KeyframeChannel<ItemStack> channel = this.getEquipmentChannel(slot);

            if (channel == null)
            {
                continue;
            }

            if (!armor.isEmpty())
            {
                if (channel.isEmpty())
                {
                    channel.insert(0F, armor.copy());
                }
                else if (channel.getKeyframes().size() == 1)
                {
                    Keyframe<ItemStack> kf = channel.get(0);

                    kf.setTick(0F);
                    kf.setValue(armor.copy());
                }
            }
            else if (channel.getKeyframes().size() == 1 && channel.get(0).getTick() == 0F)
            {
                channel.remove(0);
            }
        }
    }

    public void applyEquipment(float tick, IEntity entity)
    {
        if (entity != null && entity.getForm() != null)
        {
            this.syncFormArmorKeyframes(entity.getForm());
        }

        if (this.drivesHotbar())
        {
            Hotbar hotbar = this.getHotbar(tick);

            for (int i = 0; i < HOTBAR_SIZE; i++)
            {
                entity.setHotbarStack(i, hotbar.get(i));
            }
        }

        if (!entity.isMainHandInHotbar())
        {
            entity.setEquipmentStack(EquipmentSlot.MAINHAND, this.getMainHandStack(tick));
        }

        for (EquipmentSlot slot : DRESS_SLOTS)
        {
            KeyframeChannel<ItemStack> channel = this.getEquipmentChannel(slot);

            if (channel.hasEnabledKeyframes())
            {
                entity.setEquipmentStack(slot, channel.interpolate(tick, ItemStack.EMPTY));
            }
            else if (slot != EquipmentSlot.OFFHAND && entity != null && entity.getForm() != null)
            {
                ItemStack fallback = entity.getForm().getConfiguredArmor(slot);

                if (!fallback.isEmpty())
                {
                    entity.setEquipmentStack(slot, fallback.copy());
                }
            }
        }
    }

    /** Whether the replay has anything to say about the hotbar. */
    public boolean drivesHotbar()
    {
        return this.hotbar.hasEnabledKeyframes();
    }

    /** The hotbar at given tick, a copy of its own; empty where the replay has no keys. */
    public Hotbar getHotbar(float tick)
    {
        return this.hotbar.interpolate(tick, new Hotbar());
    }

    /**
     * The frame's dress packed for the wire: nine hotbar cells, then {@link #DRESS_SLOTS}.
     * Used to hand a film's outfit to a player who isn't playing the film.
     */
    public ListType packEquipment(float tick)
    {
        ListType list = new ListType();
        Hotbar hotbar = this.getHotbar(tick);

        for (int i = 0; i < HOTBAR_SIZE; i++)
        {
            list.add(KeyframeFactories.ITEM_STACK.toData(hotbar.get(i)));
        }

        for (EquipmentSlot slot : DRESS_SLOTS)
        {
            list.add(KeyframeFactories.ITEM_STACK.toData(this.getEquipmentChannel(slot).interpolate(tick, ItemStack.EMPTY)));
        }

        return list;
    }

    public static void applyPackedEquipment(IEntity entity, ListType list)
    {
        for (int i = 0; i < HOTBAR_SIZE && i < list.size(); i++)
        {
            entity.setHotbarStack(i, KeyframeFactories.ITEM_STACK.fromData(list.get(i)));
        }

        for (int i = 0; i < DRESS_SLOTS.length; i++)
        {
            int index = HOTBAR_SIZE + i;

            if (index < list.size())
            {
                entity.setEquipmentStack(DRESS_SLOTS[i], KeyframeFactories.ITEM_STACK.fromData(list.get(index)));
            }
        }
    }

    /**
     * Hotbar slot the entity holds at given tick, clamped into the hotbar - the channel is
     * free-form once a user edits it.
     */
    public int getSelectedSlot(float tick)
    {
        return MathUtils.clamp(this.selectedSlot.interpolate(tick), 0, HOTBAR_SIZE - 1);
    }

    /**
     * What's in the main hand at given tick. Derived, not stored: the hand is whichever hotbar
     * slot is selected.
     */
    public ItemStack getMainHandStack(float tick)
    {
        return this.getHotbar(tick).get(this.getSelectedSlot(tick));
    }

    /**
     * Recording writes an item key every tick, but a hotbar barely ever changes - so nearly
     * all of those keys repeat the one before them, and item interpolation is stepped, which
     * makes them free to drop. Called once a recording is done, this leaves one key per actual
     * change and nothing else.
     */
    public void compressItemChannels()
    {
        this.hotbar.dropRepeats();

        for (EquipmentSlot slot : DRESS_SLOTS)
        {
            this.getEquipmentChannel(slot).dropRepeats();
        }
    }

    public void shift(float tick)
    {
        for (KeyframeChannel<?> channel : this.getChannels())
        {
            for (Keyframe<?> keyframe : channel.getKeyframes())
            {
                keyframe.setTick(keyframe.getTick() + tick);
            }
        }
    }

    public void copyOver(ReplayKeyframes keyframes, int tick)
    {
        for (KeyframeChannel<?> channel : this.getChannels())
        {
            BaseValue keyframe = keyframes.get(channel.getId());

            if (keyframe instanceof KeyframeChannel<?> keyframeChannel)
            {
                channel.copyOver(keyframeChannel, tick);
            }
        }
    }

    public void record(int tick, IEntity entity, List<String> groups)
    {
        this.record(tick, entity, groups, 0F);
    }

    public void record(int tick, IEntity entity, List<String> groups, float yawOffset)
    {
        boolean empty = groups == null || groups.isEmpty();
        boolean position = empty || groups.contains(GROUP_POSITION);
        boolean rotation = empty || groups.contains(GROUP_ROTATION);
        boolean head = !empty && groups.contains(GROUP_HEAD);
        boolean leftStick = empty || groups.contains(GROUP_LEFT_STICK);
        boolean rightStick = empty || groups.contains(GROUP_RIGHT_STICK);
        boolean triggers = empty || groups.contains(GROUP_TRIGGERS);
        boolean extra1 = empty || groups.contains(GROUP_EXTRA1);
        boolean extra2 = empty || groups.contains(GROUP_EXTRA2);

        /* Position and rotation */
        if (position)
        {
            this.x.insert(tick, entity.getX());
            this.y.insert(tick, entity.getY());
            this.z.insert(tick, entity.getZ());

            this.vX.insert(tick, entity.getVelocity().x);
            this.vY.insert(tick, entity.getVelocity().y);
            this.vZ.insert(tick, entity.getVelocity().z);

            this.fall.insert(tick, (double) entity.getFallDistance());
        }

        for (EntityState state : EntityState.values())
        {
            this.state(state).insert(tick, state.get(entity) ? 1D : 0D);
        }

        this.damage.insert(tick, (double) entity.getHurtTimer());
        this.leaning.insert(tick, (double) entity.getLeaningPitch(1F));
        this.roll.insert(tick, (double) entity.getRoll());

        if (rotation || head)
        {
            this.yaw.insert(tick, (double) (entity.getYaw() + yawOffset));
            this.pitch.insert(tick, (double) entity.getPitch());
            this.headYaw.insert(tick, (double) (entity.getHeadYaw() + yawOffset));
            if (!head || rotation)
            {
                this.bodyYaw.insert(tick, (double) (entity.getBodyYaw() + yawOffset));
            }
        }

        float[] sticks = entity.getExtraVariables();

        if (leftStick)
        {
            this.stickLeftX.insert(tick, (double) sticks[0]);
            this.stickLeftY.insert(tick, (double) sticks[1]);
        }

        if (rightStick)
        {
            this.stickRightX.insert(tick, (double) sticks[2]);
            this.stickRightY.insert(tick, (double) sticks[3]);
        }

        if (triggers)
        {
            this.triggerLeft.insert(tick, (double) sticks[4]);
            this.triggerRight.insert(tick, (double) sticks[5]);
        }

        if (extra1)
        {
            this.extra1X.insert(tick, (double) sticks[6]);
            this.extra1Y.insert(tick, (double) sticks[7]);
        }

        if (extra2)
        {
            this.extra2X.insert(tick, (double) sticks[8]);
            this.extra2Y.insert(tick, (double) sticks[9]);
        }

        if (empty)
        {
            this.hotbar.insert(tick, Hotbar.of(entity::getHotbarStack));
            this.offHand.insert(tick, entity.getEquipmentStack(EquipmentSlot.OFFHAND).copy());
            this.selectedSlot.insert(tick, entity.getSelectedSlot());
        }
    }

    public void apply(int tick, IEntity entity)
    {
        this.apply(tick, entity, null);
    }

    public void apply(float tick, IEntity entity)
    {
        this.apply(tick, entity, null);
    }

    /**
     * Apply a frame at given tick on the given entity.
     */
    public void apply(int tick, IEntity entity, List<String> groups)
    {
        this.apply((float) tick, entity, groups);
    }

    public void apply(float tick, IEntity entity, List<String> groups)
    {
        if (entity instanceof ReplayEntity actor)
        {
            Replay source = this.getParent() instanceof Replay replay ? replay : actor.replay;
            actor.replay.anchor.setRuntimeValue(source.evaluateAnchor(tick));
        }
        else if (this.getParent() instanceof Replay replay)
        {
            replay.anchor.setRuntimeValue(replay.evaluateAnchor(tick));
        }
        boolean empty = groups == null || groups.isEmpty();
        boolean position = empty || !groups.contains(GROUP_POSITION);
        boolean head = !empty && groups.contains(GROUP_HEAD);
        boolean rotation = empty || (!groups.contains(GROUP_ROTATION) && !head);
        boolean leftStick = empty || !groups.contains(GROUP_LEFT_STICK);
        boolean rightStick = empty || !groups.contains(GROUP_RIGHT_STICK);
        boolean triggers = empty || !groups.contains(GROUP_TRIGGERS);
        boolean extra1 = empty || !groups.contains(GROUP_EXTRA1);
        boolean extra2 = empty || !groups.contains(GROUP_EXTRA2);

        if (position)
        {
            entity.setVelocity(
                (float) interpolateDouble(this.vX, tick),
                (float) interpolateDouble(this.vY, tick),
                (float) interpolateDouble(this.vZ, tick)
            );
            entity.setFallDistance((float) interpolateDouble(this.fall, tick));

            double cx, px, cy, py, cz, pz;

            if (this.x.isEmpty())
            {
                cx = 0D;
                px = 0D;
            }
            else
            {
                this.getPrevInto(this.x.findSegment(tick), interpolateDouble(this.x, tick - 1), tick, this.tempPrev);
                cx = this.tempPrev.x;
                px = this.tempPrev.y;
            }

            if (this.y.isEmpty())
            {
                cy = 0D;
                py = 0D;
            }
            else
            {
                this.getPrevInto(this.y.findSegment(tick), interpolateDouble(this.y, tick - 1), tick, this.tempPrev);
                cy = this.tempPrev.x;
                py = this.tempPrev.y;
            }

            if (this.z.isEmpty())
            {
                cz = 0D;
                pz = 0D;
            }
            else
            {
                this.getPrevInto(this.z.findSegment(tick), interpolateDouble(this.z, tick - 1), tick, this.tempPrev);
                cz = this.tempPrev.x;
                pz = this.tempPrev.y;
            }

            entity.setPosition(cx, cy, cz);
            entity.setPrevX(px);
            entity.setPrevY(py);
            entity.setPrevZ(pz);
        }

        if (rotation)
        {
            float cyaw, pyaw, cpitch, ppitch, chead, phead, cbody, pbody;

            if (this.yaw.isEmpty()) { cyaw = 0F; pyaw = 0F; }
            else
            {
                this.getPrevInto(this.yaw.findSegment(tick), interpolateDouble(this.yaw, tick - 1), tick, this.tempPrev);
                cyaw = (float) this.tempPrev.x;
                pyaw = (float) this.tempPrev.y;
            }

            if (this.pitch.isEmpty()) { cpitch = 0F; ppitch = 0F; }
            else
            {
                this.getPrevInto(this.pitch.findSegment(tick), interpolateDouble(this.pitch, tick - 1), tick, this.tempPrev);
                cpitch = (float) this.tempPrev.x;
                ppitch = (float) this.tempPrev.y;
            }

            if (this.headYaw.isEmpty()) { chead = 0F; phead = 0F; }
            else
            {
                this.getPrevInto(this.headYaw.findSegment(tick), interpolateDouble(this.headYaw, tick - 1), tick, this.tempPrev);
                chead = (float) this.tempPrev.x;
                phead = (float) this.tempPrev.y;
            }

            if (this.bodyYaw.isEmpty()) { cbody = 0F; pbody = 0F; }
            else
            {
                this.getPrevInto(this.bodyYaw.findSegment(tick), interpolateDouble(this.bodyYaw, tick - 1), tick, this.tempPrev);
                cbody = (float) this.tempPrev.x;
                pbody = (float) this.tempPrev.y;
            }

            entity.setYaw(cyaw);
            entity.setPitch(cpitch);
            entity.setHeadYaw(chead);
            entity.setBodyYaw(cbody);

            entity.setPrevYaw(pyaw);
            entity.setPrevPitch(ppitch);
            entity.setPrevHeadYaw(phead);
            entity.setPrevBodyYaw(pbody);
        }
        else if (head)
        {
            if (this.bodyYaw.isEmpty())
            {
                entity.setBodyYaw(0F);
                entity.setPrevBodyYaw(0F);
            }
            else
            {
                this.getPrevInto(this.bodyYaw.findSegment(tick), interpolateDouble(this.bodyYaw, tick - 1), tick, this.tempPrev);
                entity.setBodyYaw((float) this.tempPrev.x);
                entity.setPrevBodyYaw((float) this.tempPrev.y);
            }
        }

        /* Motion and fall distance */
        for (int i = 0; i < ENTITY_STATES.length; i++)
        {
            EntityState state = ENTITY_STATES[i];
            KeyframeChannel<Double> stateChannel = this.states.get(state);

            state.set(entity, stateChannel != null && !stateChannel.isEmpty() && EntityState.isOn(stateChannel.interpolate(tick)));
        }

        entity.setHurtTimer((int) interpolateDouble(this.damage, tick));
        entity.setLeaningPitch((float) interpolateDouble(this.leaning, tick));
        entity.setRoll((int) interpolateDouble(this.roll, tick));

        float[] sticks = entity.getExtraVariables();

        if (leftStick)
        {
            sticks[0] = (float) interpolateDouble(this.stickLeftX, tick);
            sticks[1] = (float) interpolateDouble(this.stickLeftY, tick);
        }

        if (rightStick)
        {
            sticks[2] = (float) interpolateDouble(this.stickRightX, tick);
            sticks[3] = (float) interpolateDouble(this.stickRightY, tick);
        }

        if (triggers)
        {
            sticks[4] = (float) interpolateDouble(this.triggerLeft, tick);
            sticks[5] = (float) interpolateDouble(this.triggerRight, tick);
        }

        if (extra1)
        {
            sticks[6] = (float) interpolateDouble(this.extra1X, tick);
            sticks[7] = (float) interpolateDouble(this.extra1Y, tick);
        }

        if (extra2)
        {
            sticks[8] = (float) interpolateDouble(this.extra2X, tick);
            sticks[9] = (float) interpolateDouble(this.extra2Y, tick);
        }

        this.applyEquipment(tick, entity);
    }

    private static double interpolateDouble(KeyframeChannel<Double> channel, float tick)
    {
        return channel.isEmpty() ? 0D : channel.interpolate(tick);
    }

    /**
     * Force teleportation for the previous keyframe being constant
     */
    private void getPrevInto(KeyframeSegment<Double> frame, double prev, float tick, Vector2d out)
    {
        if (frame == null)
        {
            out.set(prev, prev);
            return;
        }

        IInterp interp = frame.a.getInterpolation().getInterp();
        Double interpolated = frame.createInterpolated();

        if (interp == Interpolations.CONST || interp == Interpolations.STEP)
        {
            if (interpolated != null)
            {
                prev = interpolated;
            }

            out.set(prev, prev);
            return;
        }

        if (frame.preA != frame.a && frame.a.getTick() == tick - frame.timeOffset && (frame.preA.getInterpolation().getInterp() == Interpolations.CONST || frame.preA.getInterpolation().getInterp() == Interpolations.STEP))
        {
            if (interpolated != null)
            {
                prev = interpolated;
            }

            out.set(prev, prev);
            return;
        }

        out.set(interpolated == null ? prev : interpolated, prev);
    }
}
