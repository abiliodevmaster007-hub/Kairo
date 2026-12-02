package dev.kairo.xml;

import dev.kairo.ir.IRDocument;
import org.junit.jupiter.api.Test;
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
}
