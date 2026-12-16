# BBS VR Mocap v0.4

Motion capture for BBS FS 2.7 (Minecraft 1.20.1, Vivecraft) with Meta Quest 3: **headset + two controllers**.

What it records into the selected replay:
- walking and turning (replay position, velocity, yaw, head yaw, body yaw) - the model's own walk animation plays by itself;
- head rotation (pitch, yaw, roll);
- both arms aimed at your controllers (with elbows on rigs that have `left_elbow`/`right_elbow`);
- legs: procedural models walk by themselves; other models get a simple walking swing.

Settings (in the replay panel, saved to `config/bbsvrmocap.properties`):
- **Match avatar to my height**: the take measures your standing eye height and your arm reach, scales the avatar to your height and uses your real reach for elbow bends. Stand upright for the first seconds of a take.
- **Mojang style: floating limbs**: head and arms detach a few pixels from the body and drift toward the controllers.

The avatar's feet are snapped to the real ground under the player.

Limits: no crouching, no hand/finger rotation, torso stays upright (3-point tracking cannot know more).

Use: select a replay with a Model form, press **VR mocap: arm**, put the headset on, press **F8** (bind it to a controller button in Vivecraft's controller bindings), act, press F8 again. Use a fresh replay: old keyframes in the same time range are not erased.

The pure math (`VrMath`, `VrSolver`) has no Minecraft dependency and was unit-tested against the stock BBS Steve poses.
