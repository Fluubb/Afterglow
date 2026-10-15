package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ComputeDispatchTest {
    @Test
    void fixedGroups() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("""
            layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
            const ivec3 workGroups = ivec3(24, 12, 24);
            void main() {}
            """);
        assertArrayEquals(new int[] {24, 12, 24}, d.groups(1920, 1080));
    }

    @Test
    void groupsThatFollowTheScreen() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("""
            layout(local_size_x = 16, local_size_y = 16) in;
            const vec2 workGroupsRender = vec2(0.5, 0.5);
            void main() {}
            """);
        assertArrayEquals(new int[] {60, 34, 1}, d.groups(1920, 1080));
    }

    @Test
    void neitherMeansTheWholeScreen() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("layout(local_size_x = 8, local_size_y = 4) in;\nvoid main() {}\n");
        assertArrayEquals(new int[] {240, 270, 1}, d.groups(1920, 1080));
    }

    @Test
    void groupsThatAreNotNumbersFailByName() {
        PackException e = assertThrows(PackException.class, () -> ComputeDispatch.parse("""
            layout(local_size_x = 8) in;
            const ivec3 workGroups = ivec3(VOXEL_SIZE / 8, 4, 4);
            void main() {}
            """));
        assertTrue(e.getMessage().contains("workGroups"), e.getMessage());
        assertThrows(PackException.class, () -> ComputeDispatch.parse("""
            layout(local_size_x = 8) in;
            const vec2 workGroupsRender = vec2(SCALE, 1.0);
            void main() {}
            """));
    }

    @Test
    void noLocalSizeFails() {
        assertThrows(PackException.class, () -> ComputeDispatch.parse("void main() {}\n"));
    }
}
