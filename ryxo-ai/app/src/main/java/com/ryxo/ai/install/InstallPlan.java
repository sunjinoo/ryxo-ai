package com.ryxo.ai.install;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.editions.EditionRegistry;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelFile;
import com.ryxo.ai.models.ModelSpec;
import com.ryxo.ai.voice.tts.TtsComponent;
import com.ryxo.ai.voice.tts.TtsModelManifest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an edition actually downloads, file by file, with the publisher's own sizes and checksums.
 *
 * The plan is computed from the model catalog, the runtime catalog and the speech manifest, so there is one source of
 * truth for every number the installer shows. Nothing here is estimated: a step's size is the byte count recorded by
 * the publisher, or measured on a file we built ourselves, and a step that cannot be downloaded yet says so instead
 * of pretending to be ready. Every size in the plan is a download size: the bytes fetched from the publisher, not what
 * the same files occupy once they are installed. A figure that means disk is labelled as disk where it is shown.
 */
public final class InstallPlan {

    public static final String COMPONENT_CORE = "core";
    public static final String COMPONENT_IMAGES = "image-generation";
    public static final String COMPONENT_VOICE = "voice-output";

    /** The recognition model an edition installs by default. */
    public static final String DEFAULT_STT_MODEL = "whisper-large-v3-turbo-q5";

    /**
     * The voice runtime is two downloads, both published, both measured here by unpacking the published file again.
     * Part one is portable CPython 3.11.18 with numpy; part two is torch and torchaudio 2.4.1+cpu. They unpack into
     * the same folder, so the engine finds one interpreter with torch already in it.
     */
    public static final String VOICE_BASE = "https://ryxo-ai-voice.surge.sh/";

    public static final long VOICE_PYTHON_PART_BYTES = 102_271_438L;
    public static final String VOICE_PYTHON_PART_SHA = "350ca49cc3aa1cd39380caa5728bf1c40bc7f10385de0e11ffd9a467cc67d7ac";
    public static final long VOICE_PYTHON_PART_UNPACKED = 338_791_141L;

    public static final long VOICE_TORCH_PART_BYTES = 204_604_961L;
    public static final String VOICE_TORCH_PART_SHA = "cf3504eba2d965711d510f56f01cbf94360cd24dd0e74df45d24acfbf4e7fff7";
    public static final long VOICE_TORCH_PART_UNPACKED = 760_832_278L;

    /** The whole voice tree on disk, both parts together: measured, not added up from an estimate. */
    public static final long PORTABLE_PYTHON_BYTES = 1_099_623_419L;

    /**
     * The measured unpacked size of the Lite package that packaging/build-lite.sh builds, which is the application
     * every edition ships: its jar, the jars it needs and its own Java runtime. A measured constant, like the Python
     * tree above, because the application is not something the plan downloads.
     */
    public static final long APP_BYTES = 105_194_549L;

    public static final class Step {
        public final String id;
        public final String component;
        public final String label;
        public final String kind;
        public final long bytes;
        public final String sha256;
        public final String url;
        public final String license;
        public final String dest;
        public final boolean available;
        public final boolean optional;
        public final String note;

        /**
         * What this step occupies once installed. The same as {@link #bytes} for a model file, but not for an archive
         * that unpacks to something larger, which is what the voice runtime is: 307 MB downloaded, 1.1 GB on disk.
         */
        public long installedBytes;

        public Step(String id, String component, String label, String kind, long bytes, String sha256, String url,
             String license, String dest, boolean available, String note) {
            this(id, component, label, kind, bytes, sha256, url, license, dest, available, false, note);
        }

        public Step(String id, String component, String label, String kind, long bytes, String sha256, String url,
             String license, String dest, boolean available, boolean optional, String note) {
            this.id = id;
            this.component = component;
            this.label = label;
            this.kind = kind;
            this.bytes = bytes;
            this.sha256 = sha256;
            this.url = url;
            this.license = license;
            this.dest = dest;
            this.available = available;
            this.optional = optional;
            this.note = note;
            this.installedBytes = bytes;
        }

