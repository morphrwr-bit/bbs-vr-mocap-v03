package com.bbsvr.mocap;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Pure math for turning VR poses into BBS bone rotations.
 *
 * <p>Frames used here:</p>
 * <ul>
 *   <li><b>world</b>: Minecraft world. Yaw 0 faces +Z, positive yaw turns toward -X.</li>
 *   <li><b>entity-local</b>: world rotated by -bodyYaw, so the character faces +Z and its LEFT is +X.</li>
 *   <li><b>model</b>: the frame BBS pose rotations live in (Blockbench frame): the character faces -Z,
 *       its RIGHT is +X, a bone hangs along -Y at rest. model = entity-local rotated 180 deg about Y,
 *       i.e. (x, y, z) -> (-x, y, -z). BBS turns the model by exactly that half-turn when it renders.</li>
 * </ul>
 */
public final class VrMath
{
    /** Default reach of a human arm from shoulder to controller, in blocks (metres); the solver measures the real one. */
    public static final float ARM_REACH = 0.66F;

    private VrMath()
    {}

    public static double wrapDegrees(double value)
    {
        value %= 360D;

        if (value >= 180D) value -= 360D;
        if (value < -180D) value += 360D;

        return value;
    }

    /** Keeps an angle continuous with the previous one (no 360 degree jumps). */
    public static double unwrap(double previous, double angle)
    {
        if (!Double.isFinite(previous)) return angle;

        return previous + wrapDegrees(angle - previous);
    }

    /** Minecraft yaw (degrees) of a horizontal direction. */
    public static double yawOf(double dx, double dz)
    {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Minecraft pitch (degrees, positive = looking down) of a direction's vertical component. */
    public static double pitchOf(double dy)
    {
        return Math.toDegrees(-Math.asin(Math.max(-1D, Math.min(1D, dy))));
    }

    /** The rotation Minecraft/BBS applies to an entity with this body yaw. */
    public static Quaternionf entityRotation(double yawDegrees)
    {
        return new Quaternionf().rotationY((float) Math.toRadians(-yawDegrees));
    }

    /** World direction -> BBS model frame for an entity with the given body yaw. */
    public static Vector3f worldToModel(Vector3f world, double bodyYawDegrees)
    {
        Vector3f v = entityRotation(bodyYawDegrees).invert().transform(new Vector3f(world));

        return v.set(-v.x, v.y, -v.z);
    }

    /** Conjugates a rotation by the half-turn between entity-local and model frame. */
    public static Quaternionf flip(Quaternionf q)
    {
        return new Quaternionf(-q.x, q.y, -q.z, q.w);
    }

    /**
     * Rotation (model frame) that swings a bone hanging along -Y so that it points along {@code dir}.
     * Positive X rotation swings the bone forward (BBS front is -Z), which matches the stock BBS poses.
     */
    public static Quaternionf aimDown(Vector3f dir)
    {
        Vector3f d = new Vector3f(dir);

        if (d.lengthSquared() < 1.0E-10F)
        {
            return new Quaternionf();
        }

        d.normalize();

        if (d.y > 0.99995F)
        {
            /* Straight up: the shortest arc is undefined, swing forward over the head. */
            return new Quaternionf().rotationX((float) Math.PI);
        }

        return new Quaternionf().rotationTo(new Vector3f(0F, -1F, 0F), d);
    }

    /**
     * Full head rotation (model frame) from the headset's forward and up vectors.
     *
     * @param up may be null; then the world up is used (no head roll)
     */
    public static Quaternionf headRotation(Vector3f forward, Vector3f up, double bodyYawDegrees)
    {
        Vector3f f = new Vector3f(forward).normalize();
        Vector3f u = up == null ? new Vector3f(0F, 1F, 0F) : new Vector3f(up);

        if (Math.abs(f.y) > 0.999F)
        {
            /* Looking straight up/down: head "up" points back/forward along the body heading. */
            Vector3f bodyForward = entityRotation(bodyYawDegrees).transform(new Vector3f(0F, 0F, 1F));

            u.set(bodyForward).mul(f.y > 0F ? -1F : 1F);
        }

        u.fma(-u.dot(f), f);

        if (u.lengthSquared() < 1.0E-6F)
        {
            u.set(0F, 1F, 0F).fma(-f.y, f);
        }

        u.normalize();

        Vector3f left = new Vector3f(u).cross(f).normalize();
        Quaternionf world = new Quaternionf().setFromNormalized(new Matrix3f(left, u, f));
        Quaternionf local = entityRotation(bodyYawDegrees).invert().mul(world).normalize();

        return flip(local).normalize();
    }

    /** Shoulder position (world) estimated from the headset: below the head, to the side of the body. */
    public static Vector3f shoulder(Vector3f head, boolean left, double bodyYawDegrees, float bodyScale)
    {
        Vector3f offset = new Vector3f(left ? 0.19F : -0.19F, -0.24F, -0.02F).mul(bodyScale);

        entityRotation(bodyYawDegrees).transform(offset);

        return new Vector3f(head).add(offset);
    }

    /** Natural elbow position (world) for a shoulder->hand pair: bent outward/down/back. */
    public static Vector3f elbow(Vector3f shoulder, Vector3f hand, boolean left, double bodyYawDegrees, float armReach)
    {
        Vector3f span = new Vector3f(hand).sub(shoulder);
        float distance = span.length();

        if (distance < 1.0E-4F)
        {
            return new Vector3f(shoulder);
        }

        Vector3f axis = new Vector3f(span).div(distance);
        float half = armReach * 0.5F;
        float used = Math.min(distance, armReach * 0.995F);
        float height = (float) Math.sqrt(Math.max(0F, half * half - (used * 0.5F) * (used * 0.5F)));

        Vector3f pole = new Vector3f(left ? 0.35F : -0.35F, -1F, -0.45F).normalize();

        entityRotation(bodyYawDegrees).transform(pole);
        pole.fma(-pole.dot(axis), axis);

        if (pole.lengthSquared() < 1.0E-6F)
        {
            pole.set(0F, 0F, -1F);
            entityRotation(bodyYawDegrees).transform(pole);
            pole.fma(-pole.dot(axis), axis);
        }

        pole.normalize();

        return new Vector3f(shoulder).fma(used * 0.5F, axis).fma(height, pole);
    }

    /** A shift in the model frame (blocks) -> BBS pose translate (model pixels). BBS negates X for pose translations. */
    public static Vector3f poseTranslate(Vector3f shiftBlocks)
    {
        return new Vector3f(-shiftBlocks.x * 16F, shiftBlocks.y * 16F, shiftBlocks.z * 16F);
    }
}
