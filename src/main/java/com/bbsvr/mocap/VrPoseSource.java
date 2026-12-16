package com.bbsvr.mocap;

import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

/** Reads the interpolated headset/controller pose used for per-frame VR rendering. */
public final class VrPoseSource
{
    private VrPoseSource()
    {}

    /** @return null when Vivecraft is inactive or its render pose is not available */
    public static VrFrame readRenderPose()
    {
        VRClientAPI api = VRClientAPI.instance();

        if (api == null || !api.isVRActive())
        {
            return null;
        }

        VRPose pose = api.getWorldRenderPose();

        if (pose == null)
        {
            return null;
        }

        VRBodyPartData head = pose.getHead();

        if (head == null || head.getPos() == null || head.getDir() == null)
        {
            return null;
        }

        VRBodyPartData main = pose.getMainHand();
        VRBodyPartData off = pose.getOffHand();
        VRBodyPartData left = pose.isLeftHanded() ? main : off;
        VRBodyPartData right = pose.isLeftHanded() ? off : main;

        return new VrFrame(head.getPos(), head.getDir(), up(head), pos(left), pos(right));
    }

    private static Vec3d pos(VRBodyPartData part)
    {
        return part == null ? null : part.getPos();
    }

    /** The headset's "up" axis, from its rotation quaternion (the solver validates it before use). */
    private static Vec3d up(VRBodyPartData part)
    {
        if (part.getRotation() == null)
        {
            return null;
        }

        Vector3f up = new Quaternionf(part.getRotation()).normalize().transform(new Vector3f(0F, 1F, 0F));

        return new Vec3d(up.x, up.y, up.z);
    }
}
