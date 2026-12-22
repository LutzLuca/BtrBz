package com.github.lutzluca.btrbz.core.widgets.manager;

import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetPreviewSessions;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/** Canonical widget scenarios derived from representative sessions and widget support predicates. */
public final class WidgetScenarios {
    public static final List<Spec> SPECIFIC = List.of(
        new Spec("main", "Main", "Bazaar: Main Menu", WidgetPreviewSessions.container(BazaarMenuType.Main), true),
        new Spec("item", "Item", "Bazaar: Item View", WidgetPreviewSessions.container(BazaarMenuType.Item), true),
        new Spec(
            "orders",
            "Orders",
            "Bazaar: Manage Orders",
            WidgetPreviewSessions.container(BazaarMenuType.Orders),
            true),
        new Spec("sign_qty", "Qty Sign", "Sign: Quantity Presets", WidgetPreviewSessions.quantitySign(), false),
        new Spec("sign_price", "Price Sign", "Sign: Price Entry", WidgetPreviewSessions.priceSign(), false),
        new Spec("hud", "HUD", "HUD: Bazaar Orders", WidgetPreviewSessions.hud(), false));

    private WidgetScenarios() {}

    public static Resolved resolve(Spec spec, List<WidgetDefinition<?, ?, ?>> definitions) {
        var widgets = new ArrayList<WidgetDefinition<?, ?, ?>>();
        var profiles = new LinkedHashMap<WidgetId, String>();
        for (var definition : definitions) {
            if (definition.supports(spec.session())) {
                widgets.add(definition);
                profiles.put(definition.getId(), definition.placementProfile(spec.session()));
            }
        }
        return new Resolved(
            spec.id(),
            spec.label(),
            spec.storyTitle(),
            List.copyOf(widgets),
            Map.copyOf(profiles),
            spec.containerGuide(),
            false);
    }

    public static List<Resolved> managerScenarios(List<WidgetDefinition<?, ?, ?>> definitions) {
        var resolved = new ArrayList<Resolved>(SPECIFIC.size() + 1);
        for (var spec : SPECIFIC) {
            resolved.add(resolve(spec, definitions));
        }
        resolved.add(new Resolved("all", "All", "All Widgets", List.copyOf(definitions), Map.of(), false, true));
        return List.copyOf(resolved);
    }

    public static Resolved resolveInitial(List<Resolved> scenarios, @Nullable WidgetId initialWidget) {
        if (initialWidget != null) {
            for (var scenario : scenarios) {
                if (!scenario.startHidden() && scenario.contains(initialWidget)) {
                    return scenario;
                }
            }
        }
        return scenarios.getFirst();
    }

    public static @Nullable Spec findSpecific(String id) {
        for (var spec : SPECIFIC) {
            if (spec.id().equals(id)) {
                return spec;
            }
        }
        return null;
    }

    public record Spec(
        String id,
        String label,
        String storyTitle,
        WidgetSession session,
        boolean containerGuide
    ) {}

    public record Resolved(
        String id,
        String label,
        String storyTitle,
        List<WidgetDefinition<?, ?, ?>> widgets,
        Map<WidgetId, String> profiles,
        boolean containerGuide,
        boolean startHidden
    ) {
        public List<WidgetId> widgetIds() {
            return this.widgets.stream().map(WidgetDefinition::getId).toList();
        }

        public List<WidgetId> initiallyVisible() {
            return this.startHidden ? List.of() : this.widgetIds();
        }

        public boolean contains(WidgetId widgetId) {
            for (var widget : this.widgets) {
                if (widget.getId().equals(widgetId)) {
                    return true;
                }
            }
            return false;
        }
    }
}
