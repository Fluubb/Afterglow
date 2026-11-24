The built-in pack's Cumulus march (deferred1_a.csh) and history (deferred1_b.csh), which the native cloudmarch pass
(src/main/passes/cloudmarch) replaced. CloudMarchDeviceTest puts them back into a copy of the built-in pack and runs
them, compiled as the mod compiles a pack's compute programs, against the pass: they include the pack's own lib/,
so any later change to the GLSL clouds that is not made in the Slang copy fails that test. Not shipped.
