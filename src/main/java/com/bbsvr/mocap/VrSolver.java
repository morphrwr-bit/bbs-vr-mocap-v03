package com.bbsvr.mocap;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the raw captured samples (head + two controllers) into everything BBS needs:
 * the replay entity channels (position, velocity, yaw, pitch, head yaw, body yaw) and a
 * pose rotation for every driven bone. No Minecraft types, so it can be tested on its own.
 */
public final class VrSolver
{
    private static final double HAND_SMOOTHING_SECONDS = 0.035D;
    private static final double BODY_SMOOTHING_SECONDS = 0.18D;
    private static final double MAX_HEAD_BODY_OFFSET = 50D;
    private static final double WALK_SPEED_BLOCKS_PER_SECOND = 0.6D;

    private VrSolver()
    {}

    /** User settings that change how the take is solved. */
    public static final class Options
    {
        /** The model has left_elbow/right_elbow bones. */
        public boolean elbows;
        /** Animate the legs ourselves (the model has no procedural walk animation). */
        public boolean legSwing;
        /** Mojang-style floating limbs: head and arms are slightly detached from the body. */
        public boolean detachedLimbs;
        /** Size of that detachment, in model pixels. */
        public float gapPixels = 1.5F;
        /** Scale the whole avatar to the player's real standing eye height. */
        public boolean matchHeight = true;
    }

    /** Everything solved for a take, plus what was measured from the player. */
    public static final class Output
    {
        public final List<Result> frames = new ArrayList<>();
        /** Standing eye height above the floor, in blocks. */
        public double eyeHeight = 1.62D;
        /** Uniform avatar scale to write (1 when height matching is off). */
        public float avatarScale = 1F;
        /** Measured shoulder-to-controller reach, in blocks. */
        public float armReach = VrMath.ARM_REACH;
    }

    /** One solved moment. */
    public static final class Result
    {
        public float tick;
        public double x, y, z;
        /** Velocity in blocks per tick (what Minecraft entities report). */
        public double vx, vy, vz;
        public double yaw, pitch, headYaw, bodyYaw;
        public boolean grounded;

        /** Bone name -> rotation in the BBS model frame. */
        public final Map<String, Quaternionf> bones = new LinkedHashMap<>();

        /** Bone name -> pose translate in model pixels (only filled for detached-limb style). */
        public final Map<String, Vector3f> translations = new LinkedHashMap<>();
    }

