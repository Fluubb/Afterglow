#version 430 compatibility
// No clouds here: switched off in shaders.properties, so the overworld's deferred1_a is not run in this dimension.
layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;

void main() {}
