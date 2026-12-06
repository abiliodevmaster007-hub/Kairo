package dev.kairo.xml;

import dev.kairo.ir.IRDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

final class XmlHotReloaderTest {

    @Test
    void reloadsAndNotifiesOnFragmentChange() {
        XmlHotReloader reloader = new XmlHotReloader();
        List<IRDocument> reloads = new ArrayList<>();
        reloader.setReloadListener(reloads::add);

        String xml1 = "<kairo><Column id=\"c1\"><Text value=\"Hello\"/></Column></kairo>";
        String xml2 = "<kairo><Column id=\"c1\"><Text value=\"Updated\"/></Column></kairo>";

        IRDocument doc1 = reloader.reload("home.xml", xml1);
        assertThat(doc1).isNotNull();
        assertThat(doc1.diagnostics().hasErrors()).isFalse();
        assertThat(reloads).hasSize(1);

        // Same source should not trigger reload
        IRDocument cached = reloader.reload("home.xml", xml1);
        assertThat(cached).isNull();
        assertThat(reloads).hasSize(1);

        // Updated source triggers reload
        IRDocument doc2 = reloader.reload("home.xml", xml2);
        assertThat(doc2).isNotNull();
        assertThat(doc2.diagnostics().hasErrors()).isFalse();
        assertThat(reloads).hasSize(2);
    }

    @Test
    void preservesLastValidDocumentOnSyntaxErrorAndRecoversOnFix() {
        XmlHotReloader reloader = new XmlHotReloader();
        List<IRDocument> applied = new ArrayList<>();
        List<XmlHotReloader.ReloadFailure> failures = new ArrayList<>();
        reloader.setReloadListener(applied::add);
        reloader.setErrorListener(failures::add);

        String validXml = "<Screen id=\"root\"><Text id=\"t1\" value=\"OK\"/></Screen>";
        String brokenXml = "<Screen id=\"root\"><Text id=\"t1\" value=\"Oops\"";

        IRDocument doc1 = reloader.reload("login.xml", validXml);
        assertThat(doc1.diagnostics().hasErrors()).isFalse();
        assertThat(reloader.lastValidDocument("login.xml")).isSameAs(doc1);
        assertThat(applied).hasSize(1);

        IRDocument brokenDoc = reloader.reload("login.xml", brokenXml);
        assertThat(brokenDoc.diagnostics().hasErrors()).isTrue();
        assertThat(applied).hasSize(1);
        assertThat(failures).hasSize(1);
        assertThat(reloader.lastValidDocument("login.xml")).isSameAs(doc1);
        assertThat(reloader.lastDiagnostics("login.xml").hasErrors()).isTrue();
        assertThat(reloader.metrics().errorsRejected()).isEqualTo(1L);

        // Reverting back to the original valid XML must re-trigger cleanly (not falsely cached!)
        IRDocument recovered = reloader.reload("login.xml", validXml);
        assertThat(recovered).isNotNull();
        assertThat(recovered.diagnostics().hasErrors()).isFalse();
        assertThat(applied).hasSize(2);
        assertThat(reloader.lastDiagnostics("login.xml")).isNull();
    }

    @Test
    void watchesDirectoryChangesForXmlAndKcssFiles(@TempDir Path tempDir) throws IOException {
        Path fragmentsDir = tempDir.resolve("fragments");
        Files.createDirectories(fragmentsDir);
        Path taskXml = fragmentsDir.resolve("tasks.xml");
        Path appCss = tempDir.resolve("app.kcss");

        Files.write(taskXml, "<Fragment id=\"f\"><Text id=\"lbl\" value=\"V1\"/></Fragment>".getBytes(StandardCharsets.UTF_8));
        Files.write(appCss, ".title { color: #FFFFFF; }".getBytes(StandardCharsets.UTF_8));

        XmlHotReloader reloader = new XmlHotReloader();
        List<XmlHotReloader.ReloadEvent> events = new ArrayList<>();
        reloader.addEventListener(events::add);

        XmlDirectoryWatcher watcher = new XmlDirectoryWatcher(tempDir, reloader);
        int baselineFiles = watcher.primeBaseline();
        assertThat(baselineFiles).isEqualTo(2);
        events.clear();

        // No edits -> scanOnce finds 0 changes
        assertThat(watcher.scanOnce()).isZero();
        assertThat(events).isEmpty();

        // Edit both XML and KCSS on disk
        Files.write(taskXml, "<Fragment id=\"f\"><Text id=\"lbl\" value=\"V2\"/></Fragment>".getBytes(StandardCharsets.UTF_8));
        Files.write(appCss, ".title { color: #22C55E; }".getBytes(StandardCharsets.UTF_8));

        int updated = watcher.scanOnce();
        assertThat(updated).isEqualTo(2);
        assertThat(events).extracting(XmlHotReloader.ReloadEvent::fileName)
                .containsExactlyInAnyOrder("fragments/tasks.xml", "app.kcss");
        assertThat(reloader.metrics().cssReloadsApplied()).isGreaterThanOrEqualTo(2L);
    }

