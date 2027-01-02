package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.alert.AlertCondition.Kind;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Product picking and alert editing share a retained, live market view. */
public final class AlertScreen extends UiScreen {
    private final @Nullable Screen parent;
    private final BazaarData data;
    private final AlertManager manager;
    private final FeatureRuntime runtime;
    private final BiPredicate<Screen, IndexedProduct> openItemInfo;
    private final Predicate<String> canTradeOnBazaar;
    private final BooleanSupplier remoteBazaarAccess;
    private final CacheToken profileModeChanges;
    private final CacheToken remoteAccessChanges;
    private final long sessionGeneration;
    private final @Nullable Object parentLevel;
    private final @Nullable Object parentConnection;
    private final AlertEditorState editor = new AlertEditorState();
    private final AlertListView listView;
    private final AlertEditorView editorView;

    private Tab tab;
    private Tab returnTab;
    private boolean returnToParentOnBack;
    private String error = "";
    private boolean confirmingDismissAll;
    private long armedDismissAllRevision = Long.MIN_VALUE;
    private long marketRevision;
    private long indexRevision;
    private long alertRevision;
    private long profileModeRevision;
    private long remoteAccessRevision;
    private BooleanSupplier parentValid = () -> true;
    private @Nullable Runnable onAbandonParent;
    private boolean returningToParent;

    private UiScrollView scroller;
    private UiWrappedLabel feedback;
    private @Nullable UiKitSegmentedControl<Tab> tabControl;
    private @Nullable UiDivider dismissAllDivider;
    private @Nullable UiFlow dismissAllFooter;
    private @Nullable UiKitButton dismissAllButton;

    public AlertScreen(
        @Nullable Screen parent,
        BazaarData data,
        AlertManager manager,
        FeatureRuntime runtime,
        BiPredicate<Screen, IndexedProduct> openItemInfo
    ) {
        this(
            parent,
            data,
            manager,
            runtime,
            openItemInfo,
            _ -> true,
            () -> true,
            CacheToken.named("alert-screen.profile-mode"),
            CacheToken.named("alert-screen.remote-access"));
    }

    public AlertScreen(
        @Nullable Screen parent,
        BazaarData data,
        AlertManager manager,
        FeatureRuntime runtime,
        BiPredicate<Screen, IndexedProduct> openItemInfo,
        Predicate<String> canTradeOnBazaar,
        BooleanSupplier remoteBazaarAccess,
        CacheToken profileModeChanges,
        CacheToken remoteAccessChanges
    ) {
        super(Component.literal("BtrBz Alerts"));
        this.parent = parent;
        this.data = Objects.requireNonNull(data, "data");
        this.manager = Objects.requireNonNull(manager, "manager");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.openItemInfo = Objects.requireNonNull(openItemInfo, "openItemInfo");
        this.canTradeOnBazaar = Objects.requireNonNull(canTradeOnBazaar, "canTradeOnBazaar");
        this.remoteBazaarAccess = Objects.requireNonNull(remoteBazaarAccess, "remoteBazaarAccess");
        this.profileModeChanges = Objects.requireNonNull(profileModeChanges, "profileModeChanges");
        this.remoteAccessChanges = Objects.requireNonNull(remoteAccessChanges, "remoteAccessChanges");
        this.sessionGeneration = runtime.sessionGeneration();
        this.parentLevel = Minecraft.getInstance().level;
        this.parentConnection = Minecraft.getInstance().getConnection();
        this.tab = manager.pendingCount() > 0 ? Tab.Inbox : Tab.Active;
        this.returnTab = this.tab;

        this.listView = new AlertListView(
            this.data,
            this.manager,
            this.canTradeOnBazaar,
            this.remoteBazaarAccess,
            new AlertListView.Callbacks(
                this::edit, this::delete, this::dismiss, this::watchAgain, this::openBazaar,
                this::beginNewAlert, () -> this.switchTab(Tab.History)));
        this.editorView = new AlertEditorView(
            this.data,
            this.manager,
            this.editor,
            () -> !this.returnToParentOnBack,
            new AlertEditorView.Callbacks(
                this::switchMode, this::selectProduct, this::beginSearch, this::cancelSearch,
                this::openItemInfo, this::save, () -> this.setError("")));
    }

    public void preselectProduct(IndexedProduct product) {
        this.preselectProduct(product, false);
    }