    public static Output solve(List<VrSample> samples, Options options)
    {
        int n = samples.size();
        Output output = new Output();
        List<Result> results = output.frames;

        if (n == 0)
        {
            return output;
        }

        boolean elbows = options.elbows;
        boolean legSwing = options.legSwing;

        /* Measure the player: standing eye height and arm reach come straight from the take. */
        double[] heights = new double[n];

        for (int i = 0; i < n; i++)
        {
            heights[i] = samples.get(i).hy - samples.get(i).feetY;
        }

        output.eyeHeight = Math.max(0.8D, Math.min(2.4D, percentile(heights, 0.9D)));

        float bodyScale = (float) (output.eyeHeight / 1.62D);

        output.avatarScale = options.matchHeight ? Math.max(0.6F, Math.min(1.5F, bodyScale)) : 1F;
        output.armReach = measureReach(samples, bodyScale);

        Vector3f[] leftHands = smoothHands(samples, true);
        Vector3f[] rightHands = smoothHands(samples, false);

        double[] seconds = new double[n];

        for (int i = 0; i < n; i++)
        {
            seconds[i] = (samples.get(i).tick - samples.get(0).tick) / 20D;
        }

        /* Positions follow the headset; height is the floor the player stands on. */
        double[] vx = new double[n];
        double[] vy = new double[n];
        double[] vz = new double[n];

        for (int i = 0; i < n; i++)
        {
            int a = Math.max(0, i - 2);
            int b = Math.min(n - 1, i + 2);
            double dt = Math.max(1.0E-4D, samples.get(b).tick - samples.get(a).tick);

            vx[i] = (samples.get(b).hx - samples.get(a).hx) / dt;
            vy[i] = (samples.get(b).feetY - samples.get(a).feetY) / dt;
            vz[i] = (samples.get(b).hz - samples.get(a).hz) / dt;

            double speed = Math.sqrt(vx[i] * vx[i] + vz[i] * vz[i]) * 20D;

            if (speed < WALK_SPEED_BLOCKS_PER_SECOND * 0.5D)
            {
                vx[i] = 0D;
                vz[i] = 0D;
            }
        }

        double headYawPrevious = Double.NaN;
        double bodyYaw = Double.NaN;
        double gaitPhase = 0D;
        Map<String, Quaternionf> previous = new LinkedHashMap<>();

        for (int i = 0; i < n; i++)
        {
            VrSample s = samples.get(i);
            Result r = new Result();

            r.tick = s.tick;
            r.x = s.hx;
            r.y = s.feetY;
            r.z = s.hz;
            r.vx = vx[i];
            r.vy = vy[i];
            r.vz = vz[i];
            r.grounded = s.onGround;

            Vector3f forward = new Vector3f((float) s.fx, (float) s.fy, (float) s.fz);

            if (forward.lengthSquared() < 1.0E-8F)
            {
                forward.set(0F, 0F, 1F);
            }

            forward.normalize();

            double headYaw = VrMath.unwrap(headYawPrevious, VrMath.yawOf(forward.x, forward.z));

            if (Math.abs(forward.y) > 0.999F && Double.isFinite(headYawPrevious))
            {
                headYaw = headYawPrevious;
            }

            headYawPrevious = headYaw;
            r.yaw = headYaw;
            r.headYaw = headYaw;
            r.pitch = VrMath.pitchOf(forward.y);

            /* Body: holds still while the head turns up to 50 degrees, follows walking direction. */
            double dt = i == 0 ? 0D : Math.max(1.0E-3D, seconds[i] - seconds[i - 1]);
            double horizontalSpeed = Math.sqrt(vx[i] * vx[i] + vz[i] * vz[i]) * 20D;

            if (!Double.isFinite(bodyYaw))
            {
                bodyYaw = headYaw;
            }
            else
            {
                double target = bodyYaw;

                if (horizontalSpeed > WALK_SPEED_BLOCKS_PER_SECOND)
                {
                    double move = VrMath.yawOf(vx[i], vz[i]);

                    if (Math.abs(VrMath.wrapDegrees(move - headYaw)) > 100D)
                    {
                        move += 180D;
                    }

                    target = bodyYaw + VrMath.wrapDegrees(move - bodyYaw);
                }

                double offset = VrMath.wrapDegrees(headYaw - target);

                if (offset > MAX_HEAD_BODY_OFFSET) target = headYaw - MAX_HEAD_BODY_OFFSET;
                else if (offset < -MAX_HEAD_BODY_OFFSET) target = headYaw + MAX_HEAD_BODY_OFFSET;

                bodyYaw += VrMath.wrapDegrees(target - bodyYaw) * (1D - Math.exp(-dt / BODY_SMOOTHING_SECONDS));
            }

            r.bodyYaw = bodyYaw;

            /* Bones. Torso bones are pinned to identity so every arm/head aim is relative to an upright body. */
            put(r, previous, "low_body", new Quaternionf());
            put(r, previous, "body", new Quaternionf());

            Vector3f up = s.hasUp ? new Vector3f((float) s.ux, (float) s.uy, (float) s.uz) : null;

            /* A headset "up" that is not perpendicular to its forward means the rotation convention differs: ignore roll. */
            if (up != null && Math.abs(up.normalize().dot(forward)) > 0.2F)
            {
                up = null;
            }

            put(r, previous, "head", VrMath.headRotation(forward, up, bodyYaw));

            Vector3f head = new Vector3f((float) s.hx, (float) s.hy, (float) s.hz);

            solveArm(r, previous, head, leftHands[i], true, bodyYaw, bodyScale, output.armReach, options);
            solveArm(r, previous, head, rightHands[i], false, bodyYaw, bodyScale, output.armReach, options);

            if (options.detachedLimbs)
            {
                r.translations.put("head", VrMath.poseTranslate(new Vector3f(0F, options.gapPixels / 16F, 0F)));
            }

            if (legSwing)
            {
                double distance = Math.sqrt(vx[i] * vx[i] + vz[i] * vz[i]) * (i == 0 ? 0D : dt * 20D);

                gaitPhase += distance * (2D * Math.PI / 1.4D);

                double amplitude = Math.min(1D, horizontalSpeed / 1.6D) * 0.75D;
                float swing = (float) (Math.sin(gaitPhase) * amplitude);

                put(r, previous, "left_leg", new Quaternionf().rotationX(swing));
                put(r, previous, "right_leg", new Quaternionf().rotationX(-swing));
            }

            results.add(r);
        }

        return output;
    }

