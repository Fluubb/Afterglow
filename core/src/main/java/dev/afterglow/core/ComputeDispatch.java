package dev.afterglow.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How many work groups a compute program is run with, by Iris's rules: `const ivec3 workGroups` if the program
 * has it; else `const vec2 workGroupsRender`, a fraction of the screen divided by the local size; else the whole
 * screen (workGroupsRender of 1, 1). Read from the preprocessed source, where only live lines remain.
 */
public record ComputeDispatch(int groupsX, int groupsY, int groupsZ, float renderX, float renderY,
                              int localX, int localY) {
    private static final Pattern GROUPS = Pattern.compile(
        "\\bconst\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)");
    private static final Pattern RENDER = Pattern.compile(
        "\\bconst\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*\\)");
    private static final Pattern DECLARED_GROUPS = Pattern.compile("\\bconst\\s+ivec3\\s+workGroups\\s*=");
    private static final Pattern DECLARED_RENDER = Pattern.compile("\\bconst\\s+vec2\\s+workGroupsRender\\s*=");
    private static final Pattern LOCAL =Pattern.compile("layout\\s*\\(([^)]*\\blocal_size_[xyz][^)]*)\\)\\s*in\\s*;");

    public static ComputeDispatch parse(String source) throws PackException {
        Matcher local = LOCAL.matcher(source);
        if (!local.find()) {
            throw new PackException("a compute program needs layout(local_size_x = ...) in;", null, 0);
        }
        int lx = size(local.group(1), "x");
        int ly = size(local.group(1), "y");
        // A count the preprocessor left as an expression cannot be read here: guessing would run the wrong number.
        if (DECLARED_GROUPS.matcher(source).find() && !GROUPS.matcher(source).find()) {
            throw new PackException("workGroups is not three whole numbers here; Afterglow cannot work it out", null, 0);
        }
        if (DECLARED_RENDER.matcher(source).find() && !RENDER.matcher(source).find()) {
            throw new PackException("workGroupsRender is not two numbers here; Afterglow cannot work it out", null, 0);
        }
        Matcher groups = GROUPS.matcher(source);
        if (groups.find()) {
            return new ComputeDispatch(Integer.parseInt(groups.group(1)), Integer.parseInt(groups.group(2)),
                Integer.parseInt(groups.group(3)), 0f, 0f, lx, ly);
        }
        Matcher render = RENDER.matcher(source);
        if (render.find()) {
            return new ComputeDispatch(0, 0, 0, Float.parseFloat(render.group(1)), Float.parseFloat(render.group(2)), lx, ly);
        }
        return new ComputeDispatch(0, 0, 0, 1f, 1f, lx, ly);
    }

    private static int size(String layout, String axis) {
        Matcher m = Pattern.compile("\\blocal_size_" + axis + "\\s*=\\s*(\\d+)").matcher(layout);
        return m.find() ? Math.max(1, Integer.parseInt(m.group(1))) : 1;
    }

    /** The groups to dispatch for a screen of this size. */
    public int[] groups(int screenWidth, int screenHeight) {
        if (groupsX > 0) {
            return new int[] {groupsX, groupsY, groupsZ};
        }
        int x = (int) Math.ceil(Math.ceil(screenWidth * renderX) / localX);
        int y = (int) Math.ceil(Math.ceil(screenHeight * renderY) / localY);
        return new int[] {Math.max(1, x), Math.max(1, y), 1};
    }
}
