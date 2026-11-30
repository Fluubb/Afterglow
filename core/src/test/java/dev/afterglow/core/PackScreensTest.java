package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackScreens.Item;
import dev.afterglow.core.PackScreens.Kind;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PackScreensTest {
    private static final String TEXT = """
        # layout
        profile.LOW=!AO SHADOW shadowMapResolution=1024 !program.composite2
        profile.HIGH = profile.LOW AO shadowMapResolution=2048
        screen=<empty> <profile> [LIGHTING] BLOOM \\
            *
        screen.columns=3
        screen.LIGHTING=SHADOW AO [DEEPER]
        screen.LIGHTING.columns=1
        screen.DEEPER=SHADOW_BIAS
        sliders=SHADOW_BIAS shadowDistance
        texture.noise=tex/noise.png
        """;

    @Test
    void noFileAndNoScreenLineMeanNoPages() {
        assertFalse(PackScreens.parse(null).hasPages());
        assertFalse(PackScreens.parse("sliders=A\nscreen.X=A\n").hasPages());
        assertEquals(List.of(), PackScreens.NONE.profileNames());
    }

    @Test
    void pagesItemsAndColumnsAreRead() {
        PackScreens screens = PackScreens.parse(TEXT);
        assertTrue(screens.hasPages());
        PackScreens.Page main = screens.page(PackScreens.MAIN);
        assertEquals(3, main.columns());
        assertEquals(List.of(new Item(Kind.EMPTY, ""), new Item(Kind.PROFILE, ""), new Item(Kind.LINK, "LIGHTING"),
            new Item(Kind.OPTION, "BLOOM"), new Item(Kind.REST, "")), main.items());
        PackScreens.Page lighting = screens.page("LIGHTING");
        assertEquals(1, lighting.columns());
        assertEquals(List.of(new Item(Kind.OPTION, "SHADOW"), new Item(Kind.OPTION, "AO"), new Item(Kind.LINK, "DEEPER")),
            lighting.items());
        assertEquals(2, screens.page("DEEPER").columns());
        assertNull(screens.page("NOWHERE"));
        assertTrue(screens.slider("SHADOW_BIAS"));
        assertFalse(screens.slider("BLOOM"));
    }

    @Test
    void aProfileTakesInTheProfilesItNames() {
        PackScreens screens = PackScreens.parse(TEXT);
        assertEquals(List.of("LOW", "HIGH"), screens.profileNames());
        assertEquals(Map.of("AO", "false", "SHADOW", "true", "shadowMapResolution", "1024"), screens.profile("LOW"));
        assertEquals(Map.of("AO", "true", "SHADOW", "true", "shadowMapResolution", "2048"), screens.profile("HIGH"));
        assertEquals(Map.of(), screens.profile("NONE"));
    }

    @Test
    void theProfileInForceIsTheFirstTheValuesAgreeWith() {
        PackScreens screens = PackScreens.parse(TEXT);
        Map<String, String> values = new LinkedHashMap<>(Map.of("AO", "false", "SHADOW", "true", "BLOOM", "true"));
        // shadowMapResolution is not among the values: it is passed over.
        assertEquals("LOW", screens.profileOf(values));
        values.put("AO", "true");
        assertEquals("HIGH", screens.profileOf(values));
        values.put("SHADOW", "false");
        assertNull(screens.profileOf(values));
        assertNull(screens.profileOf(Map.of("BLOOM", "true")));
    }

    @Test
    void theRestIsWhatNoPageShows() {
        PackScreens screens = PackScreens.parse(TEXT);
        assertEquals(List.of("TAA", "FOG"), screens.unplaced(List.of("BLOOM", "TAA", "SHADOW", "FOG", "SHADOW_BIAS")));
    }

    @Test
    void aProfileMayWriteValuesWithAColon() {
        // OptiFine's own form, used by Super Duper Vanilla, Shrimple and Visual Vibrance.
        PackScreens screens = PackScreens.parse("profile.LOW=CLOUD_TYPE:1 shadowMapResolution:512 !AO RAYS=4\n");
        assertEquals(Map.of("CLOUD_TYPE", "1", "shadowMapResolution", "512", "AO", "false", "RAYS", "4"),
            screens.profile("LOW"));
    }

    @Test
    void aProfileThatNamesItselfEnds() {
        PackScreens screens = PackScreens.parse("profile.A=profile.B X\nprofile.B=profile.A Y\n");
        assertEquals(Map.of("X", "true", "Y", "true"), screens.profile("A"));
    }
}
