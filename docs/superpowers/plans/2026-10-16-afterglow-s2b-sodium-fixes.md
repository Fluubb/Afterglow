# Afterglow S2.3: Sodium Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** With Sodium installed, keep the hand at every render scale and bring the shadow pass on Sodium terrain down to about the vanilla-terrain cost, by not drawing shadow casters that lie entirely below the terrain surface around them.

**Architecture:** The hand bug is found by systematic debugging in the game (the composite stage reads an older colortex0 only with Sodium at scale < 1), then fixed where the cause is. The shadow culling is a pure rule in core (`SurfaceCull`: a section is kept when its top is no lower than the lowest surface of its chunk column and the eight around it, less 8 blocks) fed by a mod-side `SurfaceHeights` cache (heightmap samples stepped down through water), applied in both `SodiumShadows.collect` and `ShadowPass.collectCasters`.

**Tech Stack:** Java 25 bytecode via JDK 26 (`export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`), Fabric + Mixin, Minecraft 26.3 Vulkan, Sodium 0.9.2 + Lithium 0.26.2 (jars in `run/mods-spike/`, currently copied into `run/mods/`), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-16-afterglow-s2-native-passes-design.md`, section "S2.3 Sodium fixes".

## Global Constraints

- Packs that ask for nothing and runs without Sodium behave as before, except for the shadow culling, which applies to vanilla terrain too (spec S2.3 item 2).
- Margin: 8 blocks below the lowest surface of the 3x3 chunk columns; five samples per column (the four corners' inner points and the centre).
- Measurements only back to back with `.superpowers/sdd/measure.sh` (third 2000-frame window, fixed spot `tp @s -55.5 65 -88.5 130 15`); the built-in pack's options go under `builtinOptions` (measure.sh does this).
- Done when (spec): with Sodium, High's shadow pass (`shadow=` in `GPU pass times`) costs at most 394 us x 1.25 = 493 us; the hand is present at every scale with and without Sodium; pictures unchanged except where the culled geometry could not have been seen.
- Write Java with the Write or Edit tool (shell heredocs halve backslashes here). Check `git branch --show-current` is `s2b-sodium` before every commit: another Claude session shares this working tree.
- Commit messages: an imperative sentence in plain words, ending with the session attribution lines.

## Review Focus

1. Lake and sea beds lit through water: their shadows must stay (the surface sample steps down through fluid). → Task 3 Step 6 picture "underwater".
2. Cliffs and overhangs next to lower ground: a cliff face's section sits under its own column's surface but is lit from the side. → the 3x3 neighbourhood; `SurfaceCullTest.cliffFaceBesideLowGroundIsKept` (Task 2) and Task 3's cliff picture.
3. Chunks not loaded yet, or a heightmap of `minY` (an empty column): such a column must not cull its neighbours. → `SurfaceCullTest.unknownColumnKeepsEverything` (Task 2).
4. A player deep in a cave with the sun shining into the cave mouth: geometry at the mouth must still cast shadows. → Task 3 cave-mouth picture.
5. The heights cache going stale after the player digs or builds: at worst a few frames of missing shadows, never permanent. → the refresh rule in Task 3 (each column re-sampled at least every 40 frames).

---

## File Structure

- Create `core/src/main/java/dev/afterglow/core/SurfaceCull.java`: the culling rule over a grid of column surface heights.
- Create `core/src/test/java/dev/afterglow/core/SurfaceCullTest.java`.
- Create `src/main/java/dev/afterglow/mod/SurfaceHeights.java`: samples and caches each chunk column's lowest lit surface from the client level.
- Modify `src/main/java/dev/afterglow/mod/sodium/SodiumShadows.java` (`collect`), `src/main/java/dev/afterglow/mod/ShadowPass.java` (`collectCasters`, `renderOther`).
- The hand fix's files are decided by Task 1's root cause.

---

### Task 1: The hand at a scaled level with Sodium

**Files:** decided by the root cause. Start in `src/main/java/dev/afterglow/mod/PassRunner.java` (`runStage`, `run`, `runDeferred`, `colortex0()`, `endLevelColor`) and `src/main/java/dev/afterglow/mod/PackManager.java` (`beforeTranslucents`, `runDeferred`, `endOfLevel`).

**What is known (from the S2.2 run, 2026-10-16):**
- With Sodium + Lithium at scale 0.5 the hand is missing from the final picture. It is there at 1.0 with Sodium, at 0.5 without Sodium, and at 0.5 with Sodium when `-Dafterglow.noComposites=true`.
- Debug logging showed, every frame: the hand pass opens at 427x240 (scaled), with `LevelColor.active()` true, before `run()` runs the composites with `redirected=true levelColor=true`.

- [ ] **Step 1: Load superpowers:systematic-debugging and form hypotheses**

Candidates to test, cheapest first:
1. With Sodium the deferred stage runs at a different time (Sodium draws translucent terrain itself; Afterglow's `deferredBeforeTransparency` redirect may not fire). If `runDeferred(..., late=true)` runs after the hand, its copy of `frontView[0]` into the level texture (end of `runStage`, `blit(encoder, frontView[0], blitToBuffer0, levelTextureView)`) overwrites the hand; at scale 1.0 a different order could hide it.
2. `buffer0IsMain` / `colortex0()` hands the composites `frontView[0]` (written before the hand) rather than the level texture.
3. The hand pass's colour attachment is a different texture from the level texture at 0.5 (`LevelColor.redirect` matches by `GpuTexture` identity against the scaled target's colour texture).

- [ ] **Step 2: Instrument**

Add temporary `AfterglowMod.LOGGER.info("DEBUG ...")` lines (first 12 frames only, a static counter) at: `PassRunner.runDeferred` (with `late`), the end of `runStage` (which branch copied what into what), `GbufferPass.openHand` (the colour view's texture identity `System.identityHashCode(color.texture())` and `System.identityHashCode(levelTexture)` via a getter), and `run()`. Launch with Sodium at 0.5:

```bash
export EXTRA='"builtinOptions": {"RENDER_SCALE":"0.5"}'
bash .superpowers/sdd/run4.sh dbghand vulkan "afterglow:default" "Loaded pack|failed"
unset EXTRA; sleep 5; grep DEBUG .superpowers/sdd/spike/dbghand.log | head -40
```

and the same at 1.0 (no EXTRA) and without Sodium (`mkdir -p run/mods-off; mv run/mods/*.jar run/mods-off/`, then put them back). Kill the game after each run with the `Stop-Process` line from `run4.sh`.

Expected: the order of events differs between the failing case and the two working ones; that difference is the cause. Write it into the ledger as `Task 1: root cause: <...>`.

- [ ] **Step 3: Write a test where the cause is in testable code**

If the cause is in logic that can be expressed without the game (an ordering decision, a choice of view), extract that decision into a small package-private static method and test it in `core` or with a plain JUnit test in the mod's test source set if one exists (`ls src/test 2>/dev/null`); watch it fail. If the cause is only in game interaction, write `Task 1: Ruling: no unit test — <why>` in the ledger and use the pictures in Step 5 as the check.

- [ ] **Step 4: Fix it**

The smallest change at the cause. Remove every DEBUG line.

- [ ] **Step 5: Check in the game**

```bash
T="tp @s -55.5 65 -88.5 130 15;time set noon"
for s in 0.5 1.0; do EXTRA="\"builtinOptions\": {\"RENDER_SCALE\":\"$s\"}" bash .superpowers/sdd/shot.sh hand-sod-$s vulkan "afterglow:default" '' '' "-Dafterglow.screenshotCommand='$T'"; done
```

then the same two without Sodium (move the jars out and back). Expected: the arm is in the bottom right of all four pictures (compare with `run/screenshots/afterglow-auto-sodium100.png`).

- [ ] **Step 6: Commit**

```bash
git branch --show-current   # s2b-sodium
git add <the changed files>
git commit -m "Keep the hand in the picture when the level is scaled with Sodium"
```

---

### Task 2: The surface culling rule

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/SurfaceCull.java`
- Test: `core/src/test/java/dev/afterglow/core/SurfaceCullTest.java`

**Interfaces:**
- Produces: `final class SurfaceCull` with `static final int MARGIN = 8`, `static final int UNKNOWN = Integer.MIN_VALUE`; constructor `SurfaceCull(int centreChunkX, int centreChunkZ, int reach, java.util.function.IntBinaryOperator lowestSurface)` (the operator gives a chunk column's lowest lit surface in blocks, or `UNKNOWN`); `boolean keep(int sectionX, int sectionY, int sectionZ)`.

- [ ] **Step 1: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SurfaceCullTest {
    /** Every column has its lowest surface at 64, except those named. */
    static SurfaceCull flat(int surface) {
        return new SurfaceCull(0, 0, 4, (x, z) -> surface);
    }

    @Test
    void sectionsAtAndAboveTheSurfaceAreKept() {
        SurfaceCull cull = flat(64);
        assertTrue(cull.keep(0, 4, 0));   // 64..79: the surface itself
        assertTrue(cull.keep(0, 5, 0));   // above it
        assertTrue(cull.keep(0, 3, 0));   // 48..63: top 64 >= 64 - 8
    }

    @Test
    void sectionsWellBelowTheSurfaceAreCulled() {
        SurfaceCull cull = flat(64);
        assertFalse(cull.keep(0, 2, 0));  // 32..47: top 48 < 56
        assertFalse(cull.keep(0, -2, 0));
    }

    @Test
    void theMarginKeepsASectionWhoseTopIsWithinEightBlocks() {
        assertTrue(flat(70).keep(0, 3, 0));   // top 64 >= 62
        assertFalse(flat(73).keep(0, 3, 0));  // top 64 < 65
    }

    @Test
    void cliffFaceBesideLowGroundIsKept() {
        // Column (0,0) rises to 120; its neighbour (1,0) is at 64. A section of (0,0) at 64..79 is the cliff face.
        SurfaceCull cull = new SurfaceCull(0, 0, 4, (x, z) -> x == 1 && z == 0 ? 64 : 120);
        assertTrue(cull.keep(0, 4, 0));
        assertFalse(cull.keep(-3, 4, -3));   // far from the low column: under 120
    }

    @Test
    void unknownColumnKeepsEverything() {
        SurfaceCull cull = new SurfaceCull(0, 0, 4, (x, z) -> x == 2 && z == 2 ? SurfaceCull.UNKNOWN : 120);
        assertTrue(cull.keep(1, -4, 1));     // (2,2) is a neighbour of (1,1)
        assertTrue(cull.keep(3, -4, 3));
        assertFalse(cull.keep(-2, -4, -2));
    }

    @Test
    void outsideTheGridEverythingIsKept() {
        assertTrue(flat(200).keep(9, 0, 9));
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"; ./gradlew :core:test --tests '*SurfaceCullTest*'`
Expected: compilation FAIL, `cannot find symbol: SurfaceCull`.

- [ ] **Step 3: Write `SurfaceCull`**

```java
package dev.afterglow.core;

import java.util.function.IntBinaryOperator;

/**
 * Which sections can cast a shadow in sunlight: a section whose top is lower than the lowest lit surface of its own
 * chunk column and the eight around it, less MARGIN blocks, is in ground the sun cannot reach (packs also shut
 * sunlight off underground by sky light). The neighbours keep a cliff face beside lower ground. A column whose surface
 * is not known keeps everything around it.
 */
public final class SurfaceCull {
    public static final int MARGIN = 8;
    public static final int UNKNOWN = Integer.MIN_VALUE;

    private final int originX;
    private final int originZ;
    private final int size;
    /** Per column of the grid: the lowest surface over it and its eight neighbours, or UNKNOWN. */
    private final int[] floor;

    public SurfaceCull(int centreChunkX, int centreChunkZ, int reach, IntBinaryOperator lowestSurface) {
        originX = centreChunkX - reach;
        originZ = centreChunkZ - reach;
        size = 2 * reach + 1;
        int[] own = new int[(size + 2) * (size + 2)];
        for (int i = 0; i < size + 2; i++) {
            for (int j = 0; j < size + 2; j++) {
                own[i * (size + 2) + j] = lowestSurface.applyAsInt(originX - 1 + i, originZ - 1 + j);
            }
        }
        floor = new int[size * size];
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int lowest = Integer.MAX_VALUE;
                for (int di = 0; di < 3 && lowest != UNKNOWN; di++) {
                    for (int dj = 0; dj < 3; dj++) {
                        int h = own[(i + di) * (size + 2) + (j + dj)];
                        if (h == UNKNOWN) {
                            lowest = UNKNOWN;
                            break;
                        }
                        lowest = Math.min(lowest, h);
                    }
                }
                floor[i * size + j] = lowest;
            }
        }
    }

    public boolean keep(int sectionX, int sectionY, int sectionZ) {
        int i = sectionX - originX;
        int j = sectionZ - originZ;
        if (i < 0 || j < 0 || i >= size || j >= size) {
            return true;
        }
        int lowest = floor[i * size + j];
        return lowest == UNKNOWN || (sectionY << 4) + 16 >= lowest - MARGIN;
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*SurfaceCullTest*'`
Expected: PASS (6 tests).

- [ ] **Step 5: Commit**

```bash
git branch --show-current
git add core/src/main/java/dev/afterglow/core/SurfaceCull.java core/src/test/java/dev/afterglow/core/SurfaceCullTest.java
git commit -m "Decide which sections are too deep below the surface to cast a shadow in sunlight"
```

---

### Task 3: Cull deep shadow casters for Sodium and vanilla terrain

**Files:**
- Create: `src/main/java/dev/afterglow/mod/SurfaceHeights.java`
- Modify: `src/main/java/dev/afterglow/mod/sodium/SodiumShadows.java` (`collect`)
- Modify: `src/main/java/dev/afterglow/mod/ShadowPass.java` (`collectCasters`)

**Interfaces:**
- Consumes: `SurfaceCull(int, int, int, IntBinaryOperator)`, `keep(int, int, int)`, `SurfaceCull.UNKNOWN` (Task 2).
- Produces: `SurfaceHeights.INSTANCE.cull(int centreChunkX, int centreChunkZ, int reach)` returning a `SurfaceCull`; `-Dafterglow.noSurfaceCull=true` turns the culling off (for comparison pictures and measurements).

- [ ] **Step 1: `SurfaceHeights`**

```java
package dev.afterglow.mod;

import dev.afterglow.core.SurfaceCull;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Each chunk column's lowest lit surface: the world-surface heightmap at five points, stepped down through water and
 * other fluids to the first block that is not one (a lake bed is lit through its water). Kept per column and sampled
 * again at least every REFRESH_FRAMES frames, so digging or building is followed within a moment.
 */
public final class SurfaceHeights {
    public static final SurfaceHeights INSTANCE = new SurfaceHeights();
    public static final boolean OFF = Boolean.getBoolean("afterglow.noSurfaceCull");
    private static final int REFRESH_FRAMES = 40;
    private static final int MAX_FLUID_DEPTH = 64;
    private static final int[][] SAMPLES = {{2, 2}, {13, 2}, {2, 13}, {13, 13}, {8, 8}};

    private final Long2IntOpenHashMap heights = new Long2IntOpenHashMap();
    private final Long2LongOpenHashMap sampledAt = new Long2LongOpenHashMap();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private ClientLevel level;
    private long frame;

    private SurfaceHeights() {}

    /** The culling rule for this frame around a camera, or one that keeps everything when turned off. */
    public SurfaceCull cull(int centreChunkX, int centreChunkZ, int reach) {
        frame++;
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            heights.clear();
            sampledAt.clear();
        }
        if (OFF || level == null) {
            return new SurfaceCull(centreChunkX, centreChunkZ, reach, (x, z) -> SurfaceCull.UNKNOWN);
        }
        return new SurfaceCull(centreChunkX, centreChunkZ, reach, this::lowest);
    }

    private int lowest(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        // A column is sampled again once REFRESH_FRAMES frames have passed since its last sample.
        long last = sampledAt.getOrDefault(key, Long.MIN_VALUE);
        if (last != Long.MIN_VALUE && frame - last < REFRESH_FRAMES) {
            return heights.get(key);
        }
        int h = sample(chunkX, chunkZ);
        heights.put(key, h);
        sampledAt.put(key, frame);
        return h;
    }

    private int sample(int chunkX, int chunkZ) {
        if (!level.hasChunk(chunkX, chunkZ)) {
            return SurfaceCull.UNKNOWN;
        }
        int lowest = Integer.MAX_VALUE;
        for (int[] s : SAMPLES) {
            int x = (chunkX << 4) + s[0];
            int z = (chunkZ << 4) + s[1];
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (y <= level.getMinY()) {
                return SurfaceCull.UNKNOWN;
            }
            // Down through fluid: the first block under the surface that is not a fluid is where light lands.
            int floor = Math.max(level.getMinY(), y - MAX_FLUID_DEPTH);
            int top = y - 1;
            while (top > floor && !level.getFluidState(pos.set(x, top, z)).isEmpty()) {
                top--;
            }
            lowest = Math.min(lowest, top + 1);
        }
        return lowest;
    }
}
```

Check the API names before trusting them: `javap -cp ~/.gradle/caches/fabric-loom/26.3/minecraft-merged.jar net.minecraft.world.level.ChunkPos net.minecraft.client.multiplayer.ClientLevel net.minecraft.world.level.LevelHeightAccessor | grep -E "pack|asLong|hasChunk|getMinY|getFluidState"`. If `ChunkPos.pack` does not exist, use `ChunkPos.asLong(x, z)`; if `getMinY` does not exist, use `getMinBuildHeight`. Write a ruling line for each substitution.

- [ ] **Step 2: Apply it to Sodium's sections**

In `SodiumShadows.collect(RenderSectionManager sections, int reach)`, after `int centreZ = ...;` add:

```java
        dev.afterglow.core.SurfaceCull cull = dev.afterglow.mod.SurfaceHeights.INSTANCE.cull(centreX, centreZ, reach);
```

and change the inner test

```java
                if (dx >= -reach && dx <= reach && dz >= -reach && dz <= reach) {
                    list.add(index);
                }
```

to

```java
                if (dx >= -reach && dx <= reach && dz >= -reach && dz <= reach
                        && cull.keep(dx + centreX, region.getChunkY() + LocalSectionIndex.unpackY(index), dz + centreZ)) {
                    list.add(index);
                }
```

- [ ] **Step 3: Apply it to vanilla's sections**

In `ShadowPass.collectCasters(ViewArea area)`, after `int reach = ...;` add:

```java
        dev.afterglow.core.SurfaceCull cull = SurfaceHeights.INSTANCE.cull(centre.x(), centre.z(), reach);
```

and change `if (section != null && section.getSectionMesh().hasRenderableLayers()) {` to

```java
                    if (section != null && section.getSectionMesh().hasRenderableLayers()
                            && cull.keep(centre.x() + x, y, centre.z() + z)) {
```

- [ ] **Step 4: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Measure**

```bash
M=.superpowers/sdd/measure.sh
bash $M cull-sodium "afterglow:default" true
bash $M nocull-sodium "afterglow:default" true   # run with JVM option, see below
```

`measure.sh` takes no JVM options; for the `nocull` run export `JAVA_TOOL_OPTIONS` is overwritten by `run4.sh`, so instead copy `measure.sh` to `.superpowers/sdd/measure2.sh` with `-Dafterglow.noSurfaceCull=true` added to its JVM option string, and run `nocull-sodium` with it. Then move the Sodium, Lithium and Fabric API jars out of `run/mods` and run `cull-vanilla` and `nocull-vanilla` the same way; put the jars back.
Expected: `cull-sodium`'s `shadow=` at most 493 us (spec done-when); the vanilla pair within noise of each other or lower with culling. Write all four GPU lines into the ledger. If `cull-sodium` is above 493 us, report the number; do not claim the criterion.

- [ ] **Step 6: Pictures where culling could go wrong**

With Sodium, each with and without `-Dafterglow.noSurfaceCull=true` (use `shot.sh`'s sixth argument for JVM options), at a low sun (`time set 23500`, cleanup `time set noon`):
- the lake and its far bank from the beach: `tp @s -55.5 65 -88.5 130 15` (lake bed and cliff);
- underwater: `fill -59 64 -91 -53 69 -85 water replace air`, cleanup `fill -59 64 -91 -53 69 -85 air replace water` (as in S1);
- a cave mouth: find one with `locate` is not available for caves; instead dig a slope into the cliff: `fill -50 60 -84 -44 66 -80 air`, stand at its mouth `tp @s -47 61 -82 130 10`, cleanup `fill -50 60 -84 -44 66 -80 stone` (record that the cleanup replaces the dug blocks with stone).
Expected: each pair is the same picture (compare by eye and with a pixel difference: `python -c "from PIL import Image, ImageChops; a=Image.open(A).convert('RGB'); b=Image.open(B).convert('RGB'); print(ImageChops.difference(a,b).getbbox())"`); a difference only where moving water or particles differ. Any lost shadow is a failure: then raise `MARGIN` or widen the neighbourhood, with a test first in `SurfaceCullTest`.

- [ ] **Step 7: Commit**

```bash
git branch --show-current
git add src/main/java/dev/afterglow/mod
git commit -m "Leave sections deep below the surface out of the shadow map, for Sodium and vanilla terrain"
```

---

### Task 4: Measure, README, report

**Files:**
- Modify: `README.md` (the "With other mods" section, Sodium paragraph)

- [ ] **Step 1: Back-to-back measurements with Sodium and Lithium at 1920x1080**

Set `overrideWidth:1920` and `overrideHeight:1080` in `run/options.txt` (back to 0 after), then:

```bash
M=.superpowers/sdd/measure.sh
P='"SHADOWS":"false","shadowMapResolution":"1024","shadowDistance":"64.0","SHADOW_TAPS":"1","WATER_REFLECTIONS":"0","BLOOM":"false","BLOOM_LEVELS":"4","AUTO_EXPOSURE":"false","WAVING_WATER":"false","WAVING_PLANTS":"false"'
bash $M s23-vanilla "afterglow:default" false
bash $M s23-potato50 "afterglow:default" true "{$P,\"RENDER_SCALE\":\"0.5\"}"
bash $M s23-high "afterglow:default" true
bash $M s23-bsl BSL_v10.1.8.zip true
bash $M s23-complementary ComplementaryReimagined_r5.9.3.zip true
```

Expected: `s23-high` below the 3378 us measured before S2.3 with Sodium, and BSL and Complementary below 6704 and 7668 us.

- [ ] **Step 2: README**

In the "With other mods" section, after the paragraph about Sodium's terrain, add:

```markdown
In the shadow map, terrain more than 8 blocks below the lowest surface around it (its chunk and the eight around it,
through water to the bed) is left out: sunlight cannot reach it. Sodium builds every section within render distance,
caves included, so this matters most with Sodium. `-Dafterglow.noSurfaceCull=true` turns it off.
```

- [ ] **Step 3: Commit**

```bash
git branch --show-current
git add README.md
git commit -m "Say that terrain deep below the surface is left out of the shadow map"
```

Report the numbers and pictures to the user, including any criterion not met.