    private static void solveArm(Result r, Map<String, Quaternionf> previous, Vector3f head, Vector3f hand,
                                 boolean left, double bodyYaw, float bodyScale, float armReach, Options options)
    {
        boolean elbows = options.elbows;
        if (hand == null)
        {
            return;
        }

        String side = left ? "left" : "right";
        Vector3f shoulder = VrMath.shoulder(head, left, bodyYaw, bodyScale);
        Vector3f toHand = VrMath.worldToModel(new Vector3f(hand).sub(shoulder), bodyYaw);

        if (options.detachedLimbs)
        {
            /* Hands drift out toward the controllers and away from the body, but only by a few pixels. */
            float ratio = Math.max(0F, Math.min(1F, toHand.length() / armReach));
            Vector3f shift = new Vector3f(toHand).normalize().mul(options.gapPixels * 1.5F * ratio / 16F);

            shift.x += (left ? -1F : 1F) * options.gapPixels * 0.8F / 16F;
            r.translations.put(side + "_arm", VrMath.poseTranslate(shift));
        }

        if (!elbows)
        {
            put(r, previous, side + "_arm", VrMath.aimDown(toHand));

            return;
        }

        Vector3f elbow = VrMath.elbow(shoulder, hand, left, bodyYaw, armReach);
        Quaternionf upper = VrMath.aimDown(VrMath.worldToModel(new Vector3f(elbow).sub(shoulder), bodyYaw));
        Vector3f lowerDirection = VrMath.worldToModel(new Vector3f(hand).sub(elbow), bodyYaw);

        /* The forearm's parent is the upper arm: express its aim in the upper arm's own frame. */
        new Quaternionf(upper).invert().transform(lowerDirection);

        put(r, previous, side + "_arm", upper);
        put(r, previous, side + "_elbow", VrMath.aimDown(lowerDirection));
    }

    /** Stores a bone rotation, flipping its sign when needed so keyframes interpolate the short way. */
    private static void put(Result r, Map<String, Quaternionf> previous, String bone, Quaternionf rotation)
    {
        Quaternionf q = new Quaternionf(rotation).normalize();
        Quaternionf before = previous.get(bone);

        if (before != null && before.dot(q) < 0F)
        {
            q.set(-q.x, -q.y, -q.z, -q.w);
        }

        previous.put(bone, new Quaternionf(q));
        r.bones.put(bone, q);
    }

    private static double percentile(double[] values, double fraction)
    {
        double[] sorted = values.clone();

        java.util.Arrays.sort(sorted);

        return sorted[(int) Math.min(sorted.length - 1, Math.max(0, Math.round((sorted.length - 1) * fraction)))];
    }

    /** Arm reach = how far the controllers get from the estimated shoulders; clamped to a human range. */
    private static float measureReach(List<VrSample> samples, float bodyScale)
    {
        List<Double> distances = new ArrayList<>();

        for (VrSample s : samples)
        {
            Vector3f head = new Vector3f((float) s.hx, (float) s.hy, (float) s.hz);
            double yaw = VrMath.yawOf(s.fx, s.fz);

            if (s.hasLeft)
            {
                distances.add((double) new Vector3f((float) s.lx, (float) s.ly, (float) s.lz)
                    .distance(VrMath.shoulder(head, true, yaw, bodyScale)));
            }

            if (s.hasRight)
            {
                distances.add((double) new Vector3f((float) s.rx, (float) s.ry, (float) s.rz)
                    .distance(VrMath.shoulder(head, false, yaw, bodyScale)));
            }
        }

        if (distances.size() < 10)
        {
            return VrMath.ARM_REACH * bodyScale;
        }

        double[] values = distances.stream().mapToDouble(Double::doubleValue).toArray();

        return (float) Math.max(0.5D, Math.min(0.85D, percentile(values, 0.97D)));
    }

    private static Vector3f[] smoothHands(List<VrSample> samples, boolean left)
    {
        int n = samples.size();
        Vector3f[] out = new Vector3f[n];
        Vector3f current = null;

        for (int i = 0; i < n; i++)
        {
            VrSample s = samples.get(i);

            if (!(left ? s.hasLeft : s.hasRight))
            {
                continue;
            }

            Vector3f raw = left ? new Vector3f((float) s.lx, (float) s.ly, (float) s.lz)
                : new Vector3f((float) s.rx, (float) s.ry, (float) s.rz);

            if (current == null || i == 0)
            {
                current = raw;
            }
            else
            {
                double dt = Math.max(1.0E-3D, (s.tick - samples.get(i - 1).tick) / 20D);
                float alpha = (float) (1D - Math.exp(-dt / HAND_SMOOTHING_SECONDS));

                current = new Vector3f(current).lerp(raw, alpha);
            }

            out[i] = new Vector3f(current);
        }

        return out;
    }
}