    public void attachParentLifecycle(BooleanSupplier parentValid, Runnable onAbandonParent) {
        this.parentValid = Objects.requireNonNull(parentValid, "parentValid");
        this.onAbandonParent = Objects.requireNonNull(onAbandonParent, "onAbandonParent");
    }

    public void preselectProduct(IndexedProduct product, boolean returnToParent) {
        if (this.tab != Tab.Editor) {
            this.returnTab = this.tab;
        }
        this.returnToParentOnBack = returnToParent && this.parent != null;
        this.editor.select(this.data.refreshIndexedProduct(Objects.requireNonNull(product, "product")));
        this.tab = Tab.Editor;
    }

    public boolean showingInbox() {
        return this.tab == Tab.Inbox;
    }

    public void openInbox() {
        this.returnToParentOnBack = false;
        this.tab = Tab.Inbox;
        this.returnTab = Tab.Inbox;
    }

    public void openWatching() {
        this.returnToParentOnBack = false;
        this.tab = Tab.Active;
        this.returnTab = Tab.Active;
    }

    @Override
    protected void build(UiFlow root) {
        var colors = UiTokens.colors();
        int width = Math.max(200, Math.min(460, this.width - 24));
        int height = Math.max(140, Math.min(395, this.height - 48));
        int contentWidth = width - 30;
        boolean columns = width >= 400;
        int resultHeight = Math.max(48, Math.min(200, height - 150));

        root.surface(UiSurface.flat(colors.scrim()));
        root.alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER);

        var panel = UiFlow.vertical(UiSizing.fixed(width), UiSizing.fixed(height))
            .padding(UiInsets.of(12))
            .gap(8);
        panel.surface(UiKitSurfaces.defaultPanel());

        var title = new UiLabel(
            Component.literal(this.tab == Tab.Editor
                ? this.editor.editingId() == null ? "New alert" : "Edit alert"
                : "Alerts").withStyle(UiStyles.heading()),
            colors.textPrimary());
        var close = UiKitButton.close(
            Component.literal(this.tab == Tab.Editor ? "Close and discard this draft" : "Close alerts"),
            this::onClose);

        var heading = UiFlow.row().gap(6);
        if (this.tab == Tab.Editor) {
            var back = UiKitButton.subtleWithIcon(UiIcons.ARROW_LEFT, 7, "Back", () -> {
                if (this.returnToParentOnBack) {
                    this.onClose();
                    return;
                }
                this.editor.reset();
                this.switchTab(this.returnTab);
            });
            back.tooltip(Component.literal(this.returnToParentOnBack
                ? "Discard this draft and return to previous screen"
                : "Discard this draft and return to your alerts"));
            heading.child(back);
        }
        heading.child(title).child(UiFlow.spacer()).child(close);
        panel.child(heading);
        panel.child(new UiDivider());

        this.tabControl = null;
        this.dismissAllDivider = null;
        this.dismissAllFooter = null;
        this.dismissAllButton = null;
        if (this.tab != Tab.Editor) {
            this.tabControl = UiKitSegmentedControl.tabs(
                List.of(
                    Segment.of(Tab.Inbox, this.tabLabel(Tab.Inbox)),
                    Segment.of(Tab.Active, this.tabLabel(Tab.Active)),
                    Segment.of(Tab.History, this.tabLabel(Tab.History))),
                this.tab,
                this::switchTab).showBaseline(false);
            this.tabControl.horizontalSizing(UiSizing.expand(100));
            var create = UiKitButton.primary("New alert", this::beginNewAlert);
            panel.child(UiFlow.row(this.tabControl, create).gap(6));
            panel.child(new UiDivider());
        }

