import com.ryxo.ai.core.I18n;
import com.ryxo.ai.ui.App;
import com.ryxo.ai.ui.Page;
import com.ryxo.ai.ui.Pages;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/** Names and roles of every control on every page in this build, and a list of the ones with no name. */
public final class A11ySweep {
    private static final String[] PAGES = {
        "ChatPage", "VoicePage", "MemoryPage", "SetupPage", "DocumentsPage", "KnowledgePage", "CodingPage",
        "WorkflowsPage", "ExtensionsPage", "ImagesPage", "PermissionsPage", "NotificationsPage", "ModelsPage"
    };

    public static void main(String[] a) throws Exception {
        Path home = Path.of(a.length > 0 ? a[0] : "/tmp/prove/sweep");
        Files.createDirectories(home);
        App.boot(new String[]{home.toString()});
        I18n.load("en");
        Path doc = home.resolve("sample.txt");
        Files.writeString(doc, "An invoice list for December.\n");
        try { App.documents.importFile(doc); } catch (Exception e) { System.out.println("no sample document: " + e); }
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            List<String> unnamed = new ArrayList<String>();
            int named = 0;
            try {
                for (String name : PAGES) {
                    Page page = Pages.create("com.ryxo.ai.ui." + name);
                    if (page == null) { System.out.println("=== " + name + ": not in this build"); continue; }
                    Region root = Pages.node(page);
                    List<String> lines = new ArrayList<String>();
                    walk(root, name, lines, unnamed);
                    named += lines.size();
                    System.out.println("=== " + name + " (" + lines.size() + " named controls)");
                    for (String l : lines) System.out.println("  " + l);
                }
            } catch (Throwable t) {
                t.printStackTrace();
            } finally {
                System.out.println();
                System.out.println("controls with a name: " + named);
                System.out.println("controls with NO name: " + unnamed.size());
                for (String u : unnamed) System.out.println("  UNNAMED " + u);
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void walk(Node n, String page, List<String> out, List<String> unnamed) {
        String cls = n.getClass().getSimpleName();
        boolean control = cls.contains("Button") || cls.contains("CheckBox") || cls.contains("ComboBox")
                || cls.contains("TextField") || cls.contains("Slider") || cls.contains("ListView")
                || cls.contains("Spinner") || cls.contains("TextArea");
        if (control) {
            String role = n.getAccessibleRole() == null ? "-" : n.getAccessibleRole().name();
            String name = n.getAccessibleText();
            if (name == null && n instanceof Labeled l) name = l.getText();
            if (name == null || name.isBlank()) unnamed.add(page + " " + cls + " role=" + role);
            else out.add(cls + " role=" + role + " name=" + name.trim());
        }
        if (n instanceof ScrollPane sp && sp.getContent() != null) walk(sp.getContent(), page, out, unnamed);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) walk(c, page, out, unnamed);
    }
}
