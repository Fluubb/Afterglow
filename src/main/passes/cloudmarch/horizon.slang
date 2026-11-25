// The far surface the ground is carried on to beyond the loaded world, as the march uses it: copied line for line
// from the built-in pack's lib/horizon.glsl (each function names its original), which names this copy.
// CloudMarchDeviceTest runs the pack's GLSL against it.

// The pack's HORIZON (Far Horizon on, in the overworld, where the march runs): the far surface is there.
[[vk::constant_id(3)]] const bool HORIZON = true;
