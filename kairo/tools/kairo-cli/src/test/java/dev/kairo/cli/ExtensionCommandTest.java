package dev.kairo.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

final class ExtensionCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void createsInspectsInstallsListsAndRemovesExtensionBundles() throws Exception {
        Path workspace = tempDir.resolve("workspace");
        Files.createDirectories(workspace);

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

        int createCode = KairoCli.execute(
                new String[]{"extension", "create", "metrics", "--dir", workspace.toString(), "--package", "com.acme.metrics"},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(createCode).isZero();
        Path createdRoot = workspace.resolve("metrics-extension");
        assertThat(createdRoot.resolve("extension.json")).exists();
        assertThat(createdRoot.resolve("build.gradle.kts")).exists();
        assertThat(createdRoot.resolve("src/main/java/com/acme/metrics/MetricsExtension.java")).exists();
        assertThat(createdRoot.resolve("src/main/java/com/acme/metrics/MetricsComponent.java")).exists();
        assertThat(createdRoot.resolve("src/main/resources/META-INF/services/dev.kairo.api.extension.KairoExtension")).exists();

        outBuf.reset();
        errBuf.reset();
        int inspectCode = KairoCli.execute(
                new String[]{"extension", "inspect", createdRoot.toString(), "--kairo-version", "0.1.0-preview"},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(inspectCode).isZero();
        assertThat(outBuf.toString(StandardCharsets.UTF_8))
                .contains("Extension ID:   metrics")
                .contains("EntryPoint:     com.acme.metrics.MetricsExtension");

        // Package a zip extension bundle and install it into an app directory
        Path zipBundle = tempDir.resolve("charts-bundle.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipBundle))) {
            zos.putNextEntry(new ZipEntry("extension.json"));
            zos.write("""
                    {
                      "id": "charts",
                      "name": "Kairo Charts",
                      "version": "1.0.0",
                      "kairoVersion": "0.1",
                      "entryPoint": "com.example.ChartsExtension"
                    }
                    """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("charts.jar"));
            zos.write("placeholder-jar-bytes".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        Path appDir = tempDir.resolve("my-app");
        Files.createDirectories(appDir);

        outBuf.reset();
        errBuf.reset();
        int installCode = KairoCli.execute(
                new String[]{"extension", "install", zipBundle.toString(), "--dir", appDir.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(installCode).isZero();
        assertThat(appDir.resolve("extensions/charts/extension.json")).exists();
        assertThat(appDir.resolve("extensions/charts/charts.jar")).exists();

        outBuf.reset();
        int listCode = KairoCli.execute(
                new String[]{"extension", "list", "--dir", appDir.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(listCode).isZero();
        assertThat(outBuf.toString(StandardCharsets.UTF_8)).contains("charts (1.0.0)");

        outBuf.reset();
        int removeCode = KairoCli.execute(
                new String[]{"extension", "remove", "charts", "--dir", appDir.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(removeCode).isZero();
        assertThat(appDir.resolve("extensions/charts")).doesNotExist();
    }

    @Test
    void blocksZipSlipTraversalDuringExtensionInstall() throws IOException {
        Path maliciousZip = tempDir.resolve("evil-extension.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(maliciousZip))) {
            zos.putNextEntry(new ZipEntry("../../escape.txt"));
            zos.write("pwned".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        Path appDir = tempDir.resolve("safe-app");
        Files.createDirectories(appDir);
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

        int code = KairoCli.execute(
                new String[]{"extension", "install", maliciousZip.toString(), "--dir", appDir.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(code).isEqualTo(1);
        assertThat(errBuf.toString(StandardCharsets.UTF_8)).contains("Blocked zip-slip entry");
        assertThat(tempDir.resolve("escape.txt")).doesNotExist();
    }
}
