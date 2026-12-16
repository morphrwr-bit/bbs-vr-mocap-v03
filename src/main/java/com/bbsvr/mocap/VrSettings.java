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
    /** Mojang-style floating limbs: head and arms slightly detached from the body. */
    public static boolean detachedLimbs = false;

    /** Scale the avatar to the player's real standing height. */
    public static boolean matchHeight = true;

    /** How far the limbs may drift away from the body, in model pixels. */
    public static float gapPixels = 1.5F;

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
            matchHeight = Boolean.parseBoolean(properties.getProperty("matchHeight", "true"));

            try
            {
                gapPixels = Math.max(0F, Math.min(4F, Float.parseFloat(properties.getProperty("gapPixels", "1.5"))));
            }
            catch (NumberFormatException ignored)
            {
                gapPixels = 1.5F;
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
        properties.setProperty("matchHeight", Boolean.toString(matchHeight));
        properties.setProperty("gapPixels", Float.toString(gapPixels));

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
