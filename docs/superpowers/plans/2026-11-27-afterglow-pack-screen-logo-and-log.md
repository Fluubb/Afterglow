# Pack screen: Shader Toggle, square logo, load log — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** On the shader pack screen, call the on/off switch "Shader Toggle", show the selected pack's `pack.png` as a
small square logo with its title beside it, and use the space freed below for a log of how the pack loaded (loaded,
warnings, errors).

**Architecture:** The log's data is game-independent and lives in `core/` (`LoadLog`, unit-tested). `PackManager`
fills it where it already logs warnings and sets `problem`. The preview's geometry is computed by a small pure class
(`PreviewLayout`, unit-tested in `core/`) and `PackPreview` draws from it: logo top-left, title/byline/meta to its
right, the Pack Settings / Save Patch buttons under that row, then a framed, scrollable log box down to the foot.

**Tech Stack:** Java 25, Fabric, Minecraft 26.3 GUI (`GuiGraphicsExtractor`), JUnit 5 in `core/`.

**Spec:** the user's request (2026-11-27): rename "shader on / off" to "shader toggle" so it is easier to search for;
pack images in the selection screen become a small square, treated as a logo rather than a full display image, with
the pack's title next to it, organised well; whether the shader loaded correctly, and its errors, show in the space
below.

## Global Constraints

- The label is exactly `Shader Toggle` (switch on the screen); README's key table row reads `Shader Toggle`.
- Every hook stays optional and failures degrade (CLAUDE.md conventions): the log is display-only; nothing in it may
  throw into the render loop or the load path.
- Logging to `AfterglowMod.LOGGER` stays as it is; the log box shows a copy, not a replacement.
- Honest status in README / commit messages: the screen is "seen in the game" only once someone has looked at it.
- No new dependencies.

## Review Focus

1. A non-square `pack.png` (e.g. 1920x1080, or 16x512) — expect a centre-cropped square, never stretched.
2. A pack with dozens of warnings (Complementary logs many unknown uniforms) — expect the box to scroll, not overflow
   onto the footer; very long single warnings wrap.
3. A very long pack title on a narrow window (854x480 at GUI scale 3) — expect ellipsis plus the existing tooltip,
   never text over the toggle or out of the pane.
4. Selecting a pack that is not the one in use — expect "Not loaded — press Apply to load it", not the log of the
   pack in use.
5. Reload (F9) while the screen is open — expect the box to show the new load's entries, not old and new mixed.

---

## File Structure

- Create `core/src/main/java/dev/afterglow/core/LoadLog.java` — the entries of one load of one pack.
- Create `core/src/main/java/dev/afterglow/core/PreviewLayout.java` — the preview pane's rectangles from its size.
- Create `core/src/test/java/dev/afterglow/core/LoadLogTest.java`, `PreviewLayoutTest.java`.
- Modify `src/main/java/dev/afterglow/mod/PackManager.java` — keep a `LoadLog` per load (load method ~925–1000,
  `fail` 1033, `runFallback` 1105, image-drop path ~860).
- Modify `src/main/java/dev/afterglow/mod/PackPreview.java` — logo, header row, log box (replaces `image()`'s full
  frame and `drawProblem`).
- Modify `src/main/java/dev/afterglow/mod/PackScreen.java` — toggle label/width, button placement, scroll forwarding.
- Modify `README.md` — key table and screen description.

---

### Task 1: Rename the switch to "Shader Toggle"

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PackScreen.java:119` (label, width 84 → wide enough: `font.width("Shader Toggle") + 46`)
- Modify: `src/main/java/dev/afterglow/mod/PackPreview.java:107` ("Shaders are off" → "Shader Toggle is off")
- Modify: `README.md:32,41`

- [ ] **Step 1:** Change the label to `Component.literal("Shader Toggle")` and the width as above (the pill is 28 px
  from the right edge and the label starts 7 px in, `FlatWidgets.FlatToggle`). Narration stays "Shader Toggle: On/Off".
- [ ] **Step 2:** README: row `| F10 | Shader Toggle (shaders on/off) |`; line 41 "the **Shader Toggle** switch at
  the top right turns shaders on and off".
- [ ] **Step 3:** `./gradlew build` — expect BUILD SUCCESSFUL.
- [ ] **Step 4:** Commit `pack screen: call the switch Shader Toggle`.

Note: F10 is a raw scancode in `config/afterglow.json`, not a game `KeyMapping`, so it does not appear in the game's
Controls search. Registering KeyMappings is out of scope unless asked (see the question at the end).

### Task 2: `LoadLog` in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/LoadLog.java`
- Test: `core/src/test/java/dev/afterglow/core/LoadLogTest.java`

