package dev.afterglow.passbuild;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Copy;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskProvider;

/**
 * Builds Afterglow's native passes: src/main/passes/**.slang with a pinned slangc and **.comp with shaderc, to
 * SPIR-V, then a manifest for each read back from the SPIR-V. The jar gets build/passes as assets/afterglow/passes.
 *
 *   fetchSlang         download the pinned slangc, check its hash, unpack it into Gradle's cache
 *   compileSlang       src/main/passes/**.slang  -> build/passes-spv/slang
 *   compilePassGlsl    src/main/passes/**.comp   -> build/passes-spv/glsl
 *   passManifests      both                      -> build/passes (.spv, .json, index.json)
 *   validateSpirv      spirv-val on every module, when the machine has spirv-val (required with -PrequireVulkan)
 *   syncPassFixtures   write the manifests core's tests read into core/src/test/resources/passfixtures
 *   checkPassFixtures  fail when those checked-in manifests are not what the build makes now
 */
public class PassesPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        File root = project.getProjectDir();
        File passes = new File(root, "src/main/passes");
        File fixtures = new File(root, "src/passfixtures");
        var build = project.getLayout().getBuildDirectory();
        SlangToolchain slang = SlangToolchain.read(new File(root, "gradle/slang.versions"),
            project.getGradle().getGradleUserHomeDir());

        TaskProvider<FetchSlang> fetchSlang = project.getTasks().register("fetchSlang", FetchSlang.class, t -> {
            t.setGroup("passes");
            t.getVersionsFile().set(new File(root, "gradle/slang.versions"));
            t.getGradleUserHome().set(project.getGradle().getGradleUserHomeDir().getAbsolutePath());
            t.getMarker().set(new File(slang.home(), ".afterglow-verified"));
        });

        TaskProvider<?> fixtureManifests = passTasks(project, "Fixture", fixtures, passes,
            build.dir("passfixtures-spv"), build.dir("passfixtures"), slang, fetchSlang, null);
        // -PwithGlslHistogram: the GLSL copy of the exposure histogram ships too, as its "glsl" build, for measuring
        // one language against the other in the game (-Dafterglow.exposureGlsl=true runs it).
        boolean withGlslHistogram = project.hasProperty("withGlslHistogram");
        TaskProvider<Sync> glslHistogram = project.getTasks().register("glslHistogramPass", Sync.class, t -> {
            t.setGroup("passes");
            t.into(build.dir("passes-spv/extra"));
            if (withGlslHistogram) {
                t.dependsOn("compileFixturePassGlsl");
                t.from(build.file("passfixtures-spv/glsl/histogram/main.spv"), spec -> {
                    spec.into("exposure");
                    spec.rename(name -> "histogram.glsl.spv");
                });
            }
        });
        TaskProvider<?> manifests = passTasks(project, "", passes, passes, build.dir("passes-spv"), build.dir("passes"),
            slang, fetchSlang, glslHistogram);

        TaskProvider<ValidateSpirv> validate = project.getTasks().register("validateSpirv", ValidateSpirv.class, t -> {
            t.setGroup("passes");
            t.dependsOn(manifests);
            t.getModules().set(build.dir("passes"));
            t.getStamp().set(build.file("tmp/validateSpirv.txt"));
            t.getRequired().set(project.getProviders().gradleProperty("requireVulkan").isPresent());
        });

        File checkedIn = new File(root, "core/src/test/resources/passfixtures");
        project.getTasks().register("syncPassFixtures", PassFixtures.class, t -> {
            t.setGroup("passes");
            t.dependsOn(manifests, fixtureManifests);
            t.getShipped().set(build.dir("passes"));
            t.getFixtures().set(build.dir("passfixtures"));
            t.getCheckedIn().set(checkedIn.getAbsolutePath());
            t.getWrite().set(true);
            t.getOutputs().upToDateWhen(task -> false);
        });
        TaskProvider<PassFixtures> check = project.getTasks().register("checkPassFixtures", PassFixtures.class, t -> {
            t.setGroup("passes");
            t.dependsOn(manifests, fixtureManifests);
            t.mustRunAfter("syncPassFixtures");
            t.getShipped().set(build.dir("passes"));
            t.getFixtures().set(build.dir("passfixtures"));
            t.getCheckedIn().set(checkedIn.getAbsolutePath());
            t.getWrite().set(false);
            t.getOutputs().upToDateWhen(task -> false);
        });

        project.getPluginManager().withPlugin("java", applied -> {
            project.getTasks().named("processResources", Copy.class, t -> {
                t.dependsOn(manifests);
                t.from(build.dir("passes"), spec -> spec.into("assets/afterglow/passes"));
            });
            project.getTasks().named("check", t -> t.dependsOn(check, validate));
        });
        // core's tests read the checked-in manifests: a sync in the same build must come first.
        project.getSubprojects().forEach(sub -> sub.getTasks().configureEach(t -> {
            if (t.getName().equals("processTestResources")) {
                t.mustRunAfter(project.getTasks().named("syncPassFixtures"));
            }
        }));
    }

    /** The three tasks that turn one folder of pass sources into SPIR-V and manifests. kind is "" or "Fixture". */
    private static TaskProvider<?> passTasks(Project project, String kind, File sources, File includes,
                                             org.gradle.api.provider.Provider<org.gradle.api.file.Directory> spv,
                                             org.gradle.api.provider.Provider<org.gradle.api.file.Directory> out,
                                             SlangToolchain slang, TaskProvider<FetchSlang> fetchSlang,
                                             TaskProvider<Sync> extra) {
        File config = new File(sources, "passes.properties");
        TaskProvider<CompileSlang> compileSlang = project.getTasks().register("compile" + kind + "Slang",
            CompileSlang.class, t -> {
                t.setGroup("passes");
                t.dependsOn(fetchSlang);
                t.getConfig().set(config);
                t.getSources().from(project.fileTree(sources, tree -> tree.include("**/*.slang")),
                    project.fileTree(includes, tree -> tree.include("**/*.slang")));
                t.getSourceDir().set(sources.getAbsolutePath());
                t.getIncludeDir().set(includes.getAbsolutePath());
                t.getSlangVersion().set(slang.version());
                t.getSlangc().set(slang.slangc().getAbsolutePath());
                t.getOut().set(spv.map(d -> d.dir("slang")));
            });
        TaskProvider<JavaExec> compileGlsl = project.getTasks().register("compile" + kind + "PassGlsl",
            JavaExec.class, t -> {
                t.setGroup("passes");
                t.classpath(toolClasspath());
                t.getMainClass().set(PassTool.class.getName());
                t.getInputs().file(config).withPathSensitivity(PathSensitivity.RELATIVE);
                t.getInputs().files(project.fileTree(sources, tree -> tree.include("**/*.comp", "**/*.glsl")))
                    .withPathSensitivity(PathSensitivity.RELATIVE);
                t.getOutputs().dir(spv.map(d -> d.dir("glsl")));
                t.args("glsl", config.getAbsolutePath(), sources.getAbsolutePath(),
                    spv.get().dir("glsl").getAsFile().getAbsolutePath());
            });
        return project.getTasks().register(kind.isEmpty() ? "passManifests" : "passFixtureManifests",
            JavaExec.class, t -> {
                t.setGroup("passes");
                t.dependsOn(compileSlang, compileGlsl);
                t.classpath(toolClasspath());
                t.getMainClass().set(PassTool.class.getName());
                t.getInputs().dir(spv.map(d -> d.dir("slang")));
                t.getInputs().dir(spv.map(d -> d.dir("glsl")));
                t.getOutputs().dir(out);
                t.args("manifests", out.get().getAsFile().getAbsolutePath(),
                    spv.get().dir("glsl").getAsFile().getAbsolutePath(),
                    spv.get().dir("slang").getAsFile().getAbsolutePath());
                if (extra != null) {
                    t.dependsOn(extra);
                    t.getInputs().files(project.fileTree(spv.map(d -> d.dir("extra"))))
                        .withPathSensitivity(PathSensitivity.RELATIVE);
                    t.args(spv.get().dir("extra").getAsFile().getAbsolutePath());
                }
            });
    }

    /** buildSrc's own classes and libraries (LWJGL with its natives, Gson), for the JVM PassTool runs in. */
    private static List<File> toolClasspath() {
        if (!(PassesPlugin.class.getClassLoader() instanceof URLClassLoader loader)) {
            throw new GradleException("cannot find buildSrc's classpath to run the pass tool with");
        }
        List<File> files = new ArrayList<>();
        for (URL url : loader.getURLs()) {
            try {
                files.add(new File(url.toURI()));
            } catch (URISyntaxException e) {
                throw new GradleException("cannot read buildSrc's classpath: " + url);
            }
        }
        return files;
    }

    public abstract static class FetchSlang extends DefaultTask {
        @InputFile
        @PathSensitive(PathSensitivity.NONE)
        public abstract RegularFileProperty getVersionsFile();

        @Internal
        public abstract Property<String> getGradleUserHome();

        @OutputFile
        public abstract RegularFileProperty getMarker();

        @TaskAction
        public void fetch() {
            try {
                SlangToolchain slang = SlangToolchain.read(getVersionsFile().get().getAsFile(),
                    new File(getGradleUserHome().get()));
                slang.fetch();
                getLogger().info("Slang {} is at {}", slang.version(), slang.home());
            } catch (IllegalStateException | IOException e) {
                throw new GradleException(e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GradleException("interrupted while fetching Slang");
            }
        }
    }

    public abstract static class CompileSlang extends DefaultTask {
        @InputFile
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract RegularFileProperty getConfig();

        @InputFiles
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract ConfigurableFileCollection getSources();

        @Internal
        public abstract Property<String> getSourceDir();

        @Internal
        public abstract Property<String> getIncludeDir();

        @Input
        public abstract Property<String> getSlangVersion();

        @Internal
        public abstract Property<String> getSlangc();

        @OutputDirectory
        public abstract DirectoryProperty getOut();

        @TaskAction
        public void compile() throws IOException, InterruptedException {
            Path out = getOut().get().getAsFile().toPath();
            deleteTree(out);
            Files.createDirectories(out);
            File config = getConfig().get().getAsFile();
            for (PassesConfig.Entry entry : PassesConfig.parse(config)) {
                if (!entry.slang()) {
                    continue;
                }
                File source = new File(getSourceDir().get(), entry.source());
                if (!source.isFile()) {
                    throw new GradleException(config.getName() + ": " + entry.pass() + "." + entry.entry() + " names "
                        + entry.source() + ", which is not under " + getSourceDir().get());
                }
                List<String> builds = new ArrayList<>(List.of(""));
                builds.addAll(entry.variants());
                for (String variant : builds) {
                    Path file = out.resolve(entry.pass()).resolve(entry.fileName(variant) + ".spv");
                    Files.createDirectories(file.getParent());
                    List<String> command = new ArrayList<>(List.of(getSlangc().get(), source.getAbsolutePath(),
                        "-target", "spirv", "-profile", "spirv_1_5", "-stage", "compute", "-entry", entry.entry(),
                        "-I", getIncludeDir().get(), entry.exact() ? "-O0" : "-O2", "-o", file.toString()));
                    if (!variant.isEmpty()) {
                        command.add("-D");
                        command.add(PassesConfig.Entry.macro(variant) + "=1");
                        // A variant is there to use what the profile does not promise; core's PassFixturesTest
                        // checks that the base build needs none of it.
                        command.add("-warnings-disable");
                        command.add("41012");
                    }
                    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
                    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                    if (process.waitFor() != 0 || !Files.isRegularFile(file)) {
                        throw new GradleException(entry.source() + " (" + entry.pass() + "." + entry.entry()
                            + (variant.isEmpty() ? "" : ", variant " + variant) + ") does not compile:\n" + output);
                    }
                    if (!output.isEmpty()) {
                        getLogger().warn("{}: {}", entry.source(), output);
                    }
                }
            }
        }
    }

    public abstract static class ValidateSpirv extends DefaultTask {
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getModules();

        @OutputFile
        public abstract RegularFileProperty getStamp();

        /** -PrequireVulkan: no spirv-val on PATH fails the task instead of skipping it (CI sets it). */
        @Input
        public abstract Property<Boolean> getRequired();

        @TaskAction
        public void validate() throws IOException, InterruptedException {
            File tool = onPath(System.getProperty("os.name", "").toLowerCase().contains("win") ? "spirv-val.exe"
                : "spirv-val");
            Path stamp = getStamp().get().getAsFile().toPath();
            Files.createDirectories(stamp.getParent());
            if (tool == null && getRequired().get()) {
                throw new GradleException("validateSpirv: -PrequireVulkan is set but there is no spirv-val on PATH"
                    + " (it comes with spirv-tools or the Vulkan SDK)");
            }
            if (tool == null) {
                // Slang's release has no spirv-val. Without one on PATH the modules go unchecked here.
                getLogger().lifecycle("validateSpirv: skipped, there is no spirv-val on PATH");
                Files.writeString(stamp, "skipped\n");
                return;
            }
            List<Path> modules;
            try (Stream<Path> walk = Files.walk(getModules().get().getAsFile().toPath())) {
                modules = walk.filter(p -> p.toString().endsWith(".spv")).sorted().toList();
            }
            for (Path module : modules) {
                Process process = new ProcessBuilder(tool.getAbsolutePath(), "--target-env", "vulkan1.2",
                    module.toString()).redirectErrorStream(true).start();
                String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                if (process.waitFor() != 0) {
                    throw new GradleException(module.getFileName() + " is not valid SPIR-V for Vulkan 1.2:\n" + output);
                }
            }
            Files.writeString(stamp, modules.size() + " modules\n");
        }

        private static File onPath(String name) {
            for (String dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
                File file = new File(dir, name);
                if (!dir.isEmpty() && file.isFile() && file.canExecute()) {
                    return file;
                }
            }
            return null;
        }
    }

    /**
     * The manifests core's tests read, checked in under core/src/test/resources/passfixtures: the fixture in both
     * languages as fixture.slang.json and fixture.comp.json, the GLSL copy of the exposure histogram as
     * histogram.comp.json, and every shipped pass's manifest under passes/.
     */
    public abstract static class PassFixtures extends DefaultTask {
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getShipped();

        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getFixtures();

        @Internal
        public abstract Property<String> getCheckedIn();

        @Input
        public abstract Property<Boolean> getWrite();

        @TaskAction
        public void run() throws IOException {
            Map<String, String> wanted = new TreeMap<>();
            Path fixtures = getFixtures().get().getAsFile().toPath();
            wanted.put("fixture.slang.json", read(fixtures.resolve("fixture/fixture.json")));
            wanted.put("fixture.comp.json", read(fixtures.resolve("fixture/main.json")));
            wanted.put("histogram.comp.json", read(fixtures.resolve("histogram/main.json")));
            Path shipped = getShipped().get().getAsFile().toPath();
            try (Stream<Path> walk = Files.walk(shipped)) {
                for (Path p : walk.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                    // The "glsl" build of -PwithGlslHistogram is for measuring, not part of what is checked in.
                    if (!p.getParent().equals(shipped) && !p.getFileName().toString().endsWith(".glsl.json")) {
                        wanted.put("passes/" + shipped.relativize(p).toString().replace('\\', '/'), read(p));
                    }
                }
            }
            Path checkedIn = Path.of(getCheckedIn().get());
            Map<String, String> found = new TreeMap<>();
            if (Files.isDirectory(checkedIn)) {
                try (Stream<Path> walk = Files.walk(checkedIn)) {
                    for (Path p : walk.filter(Files::isRegularFile).toList()) {
                        found.put(checkedIn.relativize(p).toString().replace('\\', '/'), read(p));
                    }
                }
            }
            if (getWrite().get()) {
                for (String name : found.keySet()) {
                    if (!wanted.containsKey(name)) {
                        Files.delete(checkedIn.resolve(name));
                    }
                }
                for (Map.Entry<String, String> e : wanted.entrySet()) {
                    Path file = checkedIn.resolve(e.getKey());
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
                }
                return;
            }
            List<String> wrong = new ArrayList<>();
            for (Map.Entry<String, String> e : wanted.entrySet()) {
                String have = found.get(e.getKey());
                if (have == null) {
                    wrong.add(e.getKey() + " is missing");
                } else if (!have.equals(e.getValue())) {
                    wrong.add(e.getKey() + " differs from what the build makes now");
                }
            }
            for (String name : found.keySet()) {
                if (!wanted.containsKey(name)) {
                    wrong.add(name + " is no longer built");
                }
            }
            if (!wrong.isEmpty()) {
                throw new GradleException("The pass manifests checked in under core/src/test/resources/passfixtures "
                    + "are stale:\n  " + String.join("\n  ", wrong) + "\nRun ./gradlew syncPassFixtures and commit "
                    + "the result.");
            }
        }

        private static String read(Path file) throws IOException {
            if (!Files.isRegularFile(file)) {
                throw new GradleException("the build made no " + file);
            }
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }
}