        /** Say what the step takes on disk when that differs from what it costs to download. */
        public Step installedAs(long installed) {
            this.installedBytes = installed;
            return this;
        }

        public String sizeLabel() { return com.ryxo.ai.core.Util.humanBytes(bytes); }
    }

    private final String edition;
    private final String platform;
    private final List<Step> steps;

    private InstallPlan(String edition, String platform, List<Step> steps) {
        this.edition = edition;
        this.platform = platform;
        this.steps = steps;
    }

    /**
     * The component id a model file is installed under.
     *
     * The installer encrypts each step under its own id, and the id is written into the encrypted header. Anything that
     * opens an installed model again has to ask for it by this name, so the name is built here and nowhere else.
     */
    public static String modelComponentId(ModelFile f) {
        return "engine:" + f.name;
    }

    /** A plan built from explicit steps, used by the self-test and by the first-run wizard's preview. */
    public static InstallPlan of(String editionId, String platform, List<Step> steps) {
        return new InstallPlan(editionId, platform, new ArrayList<Step>(steps));
    }

    public static InstallPlan forEdition(String editionId) {
        return forEdition(editionId, RuntimeCatalog.platformId(), false);
    }

    public static InstallPlan forEdition(String editionId, String platform, boolean vulkan) {
        EditionRegistry registry = EditionRegistry.load(editionId);
        EditionRegistry.Edition edition = registry.byId(editionId);
        if (edition == null) throw new IllegalArgumentException("no such edition: " + editionId);
        ModelCatalog models = ModelCatalog.load();
        RuntimeCatalog runtimes = RuntimeCatalog.load();
        List<Step> steps = new ArrayList<Step>();

        if (edition.components.contains(COMPONENT_CORE)) {
            // The edition names the model level it installs, so the installer, the Models page and BUILD.txt read one
            // truth instead of three rules that can drift. The old rule stays as the fallback for a file that predates
            // the field.
            String level = edition.modelLevel.isEmpty()
                    ? ("lite".equals(editionId) ? "compact" : "large") : edition.modelLevel;
            ModelSpec spec = models.byLevel(level);
            if (spec == null) throw new IllegalStateException("the model catalog has no '" + level + "' engine");
            int shard = 0;
            for (ModelFile f : spec.files) {
                shard++;
                String label = spec.name + (spec.files.size() > 1
                        ? " (shard " + shard + " of " + spec.files.size() + ")" : "");
                steps.add(new Step(modelComponentId(f), COMPONENT_CORE, label, "engine-model", f.bytes, f.sha256,
                        f.url, spec.license, "models/" + spec.id + "/" + f.name, true, ""));
            }
            RuntimeComponent llama = runtimes.forPlatform("llm", platform, vulkan);
            if (llama == null) throw new IllegalStateException("no llama.cpp runtime for " + platform);
            steps.add(runtimeStep(llama, COMPONENT_CORE, "llama-runtime"));
            if (edition.has("stt")) {
                RuntimeComponent stt = runtimes.forPlatform("stt", platform, false);
                if (stt != null) steps.add(runtimeStep(stt, COMPONENT_CORE, "recognition-runtime"));
                RuntimeComponent sttModel = runtimes.byId(DEFAULT_STT_MODEL);
                if (sttModel != null) {
                    steps.add(new Step("stt-model:" + sttModel.id, COMPONENT_CORE, I18n.t("plan.sttModel"),
                            "recognition-model", sttModel.bytes, sttModel.sha256, sttModel.url, sttModel.license,
                            "runtimes/stt-models/" + sttModel.id, !sttModel.sha256.isEmpty(), ""));
                }
            }
        }

        if (edition.components.contains(COMPONENT_IMAGES) || edition.components.contains("image-generation-optional")) {
            boolean optional = !edition.components.contains(COMPONENT_IMAGES);
            RuntimeComponent sd = runtimes.forPlatform("image", platform, false);
            if (sd != null) steps.add(runtimeStep(sd, COMPONENT_IMAGES, "image-runtime", optional));
            RuntimeComponent sdModel = runtimes.byId("sd15-gguf-q8");
            if (sdModel != null) {
                steps.add(new Step("image-model:" + sdModel.id, COMPONENT_IMAGES, I18n.t("plan.imageModel"),
                        "image-model", sdModel.bytes, sdModel.sha256, sdModel.url, sdModel.license,
                        "runtimes/image-models/" + sdModel.id, !sdModel.sha256.isEmpty(), optional, ""));
            }
        }

        if (edition.components.contains(COMPONENT_VOICE)) {
            // The voice's Python and torch parts are Linux builds. On any other platform they were still added to the
            // plan, so a Windows install fetched 292.8 MB of Linux archives it could never run. A step is added only
            // where a build for this platform exists; elsewhere the Voice page says the engine is not there.
            // The platform of the plan, not of the machine building it: a Windows plan must not carry Linux parts.
            boolean voiceRunsHere = platform != null && platform.startsWith("linux");
            if (!voiceRunsHere) {
                Log.info("install", "the Egyptian voice has no build for " + platform
                        + ", so its Python, torch and model files are not in this plan");
            }
            if (voiceRunsHere) {
            steps.add(new Step("voice:python", COMPONENT_VOICE, I18n.t("plan.pythonRuntime"),
                    "voice-runtime", VOICE_PYTHON_PART_BYTES, VOICE_PYTHON_PART_SHA,
                    VOICE_BASE + "voice-python-linux-x64.tar.gz", "Python (PSF), numpy (BSD)",
                    "voice/python/voice-python-linux-x64.tar.gz", true, "")
                    .installedAs(VOICE_PYTHON_PART_UNPACKED));
            steps.add(new Step("voice:torch", COMPONENT_VOICE, I18n.t("plan.voiceTorch"),
                    "voice-runtime", VOICE_TORCH_PART_BYTES, VOICE_TORCH_PART_SHA,
                    VOICE_BASE + "voice-torch-linux-x64.tar.gz", "torch and torchaudio (BSD)",
                    "voice/python/voice-torch-linux-x64.tar.gz", true, "")
                    .installedAs(VOICE_TORCH_PART_UNPACKED));
            TtsModelManifest voice = TtsModelManifest.namaa();
            for (TtsComponent c : voice.components) {
                if (!c.required || c.bytes <= 0) continue;
                steps.add(new Step("voice:" + c.name, COMPONENT_VOICE, I18n.t("plan.voiceModel", "name", c.name), "voice-model",
                        c.bytes, c.sha256, c.url(), voice.license, "voice/model/" + c.name, !c.sha256.isEmpty(), ""));
            }
            }
        }
        return new InstallPlan(editionId, platform, steps);
    }

