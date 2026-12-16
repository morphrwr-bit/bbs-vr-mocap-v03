package com.bbsvr.mocap;

import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.film.replays.tracks.TrackId;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.settings.values.base.BaseValue;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import mchorse.bbs_mod.utils.pose.Transform;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Head + two controllers -> BBS replay.
 *
 * What gets written into the selected replay:
 * - replay entity keyframes: position, velocity, yaw, pitch, head yaw, body yaw (like BBS's own recorder),
 *   so the model's procedural walk animation works by itself;
 * - a Pose track: head rotation, both arms aimed at the controllers (with elbows when the rig has them),
 *   torso pinned upright. Every driven bone uses "fix" so it overrides the procedural animation.
 */
public final class VrRecorder
{
    private static final String POSE_PROPERTY = "pose";

    /** 30 samples per second is plenty: BBS interpolates between keyframes. */
    private static final long MIN_SAMPLE_INTERVAL_NS = 33_000_000L;
    private static final double TIMELINE_TICKS_PER_SECOND = 20D;

    private static Replay replay;
    private static UIFilmPanel panel;
    private static int startTick;
    private static boolean recording;
    private static long startNanos;
    private static long lastSampleNanos;
    private static final List<VrSample> samples = new ArrayList<>();

    private VrRecorder()
    {}

    public static boolean isRecording()
    {
        return recording;
    }

    public static boolean isArmed()
    {
        return replay != null;
    }

    public static void arm(UIFilmPanel filmPanel, Replay target)
    {
        if (recording)
        {
            say("VR mocap: stop the current recording first (F8).");

            return;
        }

        if (target == null || !(target.form.get() instanceof ModelForm))
        {
            say("VR mocap: select a replay that uses a BBS Model form first.");

            return;
        }

        panel = filmPanel;
        replay = target;
        startTick = filmPanel.getCursor();
        say("VR mocap armed at tick " + startTick + " | enter VR and press F8 to start/stop.");
    }

    public static void toggle()
    {
        if (recording)
        {
            stop();
        }
        else
        {
            start();
        }
    }

    private static void start()
    {
        if (replay == null)
        {
            say("VR mocap: nothing armed. Select a Model replay and press the arm button.");

            return;
        }

        if (VrPoseSource.readRenderPose() == null)
        {
            say("VR mocap: Vivecraft VR pose is unavailable. Enter VR and try again.");

            return;
        }

        samples.clear();
        startNanos = System.nanoTime();
        lastSampleNanos = 0L;
        recording = true;
        say("VR mocap RECORDING | press F8 again to stop");
    }

    private static void stop()
    {
        recording = false;

        if (samples.isEmpty())
        {
            say("VR mocap: no valid VR frames were captured.");

            return;
        }

        try
        {
            String result = write();

            say("VR mocap stopped: " + samples.size() + " samples | " + result);
        }
        catch (RuntimeException exception)
        {
            say("VR mocap write failed: " + exception.getClass().getSimpleName() + " - see latest.log.");
            exception.printStackTrace();
        }
        finally
        {
            samples.clear();
            replay = null;
            panel = null;
        }
    }

    /** Called once per world render frame; samples are throttled to about 30 Hz. */
    public static void captureFrame(MinecraftClient client)
    {
        if (!recording || client == null || client.player == null || client.world == null)
        {
            return;
        }

        long now = System.nanoTime();

        if (lastSampleNanos != 0L && now - lastSampleNanos < MIN_SAMPLE_INTERVAL_NS)
        {
            return;
        }

        VrFrame frame = VrPoseSource.readRenderPose();

        if (frame == null)
        {
            return;
        }

        lastSampleNanos = now;

        double seconds = (now - startNanos) / 1_000_000_000D;
        VrSample s = new VrSample();

        s.tick = (float) (startTick + seconds * TIMELINE_TICKS_PER_SECOND);
        s.hx = frame.head().x;
        s.hy = frame.head().y;
        s.hz = frame.head().z;
        s.fx = frame.headDir().x;
        s.fy = frame.headDir().y;
        s.fz = frame.headDir().z;

        if (frame.headUp() != null)
        {
            s.hasUp = true;
            s.ux = frame.headUp().x;
            s.uy = frame.headUp().y;
            s.uz = frame.headUp().z;
        }

        Vec3d left = frame.leftHand();
        Vec3d right = frame.rightHand();

        if (left != null)
        {
            s.hasLeft = true;
            s.lx = left.x;
            s.ly = left.y;
            s.lz = left.z;
        }

        if (right != null)
        {
            s.hasRight = true;
            s.rx = right.x;
            s.ry = right.y;
            s.rz = right.z;
        }

        double feet = client.player.getLerpedPos(client.getTickDelta()).y;

        s.onGround = client.player.isOnGround();

        if (s.onGround)
        {
            /* Snap to the real ground under the player so the avatar's feet really touch it. */
            Vec3d from = new Vec3d(frame.head().x, feet + 0.6D, frame.head().z);
            Vec3d to = new Vec3d(frame.head().x, feet - 1.2D, frame.head().z);
            BlockHitResult hit = client.world.raycast(new RaycastContext(
                from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, client.player
            ));

            if (hit.getType() == HitResult.Type.BLOCK && Math.abs(hit.getPos().y - feet) < 0.9D)
            {
                feet = hit.getPos().y;
            }
        }

        s.feetY = feet;
        samples.add(s);
    }

    private static String write()
    {
        final Replay target = replay;
        final List<VrSample> data = new ArrayList<>(samples);
        final Form root = target.form.get();

        if (!(root instanceof ModelForm modelForm))
        {
            throw new IllegalStateException("The selected replay no longer has a BBS Model form");
        }

        boolean[] info = inspectModel(modelForm);
        final boolean elbows = info[0];
        final boolean procedural = info[1];

        VrSolver.Options options = new VrSolver.Options();

        options.elbows = elbows;
        options.legSwing = !procedural;
        options.detachedLimbs = VrSettings.detachedLimbs;
        options.gapPixels = VrSettings.gapPixels;
        options.matchHeight = VrSettings.matchHeight;

        final VrSolver.Output output = VrSolver.solve(data, options);
        final List<VrSolver.Result> results = output.frames;

        BaseValue.edit(target.properties, (properties) ->
        {
            KeyframeChannel pose = properties.getOrCreate(root, TrackId.property("", POSE_PROPERTY));

            if (pose == null)
            {
                throw new IllegalStateException("BBS could not create the Pose property track");
            }

            Pose basePose = modelForm.pose.get();

            if (Math.abs(output.avatarScale - 1F) > 0.005F)
            {
                /* Scale the avatar to the player's real height; scaling is around the feet. */
                KeyframeChannel transform = properties.getOrCreate(root, TrackId.property("", "transform"));

                if (transform != null)
                {
                    Transform scaled = new Transform();

                    scaled.scale.set(output.avatarScale, output.avatarScale, output.avatarScale);
                    transform.insert(results.get(0).tick, scaled);
                    transform.insert(results.get(results.size() - 1).tick, scaled.copy());
                }
            }

            for (VrSolver.Result result : results)
            {
                Pose bodyPose = basePose == null ? new Pose() : basePose.copy();

                for (Map.Entry<String, Quaternionf> entry : result.bones.entrySet())
                {
                    PoseTransform bone = bodyPose.getOrCreate(entry.getKey());

                    bone.rotationMode = Transform.RotationMode.QUATERNION;
                    bone.quat.set(entry.getValue());
                    /* fix = 1 resets the bone to its rest pose first, overriding procedural animation. */
                    bone.fix = 1F;
                }

                for (Map.Entry<String, Vector3f> entry : result.translations.entrySet())
                {
                    bodyPose.getOrCreate(entry.getKey()).translate.set(entry.getValue());
                }

                pose.insert(result.tick, bodyPose);
            }
        });

        BaseValue.edit(target.keyframes, (keyframes) ->
        {
            for (VrSolver.Result r : results)
            {
                keyframes.x.insert(r.tick, r.x);
                keyframes.y.insert(r.tick, r.y);
                keyframes.z.insert(r.tick, r.z);
                keyframes.yaw.insert(r.tick, r.yaw);
                keyframes.pitch.insert(r.tick, r.pitch);
                keyframes.headYaw.insert(r.tick, r.headYaw);
                keyframes.bodyYaw.insert(r.tick, r.bodyYaw);

                insertByName(keyframes, "vX", r.tick, r.vx);
                insertByName(keyframes, "vY", r.tick, r.vy);
                insertByName(keyframes, "vZ", r.tick, r.vz);
                insertByName(keyframes, "grounded", r.tick, r.grounded ? 1D : 0D);
            }
        });

        try
        {
            if (panel != null && panel.replayEditor != null)
            {
                panel.replayEditor.updateChannelsList();
            }
        }
        catch (RuntimeException ignored)
        {
            /* The editor refreshes its channel list when reopened. */
        }

        return String.format("height %.2f m, scale %.2f, reach %.2f m | %s%s", output.eyeHeight, output.avatarScale,
            output.armReach, elbows ? "elbows" : "straight arms", options.detachedLimbs ? " | floating limbs" : "");
    }

    /**
     * Inserts into a ReplayKeyframes channel looked up by field name, so a BBS build that lacks the channel
     * just skips it instead of failing the whole recording.
     */
    private static void insertByName(Object keyframes, String field, float tick, double value)
    {
        try
        {
            Object channel = keyframes.getClass().getField(field).get(keyframes);

            channel.getClass().getMethod("insert", float.class, Object.class).invoke(channel, tick, value);
        }
        catch (ReflectiveOperationException | RuntimeException ignored)
        {
            /* Channel not available in this BBS build. */
        }
    }

    /** @return {hasElbowBones, isProcedural}; falls back to {false, true} when the model cannot be inspected. */
    private static boolean[] inspectModel(ModelForm form)
    {
        boolean elbows = false;
        boolean procedural = true;

        try
        {
            Object modelId = form.getClass().getField("model").get(form);
            String id = (String) modelId.getClass().getMethod("get").invoke(modelId);
            Object models = Class.forName("mchorse.bbs_mod.BBSModClient").getMethod("getModels").invoke(null);
            Object instance = models.getClass().getMethod("getModel", String.class).invoke(models, id);

            if (instance != null)
            {
                try
                {
                    procedural = (Boolean) instance.getClass().getMethod("isProcedural").invoke(instance);
                }
                catch (ReflectiveOperationException ignored)
                {}

                Object model = instance.getClass().getField("model").get(instance);

                if (model != null)
                {
                    Object leftElbow = model.getClass().getMethod("getGroup", String.class).invoke(model, "left_elbow");
                    Object rightElbow = model.getClass().getMethod("getGroup", String.class).invoke(model, "right_elbow");

                    elbows = leftElbow != null && rightElbow != null;
                }
            }
        }
        catch (ReflectiveOperationException | RuntimeException ignored)
        {
            /* Keep the safe defaults. */
        }

        return new boolean[] {elbows, procedural};
    }

    private static void say(String message)
    {
        MinecraftClient client = MinecraftClient.getInstance();

        if (client != null && client.inGameHud != null)
        {
            client.inGameHud.setOverlayMessage(Text.literal(message), false);
        }
    }
}
