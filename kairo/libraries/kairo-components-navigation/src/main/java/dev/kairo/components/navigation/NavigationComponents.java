package dev.kairo.components.navigation;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentDescriptor.ChildrenPolicy;
import dev.kairo.components.api.ComponentDescriptor.LayoutAxisHint;
import dev.kairo.components.api.ComponentDescriptor.SemanticRole;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.events.CommonEvents;
import dev.kairo.ir.BindingSpec;
import dev.kairo.ir.NodeIR;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform-independent catalog and expansion expanders for Kairo structural navigation widgets:
 * Screen, Fragment, Slot, NavBar, NavItem, TopBar, TopBarTitle, TopBarBack, TopBarAction,
 * TopBarActions, TopBarLeading, TopBarCenter, TopBarTrailing, TopBarLogo,
 * Drawer, DrawerHeader, DrawerItem, DrawerGroup, DrawerDivider, DrawerFooter, DrawerSection,
 * DrawerSubItem, DrawerBadge, and FloatActionButton.
 */
public final class NavigationComponents {
    private NavigationComponents() {}

    public static void registerAll(ComponentRegistry registry) {
        // Core structural composition containers
        registry.register(ComponentDescriptor.builder("Screen")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("initialRoute", String.class, "")
                .prop("target", String.class, "")
                .build());

        registry.register(ComponentDescriptor.builder("Fragment")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("target", String.class, "")
                .build());

        registry.register(ComponentDescriptor.builder("Slot")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("name", String.class, "default")
                .build());

        // 1. NavBar & NavItem expander
        registry.registerCustom(
                ComponentDescriptor.builder("NavBar")
                        .role(SemanticRole.NAVIGATION)
                        .axis(LayoutAxisHint.HORIZONTAL)
                        .children(ChildrenPolicy.MULTIPLE)
                        .prop("visible", Boolean.class, "true")
                        .prop("enabled", Boolean.class, "true")
                        .build(),
                (invocation, namedSlots) -> {
                    List<NodeIR> expandedChildren = new ArrayList<>();
                    for (NodeIR child : invocation.children()) {
                        if ("NavItem".equals(child.componentType())) {
                            String route = child.properties().get("route");
                            String text = child.properties().get("text");
                            String icon = child.properties().get("icon");
                            String onClickAction = route != null && !route.isBlank() ? "navigate('" + route + "')" : "";
                            
                            boolean hasIcon = icon != null && !icon.isBlank();
                            List<NodeIR> itemContent = new ArrayList<>();
                            if (hasIcon) {
                                itemContent.add(new NodeIR("Image", null, null, List.of("nav-item-icon"), Map.of("src", icon, "alt", text != null ? text : "nav"), Map.of(), Map.of(), null, List.of(), child.sourceLocation()));
                                if ((text != null && !text.isBlank()) || child.bindings().containsKey("text")) {
                                    Map<String, BindingSpec> txtBindings = new LinkedHashMap<>();
                                    BindingSpec tb = child.bindings().get("text");
                                    if (tb != null) {
                                        txtBindings.put("value", BindingSpec.oneWay("value", tb.expression()));
                                    }
                                    itemContent.add(new NodeIR("Text", null, null, List.of("nav-item-text"), Map.of("value", text != null ? text : ""), txtBindings, Map.of(), null, List.of(), child.sourceLocation()));
                                }
                            }

                            Map<String, String> btnProps = new LinkedHashMap<>(child.properties());
                            btnProps.remove("route");
                            btnProps.remove("icon");
                            btnProps.remove("text");
                            if (text != null) {
                                btnProps.put("text", text);
                            }

                            Map<String, String> btnEvents = new LinkedHashMap<>(child.eventHandlers());
                            if (!onClickAction.isBlank() && !btnEvents.containsKey("onClick")) {
                                btnEvents.put("onClick", onClickAction);
                            }

                            NodeIR btnNode = new NodeIR(
                                    "Button",
                                    child.logicalId(),
                                    child.stableKeyExpr(),
                                    child.styleClasses(),
                                    btnProps,
                                    child.bindings(),
                                    btnEvents,
                                    child.slotName(),
                                    itemContent,
                                    child.sourceLocation()
                            );
                            expandedChildren.add(btnNode);
                        } else {
                            expandedChildren.add(child);
                        }
                    }
                    return new NodeIR(
                            "Row",
                            invocation.logicalId(),
                            invocation.stableKeyExpr(),
                            invocation.styleClasses(),
                            invocation.properties(),
                            invocation.bindings(),
                            invocation.eventHandlers(),
                            invocation.slotName(),
                            expandedChildren,
                            invocation.sourceLocation()
                    );
                }
        );

        registry.register(ComponentDescriptor.builder("NavItem")
                .role(SemanticRole.NAVIGATION)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.NONE)
                .prop("route", String.class, "")
                .prop("icon", String.class, "")
                .prop("text", String.class, "")
                .prop("enabled", Boolean.class, "true")
                .prop("visible", Boolean.class, "true")
                .prop("selected", Boolean.class, "false")
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());