    @Test
    void detectsDeletionsRenamesNewSubdirectoriesAndRootRecreation(@TempDir Path tempDir) throws IOException {
        Path resRoot = tempDir.resolve("res-kairo");
        Files.createDirectories(resRoot);
        Path mainXml = resRoot.resolve("main.xml");
        Files.write(mainXml, "<Screen id=\"main\"><Text id=\"t\" value=\"A\"/></Screen>".getBytes(StandardCharsets.UTF_8));

        XmlHotReloader reloader = new XmlHotReloader();
        List<XmlHotReloader.ReloadEvent> reloaded = new ArrayList<>();
        List<XmlHotReloader.DeleteEvent> deleted = new ArrayList<>();
        reloader.addEventListener(reloaded::add);
        reloader.addDeleteListener(deleted::add);

        XmlDirectoryWatcher watcher = new XmlDirectoryWatcher(resRoot, reloader, 20L);
        assertThat(watcher.primeBaseline()).isEqualTo(1);
        assertThat(watcher.snapshotTrackedFiles()).containsKey("main.xml");

        // Create nested subdirectory and rename main.xml -> renamed.xml
        Path subDir = resRoot.resolve("screens/nested");
        Files.createDirectories(subDir);
        Path nestedXml = subDir.resolve("profile.xml");
        Files.write(nestedXml, "<Fragment id=\"prof\"><Text id=\"p\" value=\"Prof\"/></Fragment>".getBytes(StandardCharsets.UTF_8));
        Path renamedXml = resRoot.resolve("renamed.xml");
        Files.move(mainXml, renamedXml);

        int changes = watcher.scanOnce();
        assertThat(changes).isGreaterThanOrEqualTo(3);
        assertThat(reloaded).extracting(XmlHotReloader.ReloadEvent::fileName)
                .contains("screens/nested/profile.xml", "renamed.xml");
        assertThat(deleted).extracting(XmlHotReloader.DeleteEvent::fileName)
                .contains("main.xml");
        assertThat(watcher.snapshotTrackedFiles())
                .doesNotContainKey("main.xml")
                .containsKeys("renamed.xml", "screens/nested/profile.xml");

        // Delete and recreate watch root directory
        deleted.clear();
        reloaded.clear();
        Files.deleteIfExists(nestedXml);
        Files.deleteIfExists(subDir);
        Files.deleteIfExists(resRoot.resolve("screens"));
        Files.deleteIfExists(renamedXml);
        Files.deleteIfExists(resRoot);

        assertThat(watcher.scanOnce()).isGreaterThanOrEqualTo(2);
        assertThat(deleted).extracting(XmlHotReloader.DeleteEvent::fileName)
                .contains("renamed.xml", "screens/nested/profile.xml");

        Files.createDirectories(resRoot);
        Files.write(resRoot.resolve("recreated.xml"), "<Screen id=\"r\"><Text id=\"rt\" value=\"OK\"/></Screen>".getBytes(StandardCharsets.UTF_8));
        assertThat(watcher.scanOnce()).isEqualTo(1);
        assertThat(reloaded).extracting(XmlHotReloader.ReloadEvent::fileName)
                .contains("recreated.xml");
    }
}