    private static Step runtimeStep(RuntimeComponent c, String component, String kind) {
        return runtimeStep(c, component, kind, false);
    }

    private static Step runtimeStep(RuntimeComponent c, String component, String kind, boolean optional) {
        String file = c.url;
        int slash = file.lastIndexOf('/');
        if (slash >= 0) file = file.substring(slash + 1);
        return new Step("runtime:" + c.id, component, c.id + " " + c.version, kind, c.bytes, c.sha256, c.url,
                c.license, "runtimes/" + c.id + "/" + c.version + "/" + file, !c.sha256.isEmpty(), optional,
                c.note == null ? "" : c.note);
    }

    public String edition() { return edition; }

    public String platform() { return platform; }

    public List<Step> steps() { return new ArrayList<Step>(steps); }

    public long totalBytes() {
        long t = 0;
        for (Step s : steps) if (!s.optional) t += s.bytes;
        return t;
    }

    /** The optional components, which the user can decline without losing the edition's main capability. */
    public long optionalBytes() {
        long t = 0;
        for (Step s : steps) if (s.optional) t += s.bytes;
        return t;
    }

    public long bytesFor(String component) {
        long t = 0;
        for (Step s : steps) if (s.component.equals(component)) t += s.bytes;
        return t;
    }

    public Map<String, Long> componentTotals() {
        Map<String, Long> m = new LinkedHashMap<String, Long>();
        for (Step s : steps) {
            Long prev = m.get(s.component);
            m.put(s.component, (prev == null ? 0 : prev) + s.bytes);
        }
        return m;
    }

