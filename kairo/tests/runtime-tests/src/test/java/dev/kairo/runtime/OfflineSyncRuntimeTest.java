package dev.kairo.runtime;

import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

final class OfflineSyncRuntimeTest {

    public static final class OfflineBoardView extends KairoScreen {
        public String syncBanner() {
            return (isOnline() ? "Online" : "Offline") + " · Pending: " + pendingSyncCount();
        }

        public void queueQuickSave() {
            enqueueOffline("save_draft", "draft-v1");
        }
    }

    @Test
    void bindsOfflineQueueReactiveStateToUiAndFlushesQueuedViewActionsOnReconnect(@TempDir Path tempDir) {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        String xml = """
                <Screen id="root" target="dev.kairo.runtime.OfflineSyncRuntimeTest$OfflineBoardView">
                  <Column>
                    <Text id="syncBanner" value="{syncBanner}"/>
                    <Button id="btnSave" onClick="queueQuickSave">Save</Button>
                  </Column>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("offline_board.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        OfflineSyncQueue queue = new OfflineSyncQueue(
                new FileOfflineActionStore(tempDir.resolve("runtime-queue.dat"))
        );
        List<String> syncedPayloads = new ArrayList<>();
        queue.setActionExecutor(action -> syncedPayloads.add(action.actionType() + ":" + action.payload()));

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setOfflineSyncQueue(queue);

        OfflineBoardView view = new OfflineBoardView();
        runtime.mount(doc, CssStylesheet.empty(), view, LayoutConstraints.fixed(390, 844));

        KairoId bannerId = findNodeId(runtime.currentTree(), "syncBanner");
        KairoId saveBtnId = findNodeId(runtime.currentTree(), "btnSave");

        assertThat(renderer.findById(bannerId).props.get("value")).isEqualTo("Online · Pending: 0");

        runtime.setOnline(false);
        assertThat(renderer.findById(bannerId).props.get("value")).isEqualTo("Offline · Pending: 0");

        renderer.dispatch(new CommonEvents.ClickEvent(saveBtnId));
        assertThat(queue.getPendingActions()).hasSize(1);
        assertThat(syncedPayloads).isEmpty();
        assertThat(renderer.findById(bannerId).props.get("value")).isEqualTo("Offline · Pending: 1");

        runtime.setOnline(true);
        assertThat(syncedPayloads).containsExactly("save_draft:draft-v1");
        assertThat(queue.getPendingActions()).isEmpty();
        assertThat(renderer.findById(bannerId).props.get("value")).isEqualTo("Online · Pending: 0");

        runtime.destroy();
    }

    private static KairoId findNodeId(VirtualNode node, String logicalId) {
        if (node == null) return null;
        if (logicalId.equals(node.logicalId())) {
            return node.id();
        }
        for (VirtualNode child : node.children()) {
            KairoId found = findNodeId(child, logicalId);
            if (found != null) return found;
        }
        return null;
    }
}
