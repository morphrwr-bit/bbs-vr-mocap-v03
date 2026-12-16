package com.bbsvr.mocap;

import net.minecraft.util.math.Vec3d;

/** One interpolated Vivecraft pose (Minecraft world space). Hands/up may be null when not tracked. */
public record VrFrame(
    Vec3d head,
    Vec3d headDir,
    Vec3d headUp,
    Vec3d leftHand,
    Vec3d rightHand
)
{
}
