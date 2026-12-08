package com.ryxo.ai.install;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.engine.RuntimeCatalog;

/** Prints the real install size of every edition, file by file. Run with no arguments. */
public final class SizeReport {

    public static void main(String[] args) throws Exception {
        AppPaths.init(java.nio.file.Files.createTempDirectory("ryxo-sizes-"));
        String platform = args.length > 0 ? args[0] : RuntimeCatalog.platformId();
        for (String edition : new String[] {"lite", "max", "infinity"}) {
            InstallPlan plan = InstallPlan.forEdition(edition, platform, false);
            System.out.print(plan.table());
            System.out.println();
        }
    }
}