**Interfaces:**
- Produces:
  - `public final class LoadLog` with `enum Level { OK, INFO, WARN, ERROR }`, `record Entry(Level level, String text)`.
  - `LoadLog(String pack)`, `String pack()`, `void add(Level, String)`, `List<Entry> entries()` (unmodifiable, in
    order added), `Level worst()` (OK when empty), `Entry headline()`.
  - `static final int MAX_ENTRIES = 200`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void keepsOrderAndDropsDuplicates() {
    LoadLog log = new LoadLog("P");
    log.add(WARN, "a"); log.add(WARN, "a"); log.add(INFO, "b");
    assertEquals(List.of(new Entry(WARN, "a"), new Entry(INFO, "b")), log.entries());
}
@Test void capsAndSaysHowManyWereLeftOut() {
    LoadLog log = new LoadLog("P");
    for (int i = 0; i < 250; i++) log.add(WARN, "w" + i);
    assertEquals(LoadLog.MAX_ENTRIES + 1, log.entries().size());
    assertEquals(new Entry(INFO, "and 50 more (see the log)"), log.entries().getLast());
}
@Test void headlineIsTheFirstErrorElseTheFirstOk() {
    LoadLog log = new LoadLog("P");
    log.add(WARN, "w"); log.add(OK, "Loaded with 12 programs"); log.add(ERROR, "Failed: x");
    assertEquals(ERROR, log.worst());
    assertEquals(new Entry(ERROR, "Failed: x"), log.headline());
}
@Test void blankAndNullTextIsIgnored() { /* add(WARN, null), add(WARN, "  ") → entries() empty */ }
```

- [ ] **Step 2:** `./gradlew :core:test --tests '*LoadLogTest*'` — FAIL (class missing).
- [ ] **Step 3:** Implement. Thread-safe by `synchronized` methods (loading is parallelised; the screen reads on the
  render thread). The "and N more" entry is updated in place, not appended per drop.
- [ ] **Step 4:** Same command — PASS.
- [ ] **Step 5:** Commit `core: LoadLog, the entries of one pack load`.

### Task 3: Fill the log in `PackManager`

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java`

**Interfaces:**
- Consumes: `LoadLog` (Task 2).
- Produces: `LoadLog loadLog()` on `PackManager` — the log of the last load of the pack in use, or null before
  any load; replaced (new object) at the start of each load, so a reload never mixes entries.

- [ ] **Step 1:** At the start of the load (where `loadedCompiled = null`, ~925) create `new LoadLog(name)`, held in
  a `volatile` field; publish it to `loadLog()` only when `name.equals(packName)`.
- [ ] **Step 2:** Beside each existing `LOGGER.warn("Pack {}: {}", …)` add `log.add(WARN, warning)`; the unknown
  uniforms line becomes one WARN entry ("Reads uniforms Afterglow does not provide (zero): a, b, …").
- [ ] **Step 3:** On success add `OK, "Loaded with N programs in M ms"` (the numbers already logged at ~957 and
  ~986). Each place that sets `problem` to "Runs without …" adds that text as WARN; `fail` (1033) and
  `runFallback` (1105) add their `problem` text as ERROR; images dropped (~864) adds WARN.
- [ ] **Step 4:** `./gradlew build` — BUILD SUCCESSFUL; `./gradlew :core:test` — PASS.
- [ ] **Step 5:** Commit `PackManager: keep a load log for the pack screen`.

### Task 4: `PreviewLayout` in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PreviewLayout.java`
- Test: `core/src/test/java/dev/afterglow/core/PreviewLayoutTest.java`

**Interfaces:**
- Produces: `public record PreviewLayout(int logoX, int logoY, int logoSize, int textX, int textWidth, int buttonsY,
  int logX, int logY, int logWidth, int logHeight)` with `static PreviewLayout of(int x, int y, int width, int height)`.
  Values pinned: `logoSize = clamp(width / 5, 40, 64)`; gap logo→text 8; header height = `max(logoSize, 34)`
  (three 12 px text lines); `buttonsY = y + header + 8`; buttons are 20 high; `logY = buttonsY + 20 + 8`;
  `logHeight = max(0, y + height - logY)`; text is vertically centred on the logo.

- [ ] **Step 1: Write the failing tests**

```java
@Test void logoIsSquareAndClamped() {
    assertEquals(40, PreviewLayout.of(0, 0, 150, 300).logoSize());
    assertEquals(64, PreviewLayout.of(0, 0, 400, 300).logoSize());
}
@Test void titleSitsBesideTheLogo() {
    PreviewLayout l = PreviewLayout.of(100, 40, 300, 260);
    assertEquals(100 + l.logoSize() + 8, l.textX());
    assertEquals(300 - l.logoSize() - 8, l.textWidth());
}
@Test void logFillsTheRestAndNeverGoesNegative() {
    PreviewLayout l = PreviewLayout.of(0, 0, 300, 260);
    assertEquals(260, l.logY() + l.logHeight());
    assertEquals(0, PreviewLayout.of(0, 0, 300, 40).logHeight());
}
```

