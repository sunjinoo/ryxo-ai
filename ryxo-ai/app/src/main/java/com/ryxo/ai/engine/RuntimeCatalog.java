package com.ryxo.ai.engine;

import com.ryxo.ai.core.Json;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The runtime and speech-model components recorded in /runtimes.json. */
public final class RuntimeCatalog {
    private final List<RuntimeComponent> components = new ArrayList<RuntimeComponent>();
    private final List<RuntimeComponent> sttModels = new ArrayList<RuntimeComponent>();
    private final List<RuntimeComponent> imageModels = new ArrayList<RuntimeComponent>();
    private final List<RuntimeComponent> voiceRuntimes = new ArrayList<RuntimeComponent>();
    private final List<RuntimeComponent> voiceModels = new ArrayList<RuntimeComponent>();
    private final String verifiedOn;

    private RuntimeCatalog(String verifiedOn) { this.verifiedOn = verifiedOn; }

    public static RuntimeCatalog load() {
        try (InputStream in = RuntimeCatalog.class.getResourceAsStream("/runtimes.json")) {
            if (in == null) throw new IllegalStateException("runtimes.json missing from resources");
            Map<String, Object> root = Json.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            RuntimeCatalog c = new RuntimeCatalog(Json.str(root.get("verified_on"), ""));
            for (Object o : Json.arr(root.get("components"))) c.components.add(RuntimeComponent.from(Json.obj(o)));
            for (Object o : Json.arr(root.get("stt_models"))) c.sttModels.add(RuntimeComponent.from(Json.obj(o)));
            for (Object o : Json.arr(root.get("image_models"))) c.imageModels.add(RuntimeComponent.from(Json.obj(o)));
            for (Object o : Json.arr(root.get("voice_runtimes"))) c.voiceRuntimes.add(RuntimeComponent.from(Json.obj(o)));
            for (Object o : Json.arr(root.get("voice_models"))) c.voiceModels.add(RuntimeComponent.from(Json.obj(o)));
            return c;
        } catch (Exception e) {
            throw new IllegalStateException("cannot read runtimes.json: " + e.getMessage(), e);
        }
    }

    public String verifiedOn() { return verifiedOn; }
    public List<RuntimeComponent> components() { return new ArrayList<RuntimeComponent>(components); }
    public List<RuntimeComponent> sttModels() { return new ArrayList<RuntimeComponent>(sttModels); }
    public List<RuntimeComponent> imageModels() { return new ArrayList<RuntimeComponent>(imageModels); }
    public List<RuntimeComponent> voiceModels() { return new ArrayList<RuntimeComponent>(voiceModels); }

    /** The speech runtime for this machine, or null when this platform has no build recorded. */
    public RuntimeComponent voiceRuntime(String platform) {
        for (RuntimeComponent c : voiceRuntimes) if (c.platform.equals(platform)) return c;
        return null;
    }

    public RuntimeComponent voiceModel(String id) {
        for (RuntimeComponent c : voiceModels) if (c.id.equals(id)) return c;
        return null;
    }

    public RuntimeComponent byId(String id) {
        for (RuntimeComponent c : components) if (c.id.equals(id)) return c;
        for (RuntimeComponent c : sttModels) if (c.id.equals(id)) return c;
        for (RuntimeComponent c : imageModels) if (c.id.equals(id)) return c;
        for (RuntimeComponent c : voiceRuntimes) if (c.id.equals(id)) return c;
        for (RuntimeComponent c : voiceModels) if (c.id.equals(id)) return c;
        return null;
    }

    /** The runtime for this machine and kind ("llm" or "stt"), or null when this platform has no build recorded. */
    public RuntimeComponent forPlatform(String kind, String platform, boolean vulkan) {
        RuntimeComponent fallback = null;
        for (RuntimeComponent c : components) {
            if (!c.kind.equals(kind)) continue;
            if (!c.platform.equals(platform)) continue;
            if (c.platform.contains("vulkan") && !vulkan) continue;
            if (c.platform.contains("vulkan")) return c;
            fallback = c;
        }
        return fallback;
    }

    public static String platformId() {
        String os = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();
        String a = arch.contains("aarch64") || arch.contains("arm") ? "arm64" : "x64";
        if (os.contains("win")) return "windows-" + a;
        if (os.contains("mac")) return "macos-" + a;
        return "linux-" + a;
    }
}
