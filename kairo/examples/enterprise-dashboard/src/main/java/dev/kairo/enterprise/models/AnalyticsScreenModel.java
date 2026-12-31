package dev.kairo.enterprise.models;

import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class AnalyticsScreenModel extends KairoScreen {
    public final State<String> revenueData = new State<>("35,68,92,145,188");
    public final State<String> trafficData = new State<>("120,240,180,310,450");

    public void navDashboard() { navigate().to("dashboard"); }
    public void navAnalytics() { navigate().to("analytics"); }
    public void navUsers() { navigate().to("users"); }
    public void navSettings() { navigate().to("settings"); }

    public void randomizeCharts() {
        revenueData.set("40,75,110,160,210");
        trafficData.set("150,290,220,380,520");
    }
}
