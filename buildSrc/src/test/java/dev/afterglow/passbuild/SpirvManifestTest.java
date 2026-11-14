package dev.afterglow.passbuild;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpirvManifestTest {
    private static String fixture() throws Exception {
        return Files.readString(Path.of(System.getProperty("afterglow.passfixtures"), "fixture.comp"));
    }

    private static String binding(JsonArray bindings, int i) {
        JsonObject b = bindings.get(i).getAsJsonObject();
        return b.get("binding").getAsInt() + " " + b.get("name").getAsString() + " " + b.get("kind").getAsString();
    }

    @Test
    void fixtureManifest() throws Exception {
        String text = SpirvManifest.write(GlslPasses.compile(fixture(), "fixture.comp", List.of()), "fixture");
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        assertEquals("main", json.get("entry").getAsString());
        assertEquals("[8,8,1]", json.get("workgroup").toString());
        JsonArray bindings = json.getAsJsonArray("bindings");
        assertEquals(3, bindings.size());
        assertEquals("0 frame uniform_buffer", binding(bindings, 0));
        assertEquals("1 source sampled_texture", binding(bindings, 1));
        assertEquals("2 target storage_image", binding(bindings, 2));
        assertEquals("[{\"id\":0,\"name\":\"LEVELS\",\"default\":6}]", json.get("constants").toString());
        assertEquals(12, json.get("pushConstantSize").getAsInt());
        assertEquals(0, json.getAsJsonArray("capabilities").size());
        StringBuilder frame = new StringBuilder();
        for (var m : json.getAsJsonArray("frame")) {
            JsonObject o = m.getAsJsonObject();
            frame.append(o.get("name").getAsString()).append('@').append(o.get("offset").getAsInt()).append('/')
                .append(o.get("size").getAsInt()).append(' ');
        }
        assertEquals("viewSize@0/16 exposureMix@16/16 frameTime@32/4 exposureDarken@36/4 sunHeight@40/4 twilight@44/4 ",
            frame.toString());
    }

    @Test
    void unsupportedBindingFails() throws Exception {
        String source = fixture().replace("void main()",
            "layout(binding = 3) uniform samplerBuffer table;\nvoid main()")
            .replace("* push.scale", "* push.scale * texelFetch(table, 0).x");
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> SpirvManifest.write(GlslPasses.compile(source, "fixture.comp", List.of()), "fixture.main"));
        assertTrue(e.getMessage().contains("fixture.main"), e.getMessage());
        assertTrue(e.getMessage().contains("binding 3"), e.getMessage());
    }

    @Test
    void aVariantIsBuiltWithItsMacro() throws Exception {
        String source = fixture().replace("const int LEVELS = 6;",
            "const int LEVELS =\n#ifdef AG_WIDE\n9\n#else\n6\n#endif\n;");
        String wide = SpirvManifest.write(GlslPasses.compile(source, "fixture.comp", List.of("AG_WIDE")), "fixture");
        assertTrue(wide.replaceAll("\\s", "").contains("\"default\":9"), wide);
    }

    @Test
    void whatIsNotSpirvIsRefused() {
        assertThrows(IllegalStateException.class,
            () -> SpirvManifest.write(java.nio.ByteBuffer.wrap(new byte[24]), "junk"));
    }

    @Test
    void theHostIsNamedAsSlangNamesIt() {
        assertEquals("linux-x86_64", SlangToolchain.host("Linux", "amd64"));
        assertEquals("windows-x86_64", SlangToolchain.host("Windows 11", "amd64"));
        assertEquals("macos-aarch64", SlangToolchain.host("Mac OS X", "aarch64"));
    }
}
