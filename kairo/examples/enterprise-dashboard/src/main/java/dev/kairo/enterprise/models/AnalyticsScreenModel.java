package dev.kairo.enterprise.models;

import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class AnalyticsScreenModel extends KairoScreen {
    private static final String[] REVENUE_PRESETS = {
            "35,68,92,145,188",
            "40,75,110,160,210",
            "48,84,126,178,240"
    };
    private static final String[] TRAFFIC_PRESETS = {
            "120,240,180,310,450",
            "150,290,220,380,520",
            "175,320,265,410,590"
    };
    private static final String[] SHARE_PRESETS = {
            "8,14,19,26,33",
            "10,15,20,25,30",
            "6,12,18,24,40"
    };

    private int presetIndex = 0;

    public final State<String> revenueData = new State<>(REVENUE_PRESETS[0]);
    public final State<String> trafficData = new State<>(TRAFFIC_PRESETS[0]);
    public final State<String> channelShareData = new State<>(SHARE_PRESETS[0]);

    public void navDashboard() { navigate().to("dashboard"); }
    public void navAnalytics() { navigate().to("analytics"); }
    public void navUsers() { navigate().to("users"); }
    public void navSettings() { navigate().to("settings"); }

    public void randomizeCharts() {
        presetIndex = (presetIndex + 1) % REVENUE_PRESETS.length;
        revenueData.set(REVENUE_PRESETS[presetIndex]);
        trafficData.set(TRAFFIC_PRESETS[presetIndex]);
        channelShareData.set(SHARE_PRESETS[presetIndex]);
    }
}
