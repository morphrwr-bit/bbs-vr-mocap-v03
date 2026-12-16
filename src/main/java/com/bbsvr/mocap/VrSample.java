package com.bbsvr.mocap;

/**
 * One captured VR sample (plain numbers only, no Minecraft types, so the solver can be unit-tested).
 * All positions/directions are in Minecraft world space.
 */
public class VrSample
{
    /** Position on the BBS timeline (fractional ticks). */
    public float tick;

    /** Headset position. */
    public double hx, hy, hz;
    /** Headset forward direction (unit vector). */
    public double fx, fy, fz;
    /** Headset "up" direction; only valid when {@link #hasUp}. */
    public double ux, uy, uz;
    public boolean hasUp;

    public boolean hasLeft;
    public double lx, ly, lz;
    public boolean hasRight;
    public double rx, ry, rz;

    /** Feet height of the player entity (floor level). */
    public double feetY;
    public boolean onGround = true;
}
