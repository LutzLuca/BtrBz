package com.github.lutzluca.btrbz.core.widgets.layout;

import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import java.util.Objects;

/** Shared placement-drag calculation used by runtime Alt-drag, in-place editing, and Storybook. */
public final class WidgetPlacementDrag {
    private final WidgetDefinition<?, ?, ?> definition;
    private final String placementProfile;
    private final WidgetCanvas anchorCanvas;
    private final WidgetPlacement initialPlacement;
    private final double pointerOffsetX;
    private final double pointerOffsetY;
    private final int scaledWidth;
    private final int scaledHeight;
    private final int button;
    private boolean applied;

    public WidgetPlacementDrag(
        WidgetDefinition<?, ?, ?> definition,
        String placementProfile,
        WidgetCanvas anchorCanvas,
        WidgetPlacement initialPlacement,
        double pointerOffsetX,
        double pointerOffsetY,
        int scaledWidth,
        int scaledHeight,
        int button
    ) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.placementProfile = Objects.requireNonNull(placementProfile, "placementProfile");
        this.anchorCanvas = Objects.requireNonNull(anchorCanvas, "anchorCanvas");
        this.initialPlacement = Objects.requireNonNull(initialPlacement, "initialPlacement");
        this.pointerOffsetX = pointerOffsetX;
        this.pointerOffsetY = pointerOffsetY;
        this.scaledWidth = Math.max(1, scaledWidth);
        this.scaledHeight = Math.max(1, scaledHeight);
        this.button = button;
    }

    public static WidgetPlacementDrag begin(
        WidgetStateStore stateStore,
        WidgetRenderResult result,
        WidgetCanvas anchorCanvas,
        double pointerX,
        double pointerY,
        int button
    ) {
        Objects.requireNonNull(stateStore, "stateStore");
        var initialPlacement = stateStore.placement(result.definition(), result.placementProfile());
        return new WidgetPlacementDrag(
            result.definition(),
            result.placementProfile(),
            anchorCanvas,
            initialPlacement,
            pointerX - result.bounds().x(),
            pointerY - result.bounds().y(),
            result.bounds().width(),
            result.bounds().height(),
            button);
    }

    public WidgetDefinition<?, ?, ?> definition() {
        return this.definition;
    }

    public String placementProfile() {
        return this.placementProfile;
    }

    public WidgetPlacement initialPlacement() {
        return this.initialPlacement;
    }

    public int button() {
        return this.button;
    }

    public WidgetPlacement computePlacement(double mouseX, double mouseY) {
        int x = (int) Math.round(mouseX - this.pointerOffsetX - this.anchorCanvas.x());
        int y = (int) Math.round(mouseY - this.pointerOffsetY - this.anchorCanvas.y());
        return WidgetPlacement.fromAbsolute(
            x,
            y,
            this.anchorCanvas.width(),
            this.anchorCanvas.height(),
            this.scaledWidth,
            this.scaledHeight);
    }

    public void apply(WidgetStateStore stateStore, double mouseX, double mouseY) {
        this.applied = true;
        stateStore.setPlacement(
            this.definition,
            this.placementProfile,
            this.computePlacement(mouseX, mouseY));
    }

    public void restore(WidgetStateStore stateStore) {
        if (!this.applied) {
            return;
        }
        this.applied = false;
        stateStore.setPlacement(
            this.definition,
            this.placementProfile,
            this.initialPlacement);
    }
}
