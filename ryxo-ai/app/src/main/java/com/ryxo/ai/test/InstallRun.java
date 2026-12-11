package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.install.InstallPlan;
import com.ryxo.ai.install.Installer;
import com.ryxo.ai.models.Downloader;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The Setup page's install, without the click: the same InstallPlan.forEdition() the page builds, the same Installer,
 * the same run(). Prints every step with its size first, then runs it when --go is given.
 */
public final class InstallRun {

    public static void main(String[] args) throws Exception {
        String edition = args.length > 0 ? args[0] : "lite";
        Path home = Path.of(args.length > 1 ? args[1] : "/tmp/ryxo-ai-installrun");
        boolean go = java.util.Arrays.asList(args).contains("--go");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        String platform = RuntimeCatalog.platformId();
        InstallPlan plan = InstallPlan.forEdition(edition, platform, false);
        System.out.println("edition " + edition + " on " + platform + ", " + plan.steps().size() + " steps");
        long total = 0;
        for (InstallPlan.Step s : plan.steps()) {
            total += s.bytes;
            System.out.println("  " + s.component + " / " + s.kind + "  " + Util.humanBytes(s.bytes) + " = " + s.bytes
                    + (s.optional ? "  (optional)" : "") + "  " + s.label);
        }
        System.out.println("total " + Util.humanBytes(total) + " = " + total + " bytes in " + home);
        if (!go) { System.out.println("RESULT: plan printed only, pass --go to install"); return; }
        Installer installer = new Installer(plan, AppPaths.root());
        Set<String> declined = new LinkedHashSet<String>();
        long t0 = System.currentTimeMillis();
        Installer.Result r = installer.run(declined,
                (file, done, tot, speed) -> { },
                new Downloader.Control(),
                (step, phase, fraction) -> System.out.println("  " + phase + " " + step.label
                        + " " + Math.round(fraction * 100) + "%"));
        System.out.println("install in " + (System.currentTimeMillis() - t0) + " ms: " + r.summary()
                + (r.error == null ? "" : "  error " + r.error));
        for (String f : r.failed) System.out.println("  FAILED " + f);
        System.out.println("RESULT: " + (r.ok ? "ok" : "not ok"));
    }
}