    public boolean complete() {
        for (Step s : steps) if (!s.available) return false;
        return true;
    }

    /** Gigabytes as the product quotes them: decimal, two places. */
    private static String gb(long bytes) {
        return I18n.t("plan.gb", "size", String.format("%.2f", bytes / 1_000_000_000.0));
    }

    /**
     * The bytes the installer can actually fetch today: every required step that has a URL. A step with no
     * distributable is counted apart from this, because a figure the user is asked to agree to has to be a figure the
     * installer will spend.
     */
    public long downloadableBytes() {
        long t = 0;
        for (Step s : steps) if (!s.optional && s.available) t += s.bytes;
        return t;
    }

    /** The required bytes that cannot be downloaded yet, because their step has no distributable. */
    public long pendingBytes() {
        long t = 0;
        for (Step s : steps) if (!s.optional && !s.available) t += s.bytes;
        return t;
    }

    /**
     * The figure an edition card shows, said as what it is: the bytes downloaded. The same components take more room
     * once installed, so a download number is never printed as if it were a disk number.
     */
    public String totalGb() {
        return I18n.t("plan.download", "size", gb(downloadableBytes()));
    }

    /** The part that has no distributable yet, on a line of its own. Empty when every required step can be fetched. */
    public String pendingGb(String edition) {
        return pendingBytes() <= 0 ? "" : I18n.t("plan.pending", "size", gb(pendingBytes()), "edition", edition);
    }

    /**
     * What the fetchable components occupy once installed, which is not what they cost to download when a component
     * arrives as an archive that unpacks to something larger.
     */
    public long installedBytes() {
        long t = 0;
        for (Step s : steps) if (!s.optional && s.available) t += s.installedBytes;
        return t;
    }

    /**
     * The other half of the same story: the installed bytes plus the application, which is what the edition occupies
     * once those components are in place. A figure that cannot be fetched is not folded in here either. The decrypted
     * copy the engine needs while it runs is not counted, because it is deleted at exit.
     */
    public String diskGb() {
        return I18n.t("plan.onDisk", "size", gb(installedBytes() + APP_BYTES));
    }

    /** One line for the installer header: what is required, and what is optional on top. */
    public String summary() {
        long optionalDownloadable = 0;
        for (Step s : steps) if (s.optional && s.available) optionalDownloadable += s.bytes;
        if (optionalDownloadable <= 0) return totalGb();
        return I18n.t("plan.summaryOptional", "size", totalGb(),
                "optional", I18n.t("plan.download", "size", gb(optionalDownloadable)));
    }

    public String table() {
        StringBuilder b = new StringBuilder();
        b.append(edition).append(" on ").append(platform).append('\n');
        String component = null;
        for (Step s : steps) {
            if (!s.component.equals(component)) {
                component = s.component;
                b.append("  ").append(component).append("  ")
                        .append(String.format("%.2f GB", bytesFor(component) / 1_000_000_000.0)).append('\n');
            }
            b.append("    ").append(pad(s.label, 54)).append(pad(s.sizeLabel(), 11))
                    .append(s.optional ? "optional  " : "")
                    .append(s.available ? "" : "(not downloadable yet)").append('\n');
        }
        b.append("  total ").append(summary()).append('\n');
        return b.toString();
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s == null ? "" : s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }
}