        var content = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 0, 0, 6))
            .gap(8);
        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), content)
            .scrollbarThickness(3);
        panel.child(this.scroller);

        if (this.tab == Tab.Inbox) {
            this.dismissAllButton = UiKitButton.text(
                Component.literal("Dismiss all"),
                _ -> this.handleDismissAll());
            this.updateDismissAllButton();
            this.dismissAllDivider = new UiDivider();
            this.dismissAllFooter = UiFlow.row(UiFlow.spacer(), this.dismissAllButton).gap(6);
            panel.child(this.dismissAllDivider);
            panel.child(this.dismissAllFooter);
        }

        this.feedback = new UiWrappedLabel(Component.literal(this.error), colors.error());
        this.feedback.visible(!this.error.isEmpty());
        panel.child(this.feedback);

        root.child(panel);
        if (this.tab != Tab.Editor) {
            this.editorView.resetControls();
            content.child(this.listView.mount(contentWidth, this.tab));
        } else {
            this.listView.clear();
            this.editorView.mount(content, contentWidth, resultHeight, columns);
        }
        this.refreshTabs();
        this.captureRevisions();
    }

    private void openItemInfo() {
        var product = this.editor.product();
        if (product == null || !this.sameSession()) {
            return;
        }
        if (this.returnToParentOnBack) {
            this.onClose();
            return;
        }
        if (!this.openItemInfo.test(this, product)) {
            this.setError("Item Info is disabled in settings.");
        }
    }

    private void openBazaar(IndexedProduct product) {
        if (this.sameSession()
            && this.canTradeOnBazaar.test(product.productId())
            && this.remoteBazaarAccess.getAsBoolean()) {
            GameUtils.setScreen(null);
            GameUtils.runCommand("bz " + product.strippedName());
        }
    }

    private void selectProduct(IndexedProduct product) {
        this.editor.select(this.data.refreshIndexedProduct(product));
        this.clearUiFocus();
        this.setError("");
        this.rebuild();
    }

    private void beginSearch() {
        this.editor.beginSearch();
        this.setError("");
        this.rebuild();
        this.editorView.focusSearch();
    }

    private void cancelSearch() {
        this.editor.cancelSearch();
        this.clearUiFocus();
        this.rebuild();
    }

    private void switchMode(Kind mode) {
        if (this.editor.mode() == mode) {
            return;
        }
        this.rebuildPreserving(
            this.editorView::alertTypeControl,
            true,
            () -> {
                this.editor.mode(mode);
                this.error = "";
            });
    }

    private void save() {
        try {
            var result = this.editorView.resolveDraft()
                .flatMap(definition -> this.manager.saveAlert(
                    this.editor.editingId(), definition, this.editor.lifecycle()));
            switch (result) {
                case AlertResult.Err<Alert>(var message) -> {
                    this.setError(message);
                    this.editorView.refreshPreview();
                }
                case AlertResult.Ok<Alert>(var alert) -> this.showSavedAlert(alert);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
            this.editorView.refreshPreview();
        }
    }

    private void showSavedAlert(Alert alert) {
        this.returnToParentOnBack = false;
        this.editor.reset();
        this.error = "";
        this.tab = this.manager.awaitingDismissal(alert) ? Tab.Inbox : Tab.Active;
        this.rebuild();
    }

    private void refreshAlertRows() {
        if (this.tab == Tab.Editor) {
            return;
        }
        double offset = this.scrollOffset();
        this.listView.refresh(this.tab);
        this.restoreScroll(offset);
    }

    private void beginNewAlert() {
        this.returnToParentOnBack = false;
        this.clearDismissAllConfirm();
        this.listView.clearArmedDelete();
        this.editor.reset();
        this.returnTab = this.tab == Tab.Editor ? this.returnTab : this.tab;
        this.switchTab(Tab.Editor);
        this.editorView.focusSearch();
    }

    private void dismiss(UUID id) {
        double offset = this.scrollOffset();
        this.clearDismissAllConfirm();
        this.listView.clearArmedDelete();
        this.manager.dismiss(id);
        this.rebuild();
        this.restoreScroll(offset);
    }

    private void handleDismissAll() {
        long currentRevision = this.manager.changes().revision();
        if (!this.confirmingDismissAll || this.armedDismissAllRevision != currentRevision) {
            this.confirmingDismissAll = true;
            this.armedDismissAllRevision = currentRevision;
            this.listView.clearArmedDelete();
            double offset = this.scrollOffset();
            this.rebuild();
            this.restoreScroll(offset);
            return;
        }
        this.clearDismissAllConfirm();
        this.manager.dismissAll();
        this.rebuild();
    }

    private void clearDismissAllConfirm() {
        this.confirmingDismissAll = false;
        this.armedDismissAllRevision = Long.MIN_VALUE;
    }

    private void edit(UUID id) {
        var alert = this.manager.alerts().stream().filter(candidate -> candidate.id.equals(id)).findFirst();
        if (alert.isEmpty()) {
            this.setError("That alert is no longer active.");
            this.refreshAlertRows();
            return;
        }
        var selected = alert.get();
        this.returnToParentOnBack = false;
        if (this.tab != Tab.Editor) {
            this.returnTab = this.tab;
        }
        this.editor.edit(id, this.data.refreshIndexedProduct(selected.product), selected.condition);
        this.editor.lifecycle(selected.lifecycle);
        this.error = "";
        this.tab = Tab.Editor;
        this.rebuild();
    }

    private void watchAgain(UUID id) {
        try {
            switch (this.manager.watchAgain(id)) {
                case AlertResult.Err<Alert>(var message) -> {
                    this.setError(message);
                    this.refreshAlertRows();
                }
                case AlertResult.Ok<Alert>(var alert) -> this.showSavedAlert(alert);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
            this.refreshAlertRows();
        }
    }

    private void delete(UUID id, boolean history) {
        try {
            if (history) {
                this.manager.removeHistoryEntry(id);
            } else {
                this.manager.removeAlert(id);
            }
        } catch (RuntimeException err) {
            this.setError(errorMessage(err));
        }
        this.refreshAlertRows();
        this.refreshTabs();
    }

    private void switchTab(Tab nextTab) {
        if (this.tab == nextTab) {
            return;
        }
        this.clearDismissAllConfirm();
        this.listView.clearArmedDelete();
        this.rebuildPreserving(
            nextTab == Tab.Editor ? () -> null : () -> this.tabControl,
            false,
            () -> {
                this.tab = nextTab;
                if (nextTab != Tab.Editor) {
                    this.returnTab = nextTab;
                }
                this.error = "";
            });
    }

    private void rebuildPreserving(
        Supplier<@Nullable UiNode> focusTarget,
        boolean preserveScroll,
        Runnable mutation
    ) {
        var host = this.uiHost();
        var previousTarget = focusTarget.get();
        boolean restoreFocus = host != null && previousTarget != null && host.focused() == previousTarget;
        boolean keepKeyboard = host != null && host.isKeyboardFocusVisible();
        double offset = preserveScroll ? this.scrollOffset() : 0.0;

        mutation.run();
        this.rebuild();

        if (preserveScroll) {
            this.restoreScroll(offset);
        }
        if (restoreFocus && host != null) {
            var nextTarget = focusTarget.get();
            if (nextTarget != null) {
                host.focus(nextTarget, keepKeyboard);
            }
        }
    }

    private void updateDismissAllButton() {
        if (this.dismissAllButton == null) {
            return;
        }
        var colors = UiTokens.colors();
        this.dismissAllButton.message(this.confirmingDismissAll
            ? Component.literal("Confirm dismiss all").withStyle(UiStyles.color(colors.warning()))
            : Component.literal("Dismiss all"));
        this.dismissAllButton.tooltip(WidgetTooltips.wrapped(
            this.confirmingDismissAll
                ? "Click again to move all pending alerts to History."
                : "Move these alerts to History and stop their reminders. "
                    + "Repeating watches resume after dismissal."));
    }

    private void refreshTabs() {
        if (this.tab != Tab.Editor && this.tabControl != null) {
            this.tabControl.updateLabel(Tab.Inbox, this.tabLabel(Tab.Inbox));
            this.tabControl.updateLabel(Tab.Active, this.tabLabel(Tab.Active));
            this.tabControl.updateLabel(Tab.History, this.tabLabel(Tab.History));
            this.tabControl.select(this.tab);
            if (this.dismissAllButton != null) {
                boolean hasPending = this.manager.pendingCount() > 0;
                this.dismissAllButton.active(hasPending);
                this.dismissAllButton.visible(hasPending);
                if (this.dismissAllDivider != null) {
                    this.dismissAllDivider.visible(hasPending);
                }
                if (this.dismissAllFooter != null) {
                    this.dismissAllFooter.visible(hasPending);
                }
            }
        }
    }

    private String tabLabel(Tab candidate) {
        return switch (candidate) {
            case Inbox -> "Inbox (" + this.manager.pendingCount() + ")";
            case Active -> "Watching (" + this.manager.alerts().size() + ")";
            case History -> "History (" + this.manager.history().size() + ")";
            case Editor -> "";
        };
    }

    private void captureRevisions() {
        this.marketRevision = this.data.marketChanges().revision();
        this.indexRevision = this.data.indexChanges().revision();
        this.alertRevision = this.manager.changes().revision();
        this.profileModeRevision = this.profileModeChanges.revision();
        this.remoteAccessRevision = this.remoteAccessChanges.revision();
    }

    @Override
    public void tick() {
        super.tick();
        boolean marketChanged = this.marketRevision != this.data.marketChanges().revision();
        boolean indexChanged = this.indexRevision != this.data.indexChanges().revision();
        boolean alertsChanged = this.alertRevision != this.manager.changes().revision();
        boolean accessChanged = this.profileModeRevision != this.profileModeChanges.revision()
            || this.remoteAccessRevision != this.remoteAccessChanges.revision();
        if (!marketChanged && !indexChanged && !alertsChanged && !accessChanged) {
            return;
        }
        this.captureRevisions();
        if (indexChanged && this.editor.product() != null) {
            this.editor.refreshProduct(this.data.refreshIndexedProduct(this.editor.product()));
            if (this.tab == Tab.Editor && !this.editor.searching()) {
                this.editorView.rebuildProductPane();
            }
        }
        if (this.tab != Tab.Editor) {
            if (alertsChanged && this.confirmingDismissAll) {
                this.clearDismissAllConfirm();
                this.updateDismissAllButton();
            }
            if (alertsChanged || indexChanged || accessChanged) {
                this.refreshAlertRows();
            } else if (marketChanged) {
                this.listView.refreshActiveQuotes();
            }
        } else {
            if (marketChanged || indexChanged) {
                this.editorView.refreshSearchResults();
                this.editorView.refreshQuotes();
            }
            this.editorView.refreshPreview();
        }
        this.refreshTabs();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape() && (this.confirmingDismissAll || this.listView.hasArmedDelete())) {
            this.clearDismissAllConfirm();
            this.listView.clearArmedDelete();
            double offset = this.scrollOffset();
            this.rebuild();
            this.restoreScroll(offset);
            return true;
        }
        if (this.tab == Tab.Editor && this.editorView.handleKeyPressed(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    private void clearUiFocus() {
        var host = this.uiHost();
        if (host != null) {
            host.focus(null);
        }
    }

    private void rebuild() {
        var host = this.uiHost();
        if (host == null) {
            return;
        }
        this.clearUiFocus();
        host.root().clearChildren();
        this.build(host.root());
        host.ensureLayout();
    }

    @Override
    public void resize(int width, int height) {
        double offset = this.scrollOffset();
        var searchState = this.editorView.saveSearchViewState();
        super.resize(width, height);
        this.restoreScroll(offset);
        this.editorView.restoreSearchViewState(searchState);
    }

    private double scrollOffset() {
        return this.scroller == null ? 0.0 : this.scroller.scrollOffset();
    }

    private void restoreScroll(double offset) {
        if (this.scroller != null) {
            this.scroller.restoreScrollOffset(offset);
        }
    }

    @Override
    public void onClose() {
        this.editor.reset();
        var target = this.returnScreen();
        if (target != null && target == this.parent) {
            this.returningToParent = true;
            try {
                GameUtils.setScreen(target);
            } finally {
                this.returningToParent = false;
            }
            return;
        }
        GameUtils.setScreen(target);
    }

    @Override
    public void removed() {
        if (!this.returningToParent && this.onAbandonParent != null) {
            this.onAbandonParent.run();
        }
        super.removed();
    }

    private @Nullable Screen returnScreen() {
        if (!this.sameSession() || !this.parentValid.getAsBoolean() || this.parent instanceof ChatScreen) {
            return null;
        }
        if (this.parent instanceof AbstractContainerScreen<?> container
            && (Minecraft.getInstance().player == null
                || Minecraft.getInstance().player.containerMenu != container.getMenu())) {
            return null;
        }
        return this.parent;
    }

    private boolean sameSession() {
        return this.runtime.isRunning()
            && Minecraft.getInstance().level == this.parentLevel
            && Minecraft.getInstance().getConnection() == this.parentConnection
            && this.runtime.sessionGeneration() == this.sessionGeneration;
    }

    private void setError(String error) {
        this.error = error;
        if (this.feedback != null) {
            this.feedback.text(Component.literal(error));
            this.feedback.visible(!error.isEmpty());
        }
    }

    private static String errorMessage(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    enum Tab {
        Editor,
        Active,
        Inbox,
        History
    }
}
