package com.ryxo.ai.install;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * What the setup starts with switched off: every optional component.
 *
 * The setup screen promises that it "downloads only what you agree to", and the optional image component is 1.78 GB -
 * larger than the whole application. Ticked by default, that sentence was false, and a person who never looked at the
 * box still paid for the download. Both the wizard and the Setup page take their starting choice from here, so the two
 * screens cannot drift apart, and a component is included only after someone ticks it.
 */
public final class SetupDefaults {

    private SetupDefaults() {}

    /** The components that begin declined: all of the optional ones, in the order the plan lists them. */
    public static Set<String> initiallyDeclined(InstallPlan plan) {
        Set<String> out = new LinkedHashSet<String>();
        if (plan == null) return out;
        for (InstallPlan.Step s : plan.steps()) {
            if (s.optional) out.add(s.component);
        }
        return out;
    }

    /** The bytes a declined set keeps out of the download. */
    public static long declinedBytes(InstallPlan plan, Set<String> declined) {
        long total = 0;
        if (plan == null || declined == null) return 0;
        for (InstallPlan.Step s : plan.steps()) {
            if (s.optional && declined.contains(s.component)) total += s.bytes;
        }
        return total;
    }
}
