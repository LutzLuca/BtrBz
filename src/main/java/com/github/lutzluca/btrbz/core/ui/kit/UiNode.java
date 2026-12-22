package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.GuiCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.mojang.blaze3d.platform.cursor.CursorType;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Base node in BtrBz's lightweight vanilla-backed UI tree with unified coordinate mapping and lifecycle. */
public abstract class UiNode {
    private static final ClassValue<Boolean> OVERRIDES_UPDATE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("update", float.class, int.class, int.class)
                    .getDeclaringClass() != UiNode.class;
            } catch (NoSuchMethodException _) {
                return true;
            }
        }
    };

    protected @Nullable UiNode parent;
    protected @Nullable UiHost<?> host;

    protected int x;
    protected int y;
    protected int width;
    protected int height;

    protected boolean visible = true;
    protected UiSizing horizontalSizing = UiSizing.content();
    protected UiSizing verticalSizing = UiSizing.content();
    protected UiInsets margins = UiInsets.ZERO;
    protected UiSurface surface = UiSurface.EMPTY;
    protected @Nullable CursorType cursor;
    protected List<ClientTooltipComponent> tooltip = List.of();
    private boolean subtreeNeedsUpdate = OVERRIDES_UPDATE.get(this.getClass());

    public @Nullable UiNode parent() {
        return this.parent;
    }

    public boolean hasParent() {
        return this.parent != null;
    }

    public @Nullable UiHost<?> host() {
        return this.host;
    }

    public boolean isAttached() {
        return this.host != null;
    }

    public boolean visible() {
        return this.visible;
    }

    public UiNode visible(boolean visible) {
        if (this.visible != visible) {
            this.visible = visible;
            if (!visible && this.host != null) {
                this.host.onNodeHidden(this);
            }
            this.invalidateLayout();
        }
        return this;
    }

    protected final void attachChild(UiNode child) {
        child.attach(this, this.host);
    }

    protected final void detachChild(UiNode child) {
        if (child.parent == this) {
            child.detach();
        }
    }

    void attach(@Nullable UiNode parent, @Nullable UiHost<?> host) {
        this.parent = parent;
        this.host = host;
        this.invalidateMeasureCache();
        if (this.subtreeNeedsUpdate && parent != null) {
            parent.markSubtreeNeedsUpdate();
        }
        var kids = this.children();
        for (int i = 0, size = kids.size(); i < size; i++) {
            kids.get(i).attach(this, host);
        }
    }

    private void markSubtreeNeedsUpdate() {
        for (var node = this; node != null && !node.subtreeNeedsUpdate; node = node.parent) {
            node.subtreeNeedsUpdate = true;
        }
    }

    public void detach() {
        var previousHost = this.host;
        for (var child : this.children()) {
            child.detach();
        }
        this.parent = null;
        this.host = null;
        this.invalidateMeasureCache();
        if (previousHost != null) {
            previousHost.onNodeDetached(this);
        }
    }

    public int x() {
        return this.x;
    }

    public int y() {
        return this.y;
    }

    public int width() {
        return this.width;
    }

    public int height() {
        return this.height;
    }

    public int fullWidth() {
        return this.width + this.margins.horizontal();
    }

    public int fullHeight() {
        return this.height + this.margins.vertical();
    }

    public UiSizing horizontalSizing() {
        return this.horizontalSizing;
    }

    public UiSizing verticalSizing() {
        return this.verticalSizing;
    }

    public UiNode horizontalSizing(UiSizing sizing) {
        Objects.requireNonNull(sizing, "sizing");
        if (!this.horizontalSizing.equals(sizing)) {
            this.horizontalSizing = sizing;
            this.invalidateLayout();
        }
        return this;
    }

    public UiNode verticalSizing(UiSizing sizing) {
        Objects.requireNonNull(sizing, "sizing");
        if (!this.verticalSizing.equals(sizing)) {
            this.verticalSizing = sizing;
            this.invalidateLayout();
        }
        return this;
    }

    public UiNode sizing(UiSizing both) {
        return this.sizing(both, both);
    }

    public UiNode sizing(UiSizing horizontal, UiSizing vertical) {
        Objects.requireNonNull(horizontal, "horizontal");
        Objects.requireNonNull(vertical, "vertical");
        if (!this.horizontalSizing.equals(horizontal) || !this.verticalSizing.equals(vertical)) {
            this.horizontalSizing = horizontal;
            this.verticalSizing = vertical;
            this.invalidateLayout();
        }
        return this;
    }

    public UiInsets margins() {
        return this.margins;
    }

    public UiNode margins(UiInsets margins) {
        Objects.requireNonNull(margins, "margins");
        if (!this.margins.equals(margins)) {
            this.margins = margins;
            this.invalidateLayout();
        }
        return this;
    }

    public UiSurface surface() {
        return this.surface;
    }

    public UiNode surface(UiSurface surface) {
        this.surface = Objects.requireNonNull(surface, "surface");
        return this;
    }

    public @Nullable CursorType cursor() {
        return this.cursor;
    }

    public UiNode cursor(@Nullable CursorType cursor) {
        this.cursor = cursor;
        return this;
    }

    public List<ClientTooltipComponent> tooltip() {
        return this.tooltip;
    }

    public UiNode tooltip(List<ClientTooltipComponent> tooltip) {
        this.tooltip = tooltip == null ? List.of() : List.copyOf(tooltip);
        return this;
    }

    public UiNode tooltip(@Nullable Component tooltip) {
        this.tooltip = tooltip == null
            ? List.of()
            : List.of(ClientTooltipComponent.create(tooltip.getVisualOrderText()));
        return this;
    }

    public void invalidateLayout() {
        this.invalidateMeasureCache();
        if (this.host != null) {
            this.host.markLayoutDirty();
        }
    }

    public boolean isFocused() {
        return this.host != null && this.host.focused() == this;
    }

    /** Focused and reached through keyboard navigation, so a focus ring should be drawn. */
    public boolean isKeyboardFocused() {
        return this.isFocused() && this.host != null && this.host.isKeyboardFocusVisible();
    }

    public boolean isInBoundingBox(double px, double py) {
        return this.visible && px >= this.x && px < this.x + this.width && py >= this.y && py < this.y + this.height;
    }

    /** Maps a point from this node's coordinate space into its direct children's coordinate space. */
    public double toChildX(double parentX) {
        return parentX;
    }

    /** Maps a point from this node's coordinate space into its direct children's coordinate space. */
    public double toChildY(double parentY) {
        return parentY;
    }

    /** Scale applied by this node to its direct children (1.0 for untransformed nodes). */
    public double childScale() {
        return 1.0;
    }

    /** Maps an X coordinate from the host's root space into this node's coordinate space. */
    public final double rootToLocalX(double rootX) {
        if (this.parent == null) {
            return rootX;
        }
        return this.parent.toChildX(this.parent.rootToLocalX(rootX));
    }

    /** Maps a Y coordinate from the host's root space into this node's coordinate space. */
    public final double rootToLocalY(double rootY) {
        if (this.parent == null) {
            return rootY;
        }
        return this.parent.toChildY(this.parent.rootToLocalY(rootY));
    }

    /** Cumulative scale factor inherited from ancestors (excluding this node's own childScale). */
    public final double inheritedScale() {
        if (this.parent == null) {
            return 1.0;
        }
        return this.parent.inheritedScale() * this.parent.childScale();
    }

    private long measurePassId = -1;
    private long measureTextRevision = -1;
    private int lastMeasureAvailW;
    private int lastMeasureAvailH;
    private @Nullable UiSize lastMeasureSize;

    private void invalidateMeasureCache() {
        this.measurePassId = -1;
        this.measureTextRevision = -1;
        this.lastMeasureSize = null;
    }

    public UiSize measure(UiSize available) {
        if (!this.visible) {
            return UiSize.ZERO;
        }
        long passId = this.host != null ? this.host.layoutPassId() : -1L;
        long textRevision = TextRenderRevision.current();
        if (passId > 0
            && this.measurePassId == passId
            && this.measureTextRevision == textRevision
            && this.lastMeasureAvailW == available.width()
            && this.lastMeasureAvailH == available.height()
            && this.lastMeasureSize != null) {
            return this.lastMeasureSize;
        }
        int innerW = Math.max(0, available.width() - this.margins.horizontal());
        int innerH = Math.max(0, available.height() - this.margins.vertical());
        int w = this.resolveWidth(innerW, innerH);
        int h = this.resolveHeight(w, innerH);
        var size = UiSize.of(w, h);
        if (passId > 0) {
            this.measurePassId = passId;
            this.measureTextRevision = textRevision;
            this.lastMeasureAvailW = available.width();
            this.lastMeasureAvailH = available.height();
            this.lastMeasureSize = size;
        }
        return size;
    }

    protected int resolveWidth(int availableWidth, int availableHeight) {
        return switch (this.horizontalSizing.mode()) {
            case FIXED -> this.horizontalSizing.value();
            case CONTENT -> this.determineContentWidth(availableWidth) + this.horizontalSizing.value() * 2;
            case FILL, EXPAND -> Math.max(0, availableWidth * this.horizontalSizing.value() / 100);
        };
    }

    protected int resolveHeight(int resolvedWidth, int availableHeight) {
        return switch (this.verticalSizing.mode()) {
            case FIXED -> this.verticalSizing.value();
            case CONTENT -> this.determineContentHeight(resolvedWidth, availableHeight)
                + this.verticalSizing.value() * 2;
            case FILL, EXPAND -> Math.max(0, availableHeight * this.verticalSizing.value() / 100);
        };
    }

    protected int determineContentWidth(int availableWidth) {
        return 0;
    }

    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return 0;
    }

    public void layout(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        this.onLayout();
    }

    public void inflate(UiSize available) {
        var measured = this.measure(available);
        this.layout(this.x, this.y, measured.width(), measured.height());
    }

    protected void onLayout() {}

    public List<? extends UiNode> children() {
        return List.of();
    }

    /** Hit-tests in this node's coordinate space, transforming coordinates down through children. */
    public @Nullable UiNode childAt(double px, double py) {
        if (!this.isInBoundingBox(px, py)) {
            return null;
        }
        double childX = this.toChildX(px);
        double childY = this.toChildY(py);
        var kids = this.children();
        for (int index = kids.size() - 1; index >= 0; index--) {
            var hit = kids.get(index).childAt(childX, childY);
            if (hit != null) {
                return hit;
            }
        }
        return this;
    }

    public void update(float delta, int mouseX, int mouseY) {
        if (!this.visible || !this.subtreeNeedsUpdate) {
            return;
        }
        var kids = this.children();
        int size = kids.size();
        if (size == 0) {
            return;
        }
        int childMouseX = (int) Math.floor(this.toChildX(mouseX));
        int childMouseY = (int) Math.floor(this.toChildY(mouseY));
        for (int i = 0; i < size; i++) {
            var child = kids.get(i);
            if (child.visible && child.subtreeNeedsUpdate) {
                child.update(delta, childMouseX, childMouseY);
            }
        }
    }

    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        this.surface.draw(graphics, this);
        if (this.cursor != null && this.isInBoundingBox(mouseX, mouseY)) {
            GuiCompat.requestCursor(graphics, this.cursor);
        }
    }

    public boolean shouldDrawTooltip(double mouseX, double mouseY) {
        return this.visible && !this.tooltip.isEmpty() && this.isInBoundingBox(mouseX, mouseY);
    }

    public void drawTooltip(GuiGraphicsExtractor graphics, int screenMouseX, int screenMouseY) {
        GuiCompat.drawTooltip(graphics, this.tooltip, screenMouseX, screenMouseY);
    }

    public boolean canFocus() {
        return false;
    }

    public void onFocusGained() {}

    public void onFocusLost() {}

    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        return false;
    }

    public boolean onMouseUp(MouseButtonEvent event) {
        return false;
    }

    public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        return false;
    }

    public boolean onMouseScroll(double mouseX, double mouseY, double amount) {
        return false;
    }

    public boolean onKeyPress(KeyEvent event) {
        return false;
    }

    public boolean onCharTyped(CharacterEvent event) {
        return false;
    }
}