- [ ] **Step 2:** `./gradlew :core:test --tests '*PreviewLayoutTest*'` — FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same command — PASS.
- [ ] **Step 5:** Commit `core: PreviewLayout for the pack screen's preview`.

### Task 5: Draw logo, header row and log box

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PackPreview.java`
- Modify: `src/main/java/dev/afterglow/mod/PackScreen.java:173-178, 300-310` (placement, passing the log, scrolling)
- Modify: `README.md:41-44`

**Interfaces:**
- Consumes: `PreviewLayout.of` (Task 4), `PackManager.loadLog()` (Task 3).
- Produces: `PackPreview.place(x, y, width, height)` unchanged in signature; `int buttonsY()` replaces
  `belowText()`; `boolean scrolled(double mouseX, double mouseY, double amount)`; `draw(...)` takes a
  `LoadLog log` in place of `String problem` (null when the shown pack is not the one in use).

- [ ] **Step 1: Logo.** Replace the frame-filling `image()` with `logo(graphics, pack, x, y, size, alpha)`: a square
  centre crop of `pack.png` (region = `min(thumbWidth, thumbHeight)` square from the middle, drawn with the existing
  `blit` call at `size × size`); without a picture, the existing gradient and initial at scale 2 instead of 3. Keep
  the outline, the cross-fade between packs and the slight grow. While the toggle is off, dim the logo (the
  `0xB0000000` overlay) with no text on it.
- [ ] **Step 2: Header.** Title (white), byline (`0xFFB4B4B4`), meta + state dot (existing code) stacked at
  `textX`, fitted to `textWidth` with the existing ellipsis and title tooltip. For a patch: patch name, "Patch of …",
  count + state as today, and the `PATCH` badge as a small tag right of the patch name instead of over the image.
- [ ] **Step 3: Log box** at `logX, logY, logWidth, logHeight`: `0x60000000` fill, `0x30FFFFFF` outline, a heading
  "Load log" in `0xFF8A8A8A`, then entries wrapped with `font.split` to `logWidth - 8`, 10 px a line, clipped with
  `enableScissor`. Colours: OK `0xFF6FD67C` (the switch's green, chosen by the user over the accent amber), INFO `0xFFA0A0A0`, WARN `0xFFFFD27A`, ERROR `PackList.PROBLEM`; a
  3x3 dot of that colour before each entry. What it shows:
  - shown pack is the one in use and the toggle is on → the log's entries, headline first;
  - shown pack not in use → one INFO line "Not loaded — press Apply to load it";
  - toggle off → one INFO line "Shader Toggle is off";
  - a patch → its changes list (today's lines under the buttons) first under a "Sets" heading, then the log as above.
  Mouse wheel over the box scrolls by 10 px a notch, clamped to the content; the scroll resets when the shown pack or
  the log object changes.
- [ ] **Step 4:** In `PackScreen.repositionElements` put Settings / Save Patch at `preview.buttonsY()`; in
  `extractRenderState` pass `inUse && on && applied.equals(packs.currentPack()) ? packs.loadLog() : null`; forward
  `mouseScrolled` to `preview.scrolled` before the list.
- [ ] **Step 5:** README screen section: "The selected pack's logo and name are at the top right; below them, the
  load log says whether it loaded and lists its warnings and errors." Remove "the reason appears in red in the
  preview".
- [ ] **Step 6:** `./gradlew build` — BUILD SUCCESSFUL.
- [ ] **Step 7:** Look at it: copy `testpacks/afterglow-broken` and `afterglow-test` into `run/shaderpacks/`, then
  `./gradlew runClient -Dafterglow.packScreen=open -Dafterglow.screenshotAfter=10` (once with each pack in use, and
  with a 1920x1080 `pack.png` dropped into one). Check the Review Focus items 1–5 by eye. Record in the commit message
  where it was seen (GPU, or llvmpipe only); mockup: https://claude.ai/artifact/S9UXP7tb6RQTLcobEsaXE1. If no display is available, say "not yet seen".
- [ ] **Step 8:** Commit `pack screen: square logo beside the title, load log below`.

---

## Open question for the user

"Easier to search for": if you mean the game's **Controls** search, F10 isn't listed there today (Afterglow reads its
keys from `config/afterglow.json`). Registering the three keys as game key bindings named "Shader Toggle", "Reload
Shader Pack" and "Shader Pack Screen" would make them searchable and rebindable in Controls — a separate small task,
not in this plan unless you want it.

## Addendum (2026-11-28): the log folds away

Asked after Task 5, to keep the screen less cluttered: the load log is a bar ("▸ Load log", with a few words on how
the load went at its right: Loaded, 4 warnings, 1 error, Not loaded) that opens to the entries when clicked, and
opens by itself when the pack failed to load (an ERROR entry, or a "Failed" problem). A failure the player closes
stays closed until the next load. The rule is `core/.../LogDisclosure.java` (`LogDisclosureTest`); the bar is drawn
by `PackPreview.drawLog`, clicked through `PackScreen.mouseClicked`.
