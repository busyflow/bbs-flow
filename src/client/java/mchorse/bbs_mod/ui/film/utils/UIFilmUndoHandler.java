package mchorse.bbs_mod.ui.film.utils;

import mchorse.bbs_mod.network.ClientNetwork;
import mchorse.bbs_mod.settings.values.base.BaseValue;
import mchorse.bbs_mod.settings.values.core.ValueGroup;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.ui.forms.editors.UIFormUndoHandler;
import mchorse.bbs_mod.utils.Timer;
import mchorse.bbs_mod.utils.keyframes.Keyframe;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public class UIFilmUndoHandler extends UIFormUndoHandler
{
    private Timer actionsTimer = new Timer(100);
    private Set<BaseValue> syncData = new HashSet<>();

    public UIFilmUndoHandler(UIFilmPanel panel)
    {
        super(panel);
    }

    private static boolean hasAncestorId(BaseValue value, String id)
    {
        for (BaseValue parent = value.getParent(); parent != null; parent = parent.getParent())
        {
            if (id.equals(parent.getId()))
            {
                return true;
            }
        }

        return false;
    }

    @Override
    public void handlePreValues(BaseValue baseValue, int flag)
    {
        /* time_spent_active is a passive counter updated every second; it should not
         * pollute undo history with dozens of entries per minute */
        String id = baseValue.getId();

        if ("time_spent_active".equals(id))
        {
            return;
        }

        /* Opening and closing a category of the replay list is a way of looking at the film, not a
         * change to it; it is saved with the film all the same, but Ctrl+Z has nothing to say to it. */
        if ("expanded".equals(id) && hasAncestorId(baseValue, "replay_categories"))
        {
            return;
        }

        /* A take writes keyframes on every tick, and FilmRecordingController puts the whole take
         * into the history as one edit when it stops. Letting the ticks in as well left a second
         * entry under that one, so undoing a take took two Ctrl+Z. */
        if (((UIFilmPanel) this.uiElement).getController().isRecording())
        {
            return;
        }

        super.handlePreValues(baseValue, flag);
    }

    private void queueSync(BaseValue value)
    {
        if (value == null)
        {
            return;
        }

        if (value.isSynced())
        {
            /* Variant A: promote individual keyframes to their parent KeyframeChannel so the
             * server receives the complete channel instead of an indexed keyframe path that
             * could miss and trigger a full-film resync freeze. */
            if (value instanceof Keyframe<?> && value.getParent() instanceof KeyframeChannel<?> channel && channel.isSynced())
            {
                value = channel;
            }

            this.syncData.add(value);
            this.actionsTimer.mark();
        }
        else if (value instanceof ValueGroup group)
        {
            this.addSyncedParts(group);
        }
    }

    @Override
    protected void handleValue(BaseValue value)
    {
        super.handleValue(value);
        this.queueSync(value);
    }

    @Override
    protected void onUndosApplied(List<BaseValue> applied)
    {
        for (int i = 0, c = applied.size(); i < c; i++)
        {
            this.queueSync(applied.get(i));
        }
    }

    private void addSyncedParts(ValueGroup group)
    {
        for (BaseValue child : group.getAll())
        {
            if (child.isSynced())
            {
                this.syncData.add(child);
                this.actionsTimer.mark();
            }
            else if (child instanceof ValueGroup childGroup)
            {
                this.addSyncedParts(childGroup);
            }
        }
    }

    private static void reduceSyncRedundancy(Set<BaseValue> values)
    {
        if (values.size() <= 1)
        {
            return;
        }

        Iterator<BaseValue> it = values.iterator();

        while (it.hasNext())
        {
            for (BaseValue parent = it.next().getParent(); parent != null; parent = parent.getParent())
            {
                if (values.contains(parent))
                {
                    it.remove();
                    break;
                }
            }
        }
    }

    @Override
    protected void handleTimers()
    {
        super.handleTimers();

        if (this.actionsTimer.checkReset() && !this.syncData.isEmpty())
        {
            reduceSyncRedundancy(this.syncData);

            String filmId = ((UIFilmPanel) this.uiElement).getData().getId();

            for (BaseValue data : this.syncData)
            {
                ClientNetwork.sendSyncData(filmId, data);
            }

            this.syncData.clear();
        }
    }

}