        // 2. TopBar and sub-components expander
        registry.registerCustom(
                ComponentDescriptor.builder("TopBar")
                        .role(SemanticRole.CONTAINER)
                        .axis(LayoutAxisHint.HORIZONTAL)
                        .children(ChildrenPolicy.MULTIPLE)
                        .prop("visible", Boolean.class, "true")
                        .prop("enabled", Boolean.class, "true")
                        .build(),
                (invocation, namedSlots) -> {
                    List<NodeIR> expandedChildren = expandTopBarChildren(invocation.children());
                    return new NodeIR(
                            "Row",
                            invocation.logicalId(),
                            invocation.stableKeyExpr(),
                            invocation.styleClasses(),
                            invocation.properties(),
                            invocation.bindings(),
                            invocation.eventHandlers(),
                            invocation.slotName(),
                            expandedChildren,
                            invocation.sourceLocation()
                    );
                }
        );

        registry.register(ComponentDescriptor.builder("TopBarBack")
                .role(SemanticRole.BUTTON)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.NONE)
                .prop("icon", String.class, "arrow-left.svg")
                .prop("onClick", String.class, "navigate().back()")
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarTitle")
                .role(SemanticRole.TEXT)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.NONE)
                .prop("text", String.class, "")
                .prop("subtitle", String.class, "")
                .build());

        registry.register(ComponentDescriptor.builder("TopBarAction")
                .role(SemanticRole.BUTTON)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.NONE)
                .prop("icon", String.class, "")
                .prop("text", String.class, "")
                .prop("onClick", String.class, "")
                .prop("enabled", Boolean.class, "true")
                .prop("visible", Boolean.class, "true")
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarActions")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarLeading")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarCenter")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarTrailing")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("TopBarLogo")
                .role(SemanticRole.IMAGE)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.NONE)
                .requiredProp("src", String.class)
                .build());

        // 3. Drawer and sub-components expander
        registry.registerCustom(
                ComponentDescriptor.builder("Drawer")
                        .role(SemanticRole.CONTAINER)
                        .axis(LayoutAxisHint.VERTICAL)
                        .children(ChildrenPolicy.MULTIPLE)
                        .prop("visible", Boolean.class, "true")
                        .prop("enabled", Boolean.class, "true")
                        .prop("open", Boolean.class, "false")
                        .build(),
                (invocation, namedSlots) -> {
                    List<NodeIR> expandedChildren = expandDrawerChildren(invocation.children());
                    Map<String, String> colProps = new LinkedHashMap<>(invocation.properties());
                    colProps.putIfAbsent("gap", "4");
                    colProps.putIfAbsent("padding", "8");
                    return new NodeIR(
                            "Column",
                            invocation.logicalId(),
                            invocation.stableKeyExpr(),
                            invocation.styleClasses(),
                            colProps,
                            invocation.bindings(),
                            invocation.eventHandlers(),
                            invocation.slotName(),
                            expandedChildren,
                            invocation.sourceLocation()
                    );
                }
        );

        registry.register(ComponentDescriptor.builder("DrawerHeader")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("DrawerItem")
                .role(SemanticRole.NAVIGATION)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("route", String.class, "")
                .prop("icon", String.class, "")
                .prop("text", String.class, "")
                .prop("onClick", String.class, "")
                .prop("enabled", Boolean.class, "true")
                .prop("visible", Boolean.class, "true")
                .prop("selected", Boolean.class, "false")
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());

        registry.register(ComponentDescriptor.builder("DrawerGroup")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("title", String.class, "")
                .prop("expanded", Boolean.class, "true")
                .build());

        registry.register(ComponentDescriptor.builder("DrawerDivider")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.NONE)
                .build());

        registry.register(ComponentDescriptor.builder("DrawerFooter")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .build());

        registry.register(ComponentDescriptor.builder("DrawerSection")
                .role(SemanticRole.CONTAINER)
                .axis(LayoutAxisHint.VERTICAL)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("title", String.class, "")
                .build());

        registry.register(ComponentDescriptor.builder("DrawerSubItem")
                .role(SemanticRole.NAVIGATION)
                .axis(LayoutAxisHint.HORIZONTAL)
                .children(ChildrenPolicy.NONE)
                .prop("route", String.class, "")
                .prop("text", String.class, "")
                .prop("onClick", String.class, "")
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());

        registry.register(ComponentDescriptor.builder("DrawerBadge")
                .role(SemanticRole.TEXT)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.NONE)
                .prop("value", String.class, "")
                .build());

        // 4. FloatActionButton expander with customizable icon, text, position, size, bindings, and actions
        registry.registerCustom(
                ComponentDescriptor.builder("FloatActionButton")
                        .role(SemanticRole.BUTTON)
                        .axis(LayoutAxisHint.OVERLAY)
                        .children(ChildrenPolicy.NONE)
                        .prop("icon", String.class, "")
                        .prop("text", String.class, "")
                        .prop("onClick", String.class, "")
                        .prop("position", String.class, "bottom-end")
                        .prop("size", String.class, "normal")
                        .prop("visible", Boolean.class, "true")
                        .prop("enabled", Boolean.class, "true")
                        .event("onClick", CommonEvents.ClickEvent.class)
                        .build(),
                (invocation, namedSlots) -> {
                    String icon = invocation.properties().get("icon");
                    String text = invocation.properties().get("text");
                    String position = invocation.properties().getOrDefault("position", "bottom-end");
                    String size = invocation.properties().getOrDefault("size", "normal");
                    
                    List<String> combinedClasses = new ArrayList<>(invocation.styleClasses());
                    combinedClasses.add("fab-pos-" + position);
                    combinedClasses.add("fab-size-" + size);

                    boolean hasIcon = icon != null && !icon.isBlank();
                    List<NodeIR> fabContent = new ArrayList<>();
                    if (hasIcon) {
                        fabContent.add(new NodeIR("Image", null, null, List.of("fab-icon"), Map.of("src", icon, "alt", text != null ? text : "fab"), Map.of(), Map.of(), null, List.of(), invocation.sourceLocation()));
                        if ((text != null && !text.isBlank()) || invocation.bindings().containsKey("text")) {
                            Map<String, BindingSpec> txtBindings = new LinkedHashMap<>();
                            BindingSpec tb = invocation.bindings().get("text");
                            if (tb != null) {
                                txtBindings.put("value", BindingSpec.oneWay("value", tb.expression()));
                            }
                            fabContent.add(new NodeIR("Text", null, null, List.of("fab-text"), Map.of("value", text != null ? text : ""), txtBindings, Map.of(), null, List.of(), invocation.sourceLocation()));
                        }
                    }

                    Map<String, String> btnProps = new LinkedHashMap<>(invocation.properties());
                    btnProps.remove("icon");
                    btnProps.remove("position");
                    btnProps.remove("size");
                    if (text != null) {
                        btnProps.put("text", text);
                    }

                    return new NodeIR(
                            "Button",
                            invocation.logicalId(),
                            invocation.stableKeyExpr(),
                            combinedClasses,
                            btnProps,
                            invocation.bindings(),
                            invocation.eventHandlers(),
                            invocation.slotName(),
                            fabContent,
                            invocation.sourceLocation()
                    );
                }
        );
    }

    private static List<NodeIR> expandTopBarChildren(List<NodeIR> children) {
        List<NodeIR> expandedChildren = new ArrayList<>();
        for (NodeIR child : children) {
            String type = child.componentType();
            if ("TopBarBack".equals(type)) {
                String icon = child.properties().getOrDefault("icon", "arrow-left.svg");
                String onClick = child.properties().getOrDefault("onClick", "navigate().back()");
                List<NodeIR> backContent = List.of(
                        new NodeIR("Image", null, null, List.of("topbar-back-icon"), Map.of("src", icon, "alt", "Back"), Map.of(), Map.of(), null, List.of(), child.sourceLocation())
                );
                Map<String, String> btnProps = new LinkedHashMap<>(child.properties());
                btnProps.remove("icon");
                btnProps.putIfAbsent("text", "Voltar");
                Map<String, String> btnEvents = new LinkedHashMap<>(child.eventHandlers());
                if (!btnEvents.containsKey("onClick")) {
                    btnEvents.put("onClick", onClick);
                }
                expandedChildren.add(new NodeIR("Button", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), btnProps, child.bindings(), btnEvents, child.slotName(), backContent, child.sourceLocation()));
            } else if ("TopBarTitle".equals(type)) {
                String text = child.properties().getOrDefault("text", "");
                String subtitle = child.properties().get("subtitle");
                Map<String, BindingSpec> titleBindings = new LinkedHashMap<>();
                BindingSpec textBinding = child.bindings().get("text");
                if (textBinding != null) {
                    titleBindings.put("value", BindingSpec.oneWay("value", textBinding.expression()));
                }
                Map<String, BindingSpec> subBindings = new LinkedHashMap<>();
                BindingSpec subBinding = child.bindings().get("subtitle");
                if (subBinding != null) {
                    subBindings.put("value", BindingSpec.oneWay("value", subBinding.expression()));
                }
                List<NodeIR> titleContent = new ArrayList<>();
                titleContent.add(new NodeIR("Text", child.logicalId() != null ? child.logicalId() + "_title" : null, null, List.of("topbar-title-text"), Map.of("value", text), titleBindings, Map.of(), null, List.of(), child.sourceLocation()));
                if ((subtitle != null && !subtitle.isBlank()) || !subBindings.isEmpty()) {
                    titleContent.add(new NodeIR("Text", child.logicalId() != null ? child.logicalId() + "_subtitle" : null, null, List.of("topbar-subtitle-text"), Map.of("value", subtitle != null ? subtitle : ""), subBindings, Map.of(), null, List.of(), child.sourceLocation()));
                }
                expandedChildren.add(new NodeIR("Column", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), Map.of("gap", "2"), Map.of(), Map.of(), child.slotName(), titleContent, child.sourceLocation()));
            } else if ("TopBarAction".equals(type)) {
                String icon = child.properties().get("icon");
                String text = child.properties().get("text");
                String onClick = child.properties().get("onClick");
                boolean hasIcon = icon != null && !icon.isBlank();
                List<NodeIR> actionContent = new ArrayList<>();
                if (hasIcon) {
                    actionContent.add(new NodeIR("Image", null, null, List.of("topbar-action-icon"), Map.of("src", icon, "alt", text != null ? text : "action"), Map.of(), Map.of(), null, List.of(), child.sourceLocation()));
                    if ((text != null && !text.isBlank()) || child.bindings().containsKey("text")) {
                        Map<String, BindingSpec> txtBindings = new LinkedHashMap<>();
                        BindingSpec tb = child.bindings().get("text");
                        if (tb != null) {
                            txtBindings.put("value", BindingSpec.oneWay("value", tb.expression()));
                        }
                        actionContent.add(new NodeIR("Text", null, null, List.of("topbar-action-text"), Map.of("value", text != null ? text : ""), txtBindings, Map.of(), null, List.of(), child.sourceLocation()));
                    }
                }
                Map<String, String> btnProps = new LinkedHashMap<>(child.properties());
                if (text != null) btnProps.put("text", text);
                Map<String, String> btnEvents = new LinkedHashMap<>(child.eventHandlers());
                if (onClick != null && !onClick.isBlank() && !btnEvents.containsKey("onClick")) {
                    btnEvents.put("onClick", onClick);
                }
                expandedChildren.add(new NodeIR("Button", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), btnProps, child.bindings(), btnEvents, child.slotName(), actionContent, child.sourceLocation()));
            } else if ("TopBarLeading".equals(type)
                    || "TopBarCenter".equals(type)
                    || "TopBarTrailing".equals(type)
                    || "TopBarActions".equals(type)) {
                List<NodeIR> nested = expandTopBarChildren(child.children());
                expandedChildren.add(new NodeIR("Row", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), child.properties(), child.bindings(), child.eventHandlers(), child.slotName(), nested, child.sourceLocation()));
            } else {
                expandedChildren.add(child);
            }
        }
        return expandedChildren;
    }

    private static List<NodeIR> expandDrawerChildren(List<NodeIR> children) {
        List<NodeIR> expandedChildren = new ArrayList<>();
        for (NodeIR child : children) {
            String type = child.componentType();
            if ("DrawerItem".equals(type) || "DrawerSubItem".equals(type)) {
                String route = child.properties().get("route");
                String text = child.properties().get("text");
                String icon = child.properties().get("icon");
                String onClickAction = route != null && !route.isBlank() ? "navigate('" + route + "')" : child.properties().get("onClick");

                boolean hasIcon = icon != null && !icon.isBlank();
                boolean hasExplicitChildren = !child.children().isEmpty();
                List<NodeIR> itemContent = new ArrayList<>();
                if (hasIcon) {
                    itemContent.add(new NodeIR("Image", null, null, List.of("drawer-item-icon"), Map.of("src", icon, "alt", text != null ? text : "drawer-item"), Map.of(), Map.of(), null, List.of(), child.sourceLocation()));
                }
                if ((hasIcon || hasExplicitChildren) && ((text != null && !text.isBlank()) || child.bindings().containsKey("text"))) {
                    Map<String, BindingSpec> txtBindings = new LinkedHashMap<>();
                    BindingSpec tb = child.bindings().get("text");
                    if (tb != null) {
                        txtBindings.put("value", BindingSpec.oneWay("value", tb.expression()));
                    }
                    itemContent.add(new NodeIR("Text", null, null, List.of("drawer-item-text"), Map.of("value", text != null ? text : ""), txtBindings, Map.of(), null, List.of(), child.sourceLocation()));
                }
                itemContent.addAll(child.children());

                Map<String, String> btnProps = new LinkedHashMap<>(child.properties());
                btnProps.remove("route");
                btnProps.remove("icon");
                btnProps.remove("text");
                if (text != null) btnProps.put("text", text);

                Map<String, String> btnEvents = new LinkedHashMap<>(child.eventHandlers());
                if (onClickAction != null && !onClickAction.isBlank() && !btnEvents.containsKey("onClick")) {
                    btnEvents.put("onClick", onClickAction);
                }

                expandedChildren.add(new NodeIR("Button", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), btnProps, child.bindings(), btnEvents, child.slotName(), itemContent, child.sourceLocation()));
            } else if ("DrawerHeader".equals(type)
                    || "DrawerSection".equals(type)
                    || "DrawerGroup".equals(type)
                    || "DrawerFooter".equals(type)) {
                List<NodeIR> nested = expandDrawerChildren(child.children());
                expandedChildren.add(new NodeIR("Column", child.logicalId(), child.stableKeyExpr(), child.styleClasses(), child.properties(), child.bindings(), child.eventHandlers(), child.slotName(), nested, child.sourceLocation()));
            } else {
                expandedChildren.add(child);
            }
        }
        return expandedChildren;
    }
}
