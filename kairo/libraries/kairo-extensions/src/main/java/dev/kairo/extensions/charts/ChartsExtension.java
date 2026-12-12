package dev.kairo.extensions.charts;

import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.KairoExtension;

/**
 * Official Kairo Charts extension entry point registering {@code <Chart />} and {@link ChartDataService}.
 */
public final class ChartsExtension implements KairoExtension {
    private KairoContext context;

    @Override
    public void initialize(KairoContext context) {
        this.context = context;
        context.logInfo("Initializing Kairo Charts extension");
    }

    @Override
    public void register() {
        if (context == null) {
            throw new IllegalStateException("ChartsExtension not initialized");
        }
        context.services().register(new ChartDataService());
        context.components().register("Chart", ChartComponent.class);
    }

    @Override
    public void shutdown() {
        if (context != null) {
            context.logInfo("Shutting down Kairo Charts extension");
            this.context = null;
        }
    }
}
