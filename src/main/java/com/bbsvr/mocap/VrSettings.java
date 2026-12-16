package com.bbsvr.mocap;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Addon settings, saved to config/bbsvrmocap.properties. */
public final class VrSettings
{
    /** Mojang-style floating arms: they drift slightly off the body. The head never detaches. */
    public static boolean detachedLimbs = false;

    /** Put the avatar's feet on the real ground below the player (even if the player is flying/hovering). */
    public static boolean keepOnGround = true;

    /** How far the arms may drift, in model pixels. */
    public static float gapPixels = 1.0F;

    private static boolean loaded;

    private VrSettings()
    {}

    private static Path file()
    {
        return FabricLoader.getInstance().getConfigDir().resolve("bbsvrmocap.properties");
    }

    public static void load()
    {
        if (loaded)
        {
            return;
        }

        loaded = true;

        Path path = file();

        if (!Files.exists(path))
        {
            return;
        }

        try (InputStream in = Files.newInputStream(path))
        {
            Properties properties = new Properties();

            properties.load(in);

            detachedLimbs = Boolean.parseBoolean(properties.getProperty("detachedLimbs", "false"));
            keepOnGround = Boolean.parseBoolean(properties.getProperty("keepOnGround", "true"));

            try
            {
                gapPixels = Math.max(0F, Math.min(4F, Float.parseFloat(properties.getProperty("armGapPixels", "1.0"))));
            }
            catch (NumberFormatException ignored)
            {
                gapPixels = 1.0F;
            }
        }
        catch (IOException | RuntimeException ignored)
        {
            /* Keep defaults. */
        }
    }

    public static void save()
    {
        Properties properties = new Properties();

        properties.setProperty("detachedLimbs", Boolean.toString(detachedLimbs));
        properties.setProperty("keepOnGround", Boolean.toString(keepOnGround));
        properties.setProperty("armGapPixels", Float.toString(gapPixels));

        try (OutputStream out = Files.newOutputStream(file()))
        {
            properties.store(out, "BBS VR Mocap settings");
        }
        catch (IOException | RuntimeException ignored)
        {
            /* Settings just will not persist. */
        }
    }
}
