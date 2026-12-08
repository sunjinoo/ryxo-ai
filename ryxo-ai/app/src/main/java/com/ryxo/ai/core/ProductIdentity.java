package com.ryxo.ai.core;

import com.ryxo.ai.editions.EditionRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * What this build is: one answer, asked by the sidebar, the window title and the status bar.
 *
 * <p>The edition belongs to the build, not to a person. A signed record that ships with the build says which product
 * and which edition it is, and an installed copy reads that instead of being told. The record does not exist yet, so
 * this reads it when it is there, and otherwise says plainly that it is not there and where the answer did come from.
 * It never presents the fallback as the build's own statement, and it never lets two parts of the window disagree.
 */
public final class ProductIdentity {

    public enum Source { RECORD, FALLBACK }

    /** The file a signed build carries. */
    public static final String RECORD_NAME = "build-identity.json";

    public final String product;
    public final String editionId;
    public final String editionName;
    public final Source source;
    /** Where the record was looked for, whether or not it was found. */
    public final Path recordPath;
    /** The key of the sentence that says where this answer came from. Shown to the user, not hidden in a log. */
    public final String noteKey;

    private ProductIdentity(String product, String editionId, String editionName, Source source, Path recordPath,
                            String noteKey) {
        this.product = product;
        this.editionId = editionId;
        this.editionName = editionName;
        this.source = source;
        this.recordPath = recordPath;
        this.noteKey = noteKey;
    }

    /**
     * Reads the build record under {@code root}. Without a usable record the answer is the edition the application is
     * actually running as, marked as coming from the settings rather than from the build.
     */
    public static ProductIdentity read(Path root, EditionRegistry editions) {
        String running = editions == null ? "" : editions.activeId();
        String runningName = editions == null ? running : editions.nameOf(running);
        Path record = root == null ? null : root.resolve(RECORD_NAME);
        if (record != null && Files.isRegularFile(record)) {
            try {
                Map<String, Object> o = Json.parseObject(Util.readText(record));
                String product = Json.str(o.get("product"), "");
                String edition = Json.str(o.get("edition"), "");
                boolean signed = !Json.str(o.get("signature"), "").isEmpty();
                boolean known = editions != null && editions.known(edition);
                if (!product.isEmpty() && !edition.isEmpty() && known) {
                    return new ProductIdentity(product, edition, editions.nameOf(edition), Source.RECORD, record,
                            signed ? "identity.fromRecord" : "identity.unsignedRecord");
                }
                if (!product.isEmpty() && !edition.isEmpty() && editions == null) {
                    return new ProductIdentity(product, edition, edition, Source.RECORD, record,
                            signed ? "identity.fromRecord" : "identity.unsignedRecord");
                }
                // A record that names an edition this build does not have is not trusted to describe the build.
                return new ProductIdentity("RYXO AI", running, runningName, Source.FALLBACK, record,
                        "identity.unknownRecord");
            } catch (Exception e) {
                Log.warn("identity", "build record unreadable: " + e.getMessage());
                return new ProductIdentity("RYXO AI", running, runningName, Source.FALLBACK, record,
                        "identity.unreadableRecord");
            }
        }
        return new ProductIdentity("RYXO AI", running, runningName, Source.FALLBACK, record, "identity.noRecord");
    }

    /** For tests and for the window: an identity built from a known answer. */
    public static ProductIdentity of(String product, String editionId, String editionName, Source source) {
        return new ProductIdentity(product, editionId, editionName, source, null,
                source == Source.RECORD ? "identity.fromRecord" : "identity.noRecord");
    }
}
