package mchorse.bbs_mod.utils;

import mchorse.bbs_mod.forms.entities.IEntity;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Soft-linked bridge between BBS Flow and the standalone Realistic Biomes 1.3 Fabric mod.
 * Safe when Realistic Biomes is not installed (all methods degrade to no-ops).
 */
public final class RealisticBiomesBridge
{
    private static boolean initialized;
    private static boolean available;

    private static MethodHandle isEnabledHandle;
    private static MethodHandle toggleEnabledHandle;
    private static MethodHandle openSettingsHandle;
    private static MethodHandle setClipGroundFogOpacityHandle;
    private static MethodHandle beginReplayLightsHandle;
    private static MethodHandle reportReplayHeldLightHandle;

    private RealisticBiomesBridge()
    {}

    private static void init()
    {
        if (initialized)
        {
            return;
        }

        initialized = true;

        if (!FabricLoader.getInstance().isModLoaded("realistic_biomes"))
        {
            return;
        }

        try
        {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> clientCls = Class.forName("com.busyflow.rb.RealisticBiomesClient");
            isEnabledHandle = lookup.findStatic(clientCls, "isEnabled", MethodType.methodType(boolean.class));
            try
            {
                toggleEnabledHandle = lookup.findStatic(clientCls, "toggleEnabled", MethodType.methodType(boolean.class))
                    .asType(MethodType.methodType(void.class));
            }
            catch (NoSuchMethodException e)
            {
                toggleEnabledHandle = lookup.findStatic(clientCls, "toggleEnabled", MethodType.methodType(void.class));
            }

            try
            {
                openSettingsHandle = lookup.findStatic(clientCls, "openSettingsScreen", MethodType.methodType(void.class));
            }
            catch (NoSuchMethodException | IllegalAccessException ignored)
            {}

            try
            {
                setClipGroundFogOpacityHandle = lookup.findStatic(clientCls, "setClipGroundFogOpacity", MethodType.methodType(void.class, float.class));
            }
            catch (NoSuchMethodException | IllegalAccessException ignored)
            {}

            try
            {
                Class<?> lightCls = Class.forName("com.busyflow.rb.light.DynamicLightManager");
                beginReplayLightsHandle = lookup.findStatic(lightCls, "beginReplayLights", MethodType.methodType(void.class));
                reportReplayHeldLightHandle = lookup.findStatic(
                    lightCls,
                    "reportReplayHeldLight",
                    MethodType.methodType(void.class, double.class, double.class, double.class, ItemStack.class, ItemStack.class)
                );
            }
            catch (Throwable ignored)
            {}

            available = true;
        }
        catch (Throwable ignored)
        {
            available = false;
        }
    }

    public static boolean isLoaded()
    {
        init();
        return available;
    }

    public static boolean isEnabled()
    {
        init();
        if (!available || isEnabledHandle == null)
        {
            return false;
        }

        try
        {
            return (boolean) isEnabledHandle.invokeExact();
        }
        catch (Throwable ignored)
        {
            return false;
        }
    }

    public static void toggleEnabled()
    {
        init();
        if (!available || toggleEnabledHandle == null)
        {
            return;
        }

        try
        {
            toggleEnabledHandle.invokeExact();
        }
        catch (Throwable ignored)
        {}
    }

    public static void openSettings()
    {
        init();
        if (!available || openSettingsHandle == null)
        {
            return;
        }

        try
        {
            openSettingsHandle.invokeExact();
        }
        catch (Throwable ignored)
        {}
    }

    public static void setClipGroundFogOpacity(float opacity)
    {
        init();
        if (!available || setClipGroundFogOpacityHandle == null)
        {
            return;
        }

        try
        {
            setClipGroundFogOpacityHandle.invokeExact(opacity);
        }
        catch (Throwable ignored)
        {}
    }

    public static void beginReplayLights()
    {
        init();
        if (!available || beginReplayLightsHandle == null)
        {
            return;
        }

        try
        {
            beginReplayLightsHandle.invokeExact();
        }
        catch (Throwable ignored)
        {}
    }

    public static void reportReplayHeldLight(IEntity entity)
    {
        if (!available || reportReplayHeldLightHandle == null || entity == null)
        {
            return;
        }

        ItemStack main = entity.getEquipmentStack(EquipmentSlot.MAINHAND);
        ItemStack off = entity.getEquipmentStack(EquipmentSlot.OFFHAND);

        if ((main == null || main.isEmpty()) && (off == null || off.isEmpty()))
        {
            return;
        }

        try
        {
            reportReplayHeldLightHandle.invokeExact(entity.getX(), entity.getY() + 1.4D, entity.getZ(), main, off);
        }
        catch (Throwable ignored)
        {}
    }
}
