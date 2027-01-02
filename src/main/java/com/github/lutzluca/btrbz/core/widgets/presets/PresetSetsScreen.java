package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiDrawableIcon;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Dedicated UI-first editor for quantity preset groups and name-based item assignments. */
public final class PresetSetsScreen extends UiScreen {
    private static final int SEARCH_LIMIT = 24;
    private static final int TWO_PANE_MIN_WIDTH = 420;
    private static final int LEFT_PANE_WIDTH = 156;

    private final Supplier<@Nullable Screen> returnScreenFactory;
    private final BazaarData bazaarData;
    private final ProfileConfig profileConfig;
    private final Runnable onMutated;
    private final Scope capturedScope;

    private @Nullable String selectedSetId;
    private boolean creatingGroup;
    private boolean renamingGroup;
    private boolean confirmingDelete;
    private boolean confirmingResetShared;
    private String searchQuery = "";
    private String statusMessage = "";
    private @Nullable PendingMoveUndo lastMoveUndo;

    private long presetsRevision;
    private long indexRevision;

    private double savedGroupsScroll;
    private double savedEditorScroll;
    private @Nullable UiScrollView groupsScroller;
    private @Nullable UiScrollView editorScroller;
    private @Nullable UiFlow groupsListHost;
    private @Nullable UiKitButton compactGroupSelector;
    private @Nullable UiFlow scopeBarHost;
    private @Nullable UiFlow quantitiesHost;
    private @Nullable UiFlow itemsListHost;
    private @Nullable UiFlow undoHost;
    private @Nullable UiLabel itemsCountLabel;
    private @Nullable UiLabel footerStatusLabel;
    private @Nullable UiTextBox activeInlineInput;
    private @Nullable UiTextBox quantityInput;
    private @Nullable UiTextBox searchInput;
    private int currentRightPaneWidth = 280;
    private int currentItemsRowWidth = 260;

    public PresetSetsScreen(
        @Nullable Screen parent,
        BazaarData bazaarData,
        ProfileConfig profileConfig,
        Runnable onMutated
    ) {
        this(() -> parent, bazaarData, profileConfig, onMutated);
    }

    public PresetSetsScreen(
        Supplier<@Nullable Screen> returnScreenFactory,
        BazaarData bazaarData,
        ProfileConfig profileConfig,
        Runnable onMutated
    ) {
        super(Component.literal("Quantity Presets"));
        this.returnScreenFactory = Objects.requireNonNull(returnScreenFactory, "returnScreenFactory");
        this.bazaarData = Objects.requireNonNull(bazaarData, "bazaarData");
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig");
        this.onMutated = Objects.requireNonNull(onMutated, "onMutated");
        this.capturedScope = profileConfig.scope();
        this.captureRevisions();
    }

    @Override
    protected void build(UiFlow root) {
        this.groupsScroller = null;
        this.editorScroller = null;
        this.groupsListHost = null;
        this.compactGroupSelector = null;
        this.scopeBarHost = null;
        this.quantitiesHost = null;
        this.itemsListHost = null;
        this.undoHost = null;
        this.itemsCountLabel = null;
        this.footerStatusLabel = null;
        this.activeInlineInput = null;
        this.quantityInput = null;
        this.searchInput = null;

        var colors = UiTokens.colors();
        var data = this.profileConfig.effectiveOrderPresets();
        if (this.selectedSetId != null && data.safeSets().get(this.selectedSetId) == null) {
            this.selectedSetId = null;
            this.renamingGroup = false;
            this.confirmingDelete = false;
        }

        int modalWidth = Math.min(540, Math.max(300, this.width - 28));
        int modalHeight = Math.min(390, Math.min(Math.max(160, this.height - 12), Math.max(220, this.height - 24)));
        boolean twoPane = modalWidth >= TWO_PANE_MIN_WIDTH;

        root.surface(UiSurface.flat(colors.scrim()));
        root.horizontalAlignment(UiAlign.Horizontal.CENTER)
            .verticalAlignment(UiAlign.Vertical.CENTER);

        var card = UiFlow.vertical(UiSizing.fixed(modalWidth), UiSizing.fixed(modalHeight))
            .padding(UiInsets.of(12))
            .gap(8);
        card.surface(UiKitSurfaces.defaultPanel());

        // Top header bar
        this.scopeBarHost = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(4);
        this.refreshScopeHeader();
        card.child(this.scopeBarHost);
        card.child(new UiDivider());

        // Main content area
        int innerWidth = modalWidth - 24;
        if (twoPane) {
            int rightWidth = Math.max(200, innerWidth - LEFT_PANE_WIDTH - 10);
            this.currentRightPaneWidth = rightWidth - 6;
            this.currentItemsRowWidth = rightWidth - 16;

            var columns = UiFlow.horizontal(UiSizing.fill(100), UiSizing.expand(100)).gap(10);
            columns.child(this.buildLeftGroupsPane(LEFT_PANE_WIDTH));
            columns.child(this.buildRightEditorPane(this.currentRightPaneWidth, true));
            card.child(columns);
        } else {
            this.currentRightPaneWidth = innerWidth - 6;
            this.currentItemsRowWidth = innerWidth - 16;
            card.child(this.buildCompactGroupSelector(data));
            card.child(this.buildRightEditorPane(this.currentRightPaneWidth, false));
        }

        // Footer bar
        card.child(new UiDivider());
        var footer = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(8);
        this.footerStatusLabel = new UiLabel(Component.literal(this.statusMessage), colors.textMuted());
        this.footerStatusLabel.horizontalSizing(UiSizing.expand(100));
        footer.child(this.footerStatusLabel);
        footer.child(UiKitButton.primary("Done", this::onClose));
        card.child(footer);

        root.child(card);
        this.captureRevisions();
    }

    @Override
    public void tick() {
        super.tick();
        boolean presetsChanged = this.presetsRevision != this.profileConfig.presetsChanges().revision();
        boolean indexChanged = this.indexRevision != this.bazaarData.indexChanges().revision();
        if (!presetsChanged && !indexChanged) {
            return;
        }
        this.captureRevisions();
        if (presetsChanged) {
            this.refreshInPlace(true);
        } else if (indexChanged) {
            this.refreshItemsListInPlace();
        }
    }

    @Override
    public void resize(int width, int height) {
        if (this.groupsScroller != null) {
            this.savedGroupsScroll = this.groupsScroller.scrollOffset();
        }
        if (this.editorScroller != null) {
            this.savedEditorScroll = this.editorScroller.scrollOffset();
        }
        super.resize(width, height);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (InputCompat.isEscapeKey(event)) {
            if (this.creatingGroup || this.renamingGroup || this.confirmingDelete || this.confirmingResetShared) {
                this.creatingGroup = false;
                this.renamingGroup = false;
                this.confirmingDelete = false;
                this.confirmingResetShared = false;
                this.rebuildFull(FocusTarget.None);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        GameUtils.setScreen(this.returnScreenFactory.get());
    }

    private void captureRevisions() {
        this.presetsRevision = this.profileConfig.presetsChanges().revision();
        this.indexRevision = this.bazaarData.indexChanges().revision();
    }

    private boolean isWritable() {
        return this.profileConfig.scope().equals(this.capturedScope) && this.profileConfig.canWriteActiveScope();
    }

    private void refreshScopeHeader() {
        if (this.scopeBarHost == null) {
            return;
        }
        this.scopeBarHost.clearChildren();
        var colors = UiTokens.colors();
        boolean scopeMatches = this.profileConfig.scope().equals(this.capturedScope);
        boolean writable = this.isWritable();
        boolean overridden = this.capturedScope instanceof Scope.Verified verified
            && this.profileConfig.isOverridden(verified.profileId(), Domain.OrderPresets);

        var top = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(8);
        top.child(new UiLabel(
            Component.literal("Quantity Presets").withStyle(UiStyles.heading()),
            colors.textPrimary()));

        String scopeBadge = this.scopeBadgeText(scopeMatches, overridden);
        var badgeLabel = new UiLabel(
            Component.literal(scopeBadge),
            overridden ? colors.accent() : colors.textMuted());
        badgeLabel.horizontalSizing(UiSizing.expand(100));
        top.child(badgeLabel);

        if (overridden && writable && !this.confirmingResetShared) {
            var resetButton = UiKitButton.subtle("Use Shared", () -> {
                this.confirmingResetShared = true;
                this.refreshScopeHeader();
                this.ensureLayoutNow();
            });
            resetButton.tooltip(WidgetTooltips.wrapped(
                "Reset this profile's preset groups back to shared defaults."));
            top.child(resetButton);
        }
        top.child(UiKitButton.close(Component.literal("Close Quantity Presets"), this::onClose));
        this.scopeBarHost.child(top);

        if (!scopeMatches) {
            this.scopeBarHost.child(new UiWrappedLabel(
                Component.literal("Active SkyBlock profile changed. Reopen this screen to edit the new profile."),
                colors.warning()));
        } else if (!writable) {
            this.scopeBarHost.child(new UiWrappedLabel(
                Component.literal("Your SkyBlock profile hasn't been confirmed yet. Run /profileid, then reopen."),
                colors.warning()));
        } else if (this.confirmingResetShared && this.capturedScope instanceof Scope.Verified verified) {
            var confirmCard = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .padding(UiInsets.of(6))
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);
            confirmCard.surface(UiKitSurfaces.raisedCard());
            var warn = new UiWrappedLabel(
                Component.literal("Replace all local preset groups, quantities, and item assignments with shared "
                    + "defaults?"),
                colors.warning());
            warn.horizontalSizing(UiSizing.expand(100));
            confirmCard.child(warn);
            confirmCard.child(UiKitButton.subtle("Cancel", () -> {
                this.confirmingResetShared = false;
                this.refreshScopeHeader();
                this.ensureLayoutNow();
            }));
            confirmCard.child(UiKitButton.primary("Reset", () -> {
                this.confirmingResetShared = false;
                if (this.profileConfig.scope().equals(this.capturedScope)
                    && this.profileConfig.inherit(verified.profileId(), Domain.OrderPresets)) {
                    this.selectedSetId = null;
                    this.lastMoveUndo = null;
                    this.statusMessage = "Reset preset groups to shared defaults";
                    this.onMutated.run();
                    this.rebuildFull(FocusTarget.None);
                }
            }));
            this.scopeBarHost.child(confirmCard);
        }
    }

    private String scopeBadgeText(boolean scopeMatches, boolean overridden) {
        if (!scopeMatches) {
            return "Profile changed";
        }
        return switch (this.capturedScope) {
            case Scope.OutsideSkyBlock _ -> "Shared defaults";
            case Scope.Unverified _ -> "Profile unverified";
            case Scope.Verified verified -> this.profileConfig.displayLabel(verified.profileId())
                + (overridden ? " (Custom)" : " (Shared defaults)");
        };
    }

    private UiNode buildLeftGroupsPane(int paneWidth) {
        var colors = UiTokens.colors();
        var pane = UiFlow.vertical(UiSizing.fixed(paneWidth), UiSizing.fill(100))
            .padding(UiInsets.of(6))
            .gap(6);
        pane.surface(UiKitSurfaces.subtleCard());
        pane.child(new UiLabel(Component.literal("Groups").withStyle(UiStyles.heading()), colors.textSecondary()));

        this.groupsListHost = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(3);
        this.refreshGroupsListInPlace();

        this.groupsScroller = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), this.groupsListHost)
            .scrollbarThickness(3);
        this.groupsScroller.restoreScrollOffset(this.savedGroupsScroll);
        pane.child(this.groupsScroller);

        pane.child(this.buildNewGroupControl());
        return pane;
    }

    private UiNode buildCompactGroupSelector(OrderPresetsData data) {
        var row = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(4);
        var controls = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        String activeName = data.setDisplayName(this.selectedSetId);
        var selector = UiKitButton.text("Group: " + activeName, () -> {
            var current = this.profileConfig.effectiveOrderPresets();
            var ids = new ArrayList<@Nullable String>();
            ids.add(null);
            ids.addAll(current.safeSets().keySet());
            int idx = ids.indexOf(this.selectedSetId);
            this.selectGroup(ids.get((idx + 1) % ids.size()));
        });
        selector.horizontalSizing(UiSizing.expand(100));
        this.compactGroupSelector = selector;
        controls.child(selector);
        row.child(controls);
        row.child(this.buildNewGroupControl());
        return row;
    }

    private UiNode buildNewGroupControl() {
        boolean writable = this.isWritable();
        if (!this.creatingGroup) {
            var newButton = UiKitButton.text("+ New Group", () -> {
                this.creatingGroup = true;
                this.renamingGroup = false;
                this.confirmingDelete = false;
                this.rebuildFull(FocusTarget.InlineName);
            });
            newButton.sizing(UiSizing.fill(100), UiSizing.fixed(20));
            newButton.active(writable);
            return newButton;
        }

        var box = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(5))
            .gap(4);
        box.surface(UiKitSurfaces.raisedCard());

        var input = new UiTextBox("Group name (e.g. Bulk)")
            .maxLength(OrderPresetsData.MAX_SET_NAME_LENGTH);
        this.activeInlineInput = input;
        Runnable createAction = () -> {
            String raw = input.value();
            var createdId = new String[1];
            var result = this.profileConfig.mutateOrderPresetsFor(this.capturedScope, data -> {
                var created = data.createSet(raw, List.of());
                if (created.isEmpty()) {
                    return false;
                }
                createdId[0] = created.get();
                return true;
            });
            if (result.applied() && createdId[0] != null) {
                this.creatingGroup = false;
                this.selectedSetId = createdId[0];
                this.confirmingDelete = false;
                this.lastMoveUndo = null;
                this.statusMessage = "Created group '" + OrderPresetsData.normalizeSetName(raw) + "'";
                this.onMutated.run();
                this.rebuildFull(FocusTarget.QuantityInput);
            } else {
                input.invalid(true);
                this.statusMessage = "Enter a unique group name (1 to " + OrderPresetsData.MAX_SET_NAME_LENGTH
                    + " characters).";
                this.updateFooterStatus();
            }
        };
        input.onChanged(_ -> input.invalid(false));
        input.onSubmit(createAction);
        box.child(input);

        var buttons = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(4);
        var createBtn = UiKitButton.primary("Create", createAction);
        createBtn.horizontalSizing(UiSizing.expand(100));
        var cancelBtn = UiKitButton.subtle("Cancel", () -> {
            this.creatingGroup = false;
            this.rebuildFull(FocusTarget.None);
        });
        buttons.child(createBtn).child(cancelBtn);
        box.child(buttons);
        return box;
    }

    private void refreshGroupsListInPlace() {
        var data = this.profileConfig.effectiveOrderPresets();
        if (this.compactGroupSelector != null) {
            this.compactGroupSelector.message(Component.literal("Group: " + data.setDisplayName(this.selectedSetId)));
        }
        if (this.groupsListHost == null) {
            return;
        }
        this.groupsListHost.clearChildren();
        int defaultQtyCount = OrderPresetsComponent.normalizeConfiguredVolumes(data.volumes()).size();
        this.groupsListHost.child(new GroupRow(
            OrderPresetsData.DEFAULT_SET_NAME,
            formatQuantityCount(defaultQtyCount) + ", fallback",
            this.selectedSetId == null,
            () -> this.selectGroup(null)));

        for (var entry : data.safeSets().entrySet()) {
            var set = entry.getValue();
            if (set == null) {
                continue;
            }
            String id = entry.getKey();
            int qtyCount = set.volumes().size();
            int assignedCount = data.assignmentCount(id);
            String subtitle = formatQuantityCount(qtyCount) + ", " + formatItemCount(assignedCount);
            this.groupsListHost.child(new GroupRow(
                set.name(),
                subtitle,
                id.equals(this.selectedSetId),
                () -> this.selectGroup(id)));
        }
    }

    private UiNode buildRightEditorPane(int paneWidth, boolean twoPane) {
        var colors = UiTokens.colors();
        var data = this.profileConfig.effectiveOrderPresets();
        boolean writable = this.isWritable();
        boolean isDefault = this.selectedSetId == null;
        String groupName = data.setDisplayName(this.selectedSetId);

        var pane = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(0, 0, 0, 6))
            .gap(7);

        // Group header + actions
        if (!isDefault && this.renamingGroup) {
            var renameRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(4);
            var renameInput = new UiTextBox("Group name")
                .maxLength(OrderPresetsData.MAX_SET_NAME_LENGTH)
                .value(groupName);
            renameInput.horizontalSizing(UiSizing.expand(100));
            this.activeInlineInput = renameInput;

            Runnable saveRename = () -> {
                String raw = renameInput.value();
                String normalized = OrderPresetsData.normalizeSetName(raw);
                if (normalized != null && normalized.equals(groupName)) {
                    this.renamingGroup = false;
                    this.rebuildFull(FocusTarget.None);
                    return;
                }
                var result = this.profileConfig.mutateOrderPresetsFor(
                    this.capturedScope,
                    target -> target.renameSet(this.selectedSetId, raw));
                if (result.applied()) {
                    this.renamingGroup = false;
                    this.statusMessage = "Renamed group to '" + normalized + "'";
                    this.onMutated.run();
                    this.rebuildFull(FocusTarget.None);
                } else {
                    renameInput.invalid(true);
                }
            };
            renameInput.onChanged(_ -> renameInput.invalid(false));
            renameInput.onSubmit(saveRename);
            renameRow.child(renameInput);
            renameRow.child(UiKitButton.primary("Save", saveRename));
            renameRow.child(UiKitButton.subtle("Cancel", () -> {
                this.renamingGroup = false;
                this.rebuildFull(FocusTarget.None);
            }));
            pane.child(renameRow);
        } else {
            var headerRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(4);
            var nameLabel = new UiLabel(
                Component.literal(groupName).withStyle(UiStyles.heading()),
                colors.textPrimary());
            nameLabel.horizontalSizing(UiSizing.expand(100));
            headerRow.child(nameLabel);

            if (!isDefault) {
                var renameBtn = UiKitButton.subtle("Rename", () -> {
                    this.renamingGroup = true;
                    this.creatingGroup = false;
                    this.confirmingDelete = false;
                    this.rebuildFull(FocusTarget.InlineName);
                });
                renameBtn.active(writable);
                headerRow.child(renameBtn);
            }

            var dupBtn = UiKitButton.subtle("Duplicate", () -> {
                var createdId = new String[1];
                var result = this.profileConfig.mutateOrderPresetsFor(this.capturedScope, target -> {
                    var created = target.duplicateSet(this.selectedSetId);
                    if (created.isEmpty()) {
                        return false;
                    }
                    createdId[0] = created.get();
                    return true;
                });
                if (result.applied() && createdId[0] != null) {
                    this.selectedSetId = createdId[0];
                    this.renamingGroup = true;
                    this.creatingGroup = false;
                    this.confirmingDelete = false;
                    this.lastMoveUndo = null;
                    this.statusMessage = "Duplicated quantities into new group";
                    this.onMutated.run();
                    this.rebuildFull(FocusTarget.InlineName);
                }
            });
            dupBtn.active(writable);
            dupBtn
                .tooltip(WidgetTooltips.wrapped("Copy quantities into a new group without copying item assignments."));
            headerRow.child(dupBtn);

            if (!isDefault) {
                var deleteBtn = UiKitButton.subtle("Delete", () -> {
                    this.confirmingDelete = true;
                    this.renamingGroup = false;
                    this.rebuildFull(FocusTarget.None);
                });
                deleteBtn.active(writable);
                headerRow.child(deleteBtn);
            }
            pane.child(headerRow);
        }

        if (isDefault) {
            pane.child(new UiWrappedLabel(
                Component.literal("Used for all unassigned items. Max and Clipboard stay global."),
                colors.textMuted()));
        } else if (this.confirmingDelete) {
            int assignedCount = data.assignmentCount(this.selectedSetId);
            var deleteCard = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .padding(UiInsets.of(6))
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);
            deleteCard.surface(UiKitSurfaces.raisedCard());
            String consequence = assignedCount > 0
                ? "Delete " + groupName + "? " + formatItemCount(assignedCount) + " will return to Default."
                : "Delete " + groupName + "?";
            var warn = new UiWrappedLabel(Component.literal(consequence), colors.warning());
            warn.horizontalSizing(UiSizing.expand(100));
            deleteCard.child(warn);
            deleteCard.child(UiKitButton.subtle("Cancel", () -> {
                this.confirmingDelete = false;
                this.rebuildFull(FocusTarget.None);
            }));
            deleteCard.child(UiKitButton.primary("Delete", () -> {
                String toDelete = this.selectedSetId;
                var result = this.profileConfig.mutateOrderPresetsFor(
                    this.capturedScope,
                    target -> target.deleteSet(toDelete));
                this.confirmingDelete = false;
                if (result.applied()) {
                    this.selectedSetId = null;
                    this.lastMoveUndo = null;
                    this.statusMessage = "Deleted group '" + groupName + "'";
                    this.onMutated.run();
                    this.rebuildFull(FocusTarget.None);
                }
            }));
            pane.child(deleteCard);
        }

        pane.child(new UiDivider());

        // Quantities section
        var qtyHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        qtyHeader.child(new UiLabel(Component.literal("Quantities"), colors.textSecondary()));
        if (!isDefault) {
            qtyHeader.child(UiFlow.spacer());
            qtyHeader.child(new UiLabel(Component.literal("Max & Clipboard stay global"), colors.textMuted()));
        }
        pane.child(qtyHeader);

        this.quantitiesHost = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(4);
        pane.child(this.quantitiesHost);

        var addQtyInput = new UiTextBox("Add quantity (e.g. 64, 1k)")
            .maxLength(12)
            .insertionFilter(OrderPresetsWidgetSettings::isAllowedInput);
        addQtyInput.horizontalSizing(UiSizing.expand(100));
        addQtyInput.editable(writable);
        this.quantityInput = addQtyInput;

        Runnable submitQuantity = () -> {
            String raw = addQtyInput.value();
            if (raw.isBlank()) {
                addQtyInput.invalid(false);
                return;
            }
            var parsed = OrderPresetsWidgetSettings.parsePresetVolume(raw);
            if (parsed.isEmpty()) {
                addQtyInput.invalid(true);
                this.statusMessage = "Invalid quantity. Enter a positive whole number such as 64 or 1k.";
                this.updateFooterStatus();
                return;
            }
            int volume = parsed.getAsInt();
            var result = this.profileConfig.mutateOrderPresetsFor(
                this.capturedScope,
                target -> target.mutateSetVolumes(
                    this.selectedSetId,
                    volumes -> OrderPresetsComponent.addVolume(volumes, volume)));
            addQtyInput.invalid(false);
            if (result.applied()) {
                addQtyInput.value("");
                this.statusMessage = "Added " + BazaarWidgetViewData.formatInt(volume) + " to " + groupName;
                this.onMutated.run();
                this.refreshInPlace(false);
            } else if (result.rejected()) {
                this.statusMessage = "Active profile changed or unverified. Reopen to edit.";
                this.rebuildFull(FocusTarget.None);
            } else {
                addQtyInput.value("");
                this.statusMessage = BazaarWidgetViewData.formatInt(volume) + " is already in " + groupName;
                this.updateFooterStatus();
            }
        };
        addQtyInput.onChanged(text -> addQtyInput.invalid(!text.isBlank()
            && OrderPresetsWidgetSettings.parsePresetVolume(text).isEmpty()));
        addQtyInput.onSubmit(submitQuantity);

        var addQtyBtn = UiKitButton.primary("Add", submitQuantity);
        addQtyBtn.verticalSizing(UiSizing.fixed(22));
        addQtyBtn.active(writable);
        pane.child(UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4)
            .child(addQtyInput)
            .child(addQtyBtn));

        this.refreshQuantitiesInPlace(paneWidth);

        // Items assignment section (for custom groups only)
        if (!isDefault) {
            pane.child(new UiDivider());
            var itemsHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);
            itemsHeader.child(new UiLabel(Component.literal("Items"), colors.textSecondary()));
            itemsHeader.child(UiFlow.spacer());
            this.itemsCountLabel = new UiLabel(Component.empty(), colors.textMuted());
            itemsHeader.child(this.itemsCountLabel);
            pane.child(itemsHeader);

            this.undoHost = UiFlow.vertical(UiSizing.fill(100), UiSizing.content());
            pane.child(this.undoHost);

            var searchBox = new UiTextBox("Search items by name to assign...")
                .maxLength(100)
                .value(this.searchQuery);
            searchBox.onChanged(next -> {
                this.searchQuery = next;
                this.refreshItemsListInPlace();
                this.ensureLayoutNow();
            });
            this.searchInput = searchBox;
            pane.child(searchBox);

            this.itemsListHost = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(3);
            pane.child(this.itemsListHost);

            this.refreshUndoBannerInPlace();
            this.refreshItemsListInPlace();
        }

        this.editorScroller = new UiScrollView(
            twoPane ? UiSizing.expand(100) : UiSizing.fill(100),
            twoPane ? UiSizing.fill(100) : UiSizing.expand(100),
            pane).scrollbarThickness(3);
        this.editorScroller.restoreScrollOffset(this.savedEditorScroll);
        return this.editorScroller;
    }

    private void refreshQuantitiesInPlace(int availableWidth) {
        if (this.quantitiesHost == null) {
            return;
        }
        this.quantitiesHost.clearChildren();
        var colors = UiTokens.colors();
        var data = this.profileConfig.effectiveOrderPresets();
        boolean writable = this.isWritable();
        var volumes = OrderPresetsComponent.normalizeConfiguredVolumes(
            data.volumesForSet(this.selectedSetId).orElse(List.of()));

        if (volumes.isEmpty()) {
            var emptyRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);
            emptyRow.child(new UiLabel(
                Component.literal(this.selectedSetId == null
                    ? "No custom quantities yet"
                    : "No custom quantities (Max & Clipboard only)"),
                colors.textMuted()));
            if (this.selectedSetId != null && writable && !data.volumes().isEmpty()) {
                emptyRow.child(UiFlow.spacer());
                emptyRow.child(UiKitButton.subtle("Copy Default quantities", () -> {
                    var defaults = List.copyOf(data.volumes());
                    var result = this.profileConfig.mutateOrderPresetsFor(
                        this.capturedScope,
                        target -> target.mutateSetVolumes(this.selectedSetId, list -> {
                            list.clear();
                            list.addAll(defaults);
                            return true;
                        }));
                    if (result.applied()) {
                        this.statusMessage = "Copied Default quantities";
                        this.onMutated.run();
                        this.refreshInPlace(false);
                    }
                }));
            }
            this.quantitiesHost.child(emptyRow);
            return;
        }

        var font = Minecraft.getInstance().font;
        int maxRowWidth = Math.max(120, availableWidth - 8);
        var currentRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(4);
        int usedWidth = 0;

        for (int amount : volumes) {
            String formatted = BazaarWidgetViewData.formatInt(amount);
            int chipWidth = font.width(formatted) + 26;
            if (usedWidth > 0 && usedWidth + chipWidth > maxRowWidth) {
                this.quantitiesHost.child(currentRow);
                currentRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content()).gap(4);
                usedWidth = 0;
            }
            currentRow.child(this.buildQuantityChip(amount, formatted, writable));
            usedWidth += chipWidth + 4;
        }
        this.quantitiesHost.child(currentRow);
    }

    private UiNode buildQuantityChip(int amount, String formatted, boolean writable) {
        var chip = UiFlow.horizontal(UiSizing.content(), UiSizing.fixed(18))
            .padding(UiInsets.of(1, 1, 6, 2))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(2);
        chip.surface(UiKitSurfaces.raisedCard());
        var label = new UiLabel(
            Component.literal(formatted).withStyle(UiStyles.quantity()),
            UiTokens.colors().textPrimary());
        label.margins(UiInsets.of(1, 0, 0, 0));
        chip.child(label);
        var remove = UiKitButton.compactIcon(
            UiIcons.CLOSE,
            9,
            Component.literal("Remove " + formatted),
            () -> {
                var result = this.profileConfig.mutateOrderPresetsFor(
                    this.capturedScope,
                    target -> target.mutateSetVolumes(
                        this.selectedSetId,
                        volumes -> OrderPresetsComponent.removeVolume(volumes, amount)));
                if (result.applied()) {
                    this.statusMessage = "Removed " + formatted;
                    this.onMutated.run();
                    this.refreshInPlace(false);
                }
            });
        remove.active(writable);
        chip.child(remove);
        return chip;
    }

    private void refreshUndoBannerInPlace() {
        if (this.undoHost == null) {
            return;
        }
        this.undoHost.clearChildren();
        if (this.lastMoveUndo == null || !this.isWritable()) {
            return;
        }
        var undo = this.lastMoveUndo;
        var colors = UiTokens.colors();
        var banner = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(5))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        banner.surface(UiKitSurfaces.raisedCard());
        var text = new UiWrappedLabel(
            Component.literal("Moved " + undo.productDisplayName() + " from " + undo.previousGroupName() + "."),
            colors.textSecondary());
        text.horizontalSizing(UiSizing.expand(100));
        banner.child(text);
        banner.child(UiKitButton.subtle("Undo", () -> {
            var result = this.profileConfig.mutateOrderPresetsFor(
                this.capturedScope,
                target -> target.assign(undo.productId(), undo.previousSetId()));
            this.lastMoveUndo = null;
            if (result.applied()) {
                this.statusMessage = "Restored " + undo.productDisplayName() + " to " + undo.previousGroupName();
                this.onMutated.run();
            }
            this.refreshInPlace(false);
        }));
        banner.child(UiKitButton.compactIcon(UiIcons.CLOSE, 6, Component.literal("Dismiss"), () -> {
            this.lastMoveUndo = null;
            this.refreshUndoBannerInPlace();
            this.ensureLayoutNow();
        }));
        this.undoHost.child(banner);
    }

    private void refreshItemsListInPlace() {
        if (this.itemsListHost == null || this.selectedSetId == null) {
            return;
        }
        if (this.editorScroller != null) {
            this.savedEditorScroll = this.editorScroller.scrollOffset();
        }
        this.itemsListHost.clearChildren();
        var colors = UiTokens.colors();
        var data = this.profileConfig.effectiveOrderPresets();
        boolean writable = this.isWritable();
        String groupId = this.selectedSetId;
        String groupName = data.setDisplayName(groupId);

        int assignedCount = data.assignmentCount(groupId);
        if (this.itemsCountLabel != null) {
            this.itemsCountLabel.text(Component.literal(formatItemCount(assignedCount)));
        }

        String trimmedQuery = this.searchQuery == null ? "" : this.searchQuery.trim();
        if (trimmedQuery.isEmpty()) {
            var assigned = new ArrayList<AssignedDisplayItem>();
            for (String productId : data.assignedItems(groupId)) {
                var resolved = this.bazaarData.resolveProductId(productId);
                if (resolved.isPresent()) {
                    var product = resolved.get();
                    assigned.add(new AssignedDisplayItem(
                        product.productId(),
                        product.strippedName(),
                        product.formattedName(),
                        this.bazaarData.productStack(product)));
                } else {
                    String friendly = humanizeFallbackName(productId);
                    assigned.add(new AssignedDisplayItem(
                        productId,
                        friendly,
                        friendly,
                        Optional.empty()));
                }
            }
            assigned.sort(Comparator.comparing(AssignedDisplayItem::strippedName, String.CASE_INSENSITIVE_ORDER));
            if (assigned.isEmpty()) {
                this.itemsListHost.child(new UiWrappedLabel(
                    Component.literal("No items assigned yet. Search by name above to add items to " + groupName + "."),
                    colors.textMuted()));
            } else {
                for (var item : assigned) {
                    this.itemsListHost.child(new ItemChecklistRow(
                        item.icon(),
                        item.formattedName(),
                        UiIcons.CHECK,
                        "Assigned",
                        colors.accent(),
                        "Click to return " + item.strippedName() + " to Default",
                        this.currentItemsRowWidth,
                        writable,
                        () -> this.toggleItemMembership(item.productId(), item.strippedName(), groupId)));
                }
            }
        } else {
            var matches = this.bazaarData.searchIndexedProducts(trimmedQuery, SEARCH_LIMIT);
            if (matches.isEmpty()) {
                String emptyText = this.bazaarData.allProducts().isEmpty()
                    ? "Item catalog is still loading. Try again in a moment."
                    : "No Bazaar items match '" + trimmedQuery + "'.";
                this.itemsListHost.child(new UiWrappedLabel(Component.literal(emptyText), colors.textMuted()));
            } else {
                for (var product : matches) {
                    var currentAssignedSet = data.resolvedSetId(product.productId()).orElse(null);
                    UiDrawableIcon badgeIcon;
                    String badge;
                    int badgeColor;
                    String tip;
                    if (groupId.equals(currentAssignedSet)) {
                        badgeIcon = UiIcons.CHECK;
                        badge = "Assigned";
                        badgeColor = colors.accent();
                        tip = "In " + groupName + ". Click to return to Default.";
                    } else if (currentAssignedSet != null) {
                        String otherName = data.setDisplayName(currentAssignedSet);
                        badgeIcon = UiIcons.ARROW_RIGHT;
                        badge = otherName;
                        badgeColor = colors.warning();
                        tip = "Currently in " + otherName + ". Click to move to " + groupName + ".";
                    } else {
                        badgeIcon = UiIcons.PLUS;
                        badge = "Add";
                        badgeColor = colors.textMuted();
                        tip = "Click to assign " + product.strippedName() + " to " + groupName + ".";
                    }
                    this.itemsListHost.child(new ItemChecklistRow(
                        this.bazaarData.productStack(product),
                        product.formattedName(),
                        badgeIcon,
                        badge,
                        badgeColor,
                        tip,
                        this.currentItemsRowWidth,
                        writable,
                        () -> this.toggleItemMembership(product.productId(), product.strippedName(), groupId)));
                }
            }
        }

        if (this.editorScroller != null) {
            this.editorScroller.restoreScrollOffset(this.savedEditorScroll);
        }
    }

    private void toggleItemMembership(String productId, String displayName, String targetGroupId) {
        if (!this.isWritable()) {
            return;
        }
        var snapshot = this.profileConfig.effectiveOrderPresets();
        var currentSetId = snapshot.resolvedSetId(productId).orElse(null);
        String targetGroupName = snapshot.setDisplayName(targetGroupId);

        if (targetGroupId.equals(currentSetId)) {
            var result = this.profileConfig.mutateOrderPresetsFor(
                this.capturedScope,
                target -> target.unassign(productId));
            if (result.applied()) {
                this.lastMoveUndo = null;
                this.statusMessage = "Returned " + displayName + " to Default";
                this.onMutated.run();
                this.refreshInPlace(false);
            }
            return;
        }

        String previousGroupName = currentSetId != null ? snapshot.setDisplayName(currentSetId) : null;
        var result = this.profileConfig.mutateOrderPresetsFor(
            this.capturedScope,
            target -> target.assign(productId, targetGroupId));
        if (result.applied()) {
            if (currentSetId != null && previousGroupName != null) {
                this.lastMoveUndo = new PendingMoveUndo(productId, displayName, currentSetId, previousGroupName);
                this.statusMessage = "Moved " + displayName + " from " + previousGroupName + " to " + targetGroupName;
            } else {
                this.lastMoveUndo = null;
                this.statusMessage = "Assigned " + displayName + " to " + targetGroupName;
            }
            this.onMutated.run();
            this.refreshInPlace(false);
        }
    }

    private void selectGroup(@Nullable String nextSetId) {
        if (Objects.equals(this.selectedSetId, nextSetId)) {
            return;
        }
        this.selectedSetId = nextSetId;
        this.creatingGroup = false;
        this.renamingGroup = false;
        this.confirmingDelete = false;
        this.rebuildFull(FocusTarget.None, true);
    }

    private void refreshInPlace(boolean checkRemovedSelection) {
        if (!this.profileConfig.scope().equals(this.capturedScope)) {
            this.rebuildFull(FocusTarget.None);
            return;
        }
        if (checkRemovedSelection && this.selectedSetId != null
            && this.profileConfig.effectiveOrderPresets().safeSets().get(this.selectedSetId) == null) {
            this.selectedSetId = null;
            this.rebuildFull(FocusTarget.None);
            return;
        }
        this.refreshScopeHeader();
        this.refreshGroupsListInPlace();
        this.refreshQuantitiesInPlace(this.currentRightPaneWidth);
        this.refreshUndoBannerInPlace();
        this.refreshItemsListInPlace();
        this.updateFooterStatus();
        this.ensureLayoutNow();
    }

    private void updateFooterStatus() {
        if (this.footerStatusLabel != null) {
            this.footerStatusLabel.text(Component.literal(this.statusMessage));
        }
    }

    private void ensureLayoutNow() {
        var host = this.uiHost();
        if (host != null) {
            host.ensureLayout();
        }
    }

    private void rebuildFull(FocusTarget focusTarget) {
        this.rebuildFull(focusTarget, false);
    }

    private void rebuildFull(FocusTarget focusTarget, boolean resetEditorScroll) {
        var host = this.uiHost();
        if (host == null) {
            return;
        }
        if (this.groupsScroller != null) {
            this.savedGroupsScroll = this.groupsScroller.scrollOffset();
        }
        if (resetEditorScroll) {
            this.savedEditorScroll = 0.0;
        } else if (this.editorScroller != null) {
            this.savedEditorScroll = this.editorScroller.scrollOffset();
        }
        host.focus(null);
        host.root().clearChildren();
        this.build(host.root());
        host.ensureLayout();
        switch (focusTarget) {
            case InlineName -> {
                if (this.activeInlineInput != null) {
                    host.focus(this.activeInlineInput);
                }
            }
            case QuantityInput -> {
                if (this.quantityInput != null) {
                    host.focus(this.quantityInput);
                }
            }
            case SearchInput -> {
                if (this.searchInput != null) {
                    host.focus(this.searchInput);
                }
            }
            case None -> {
            }
        }
    }

    static String humanizeFallbackName(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return "Unavailable item";
        }
        var out = new StringBuilder();
        boolean capitalizeNext = true;
        for (int i = 0; i < rawId.length(); i++) {
            char ch = rawId.charAt(i);
            if (ch == '_' || ch == ':' || ch == '-') {
                if (!out.isEmpty() && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                }
                capitalizeNext = true;
            } else {
                out.append(capitalizeNext ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
                capitalizeNext = false;
            }
        }
        String result = out.toString().trim();
        return result.isEmpty() ? "Unavailable item" : result;
    }

    private static String formatQuantityCount(int count) {
        return count + (count == 1 ? " quantity" : " quantities");
    }

    private static String formatItemCount(int count) {
        return count + (count == 1 ? " item" : " items");
    }

    private enum FocusTarget {
        None,
        InlineName,
        QuantityInput,
        SearchInput
    }

    private record AssignedDisplayItem(
        String productId,
        String strippedName,
        String formattedName,
        Optional<ItemStack> icon
    ) {}

    private record PendingMoveUndo(
        String productId,
        String productDisplayName,
        String previousSetId,
        String previousGroupName
    ) {}

    private static final class GroupRow extends UiFlow {
        private final boolean selected;
        private final Runnable onSelect;

        private GroupRow(String title, String subtitle, boolean selected, Runnable onSelect) {
            super(Axis.VERTICAL, UiSizing.fill(100), UiSizing.content());
            this.selected = selected;
            this.onSelect = onSelect;
            this.padding(UiInsets.of(4, 4, 8, 6));
            this.gap(2);
            this.cursor(CursorTypes.POINTING_HAND);
            var colors = UiTokens.colors();

            this.child(new UiLabel(
                Component.literal(title).withStyle(selected ? UiStyles.action() : UiStyles.heading()),
                colors.textPrimary()).maxWidth(LEFT_PANE_WIDTH - 22));
            this.child(new UiLabel(Component.literal(subtitle), colors.textMuted()).maxWidth(LEFT_PANE_WIDTH - 22));
        }

        @Override
        public boolean canFocus() {
            return true;
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (InputCompat.isPrimaryClick(event)) {
                this.onSelect.run();
                return true;
            }
            return false;
        }

        @Override
        public boolean onKeyPress(KeyEvent event) {
            if (InputCompat.isConfirmKey(event)) {
                this.onSelect.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            var colors = UiTokens.colors();
            if (this.selected) {
                UiKitSurfaces.drawRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, colors.rowSelected(), 3);
                graphics.fill(this.x + 2, this.y + 4, this.x + 4, this.y + this.height - 4, colors.accent());
            } else if (this.isInBoundingBox(mouseX, mouseY) || this.isFocused()) {
                UiKitSurfaces.drawRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, colors.rowHover(), 3);
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }

    private static final class ItemChecklistRow extends UiFlow {
        private final boolean interactive;
        private final Runnable onToggle;

        private ItemChecklistRow(
            Optional<ItemStack> icon,
            String formattedName,
            @Nullable UiDrawableIcon statusIcon,
            String statusText,
            int statusColor,
            String tooltipText,
            int availableWidth,
            boolean interactive,
            Runnable onToggle
        ) {
            super(Axis.HORIZONTAL, UiSizing.fill(100), UiSizing.content());
            this.interactive = interactive;
            this.onToggle = onToggle;
            this.padding(UiInsets.both(5, 3));
            this.gap(5);
            this.verticalAlignment(UiAlign.Vertical.CENTER);
            if (interactive) {
                this.cursor(CursorTypes.POINTING_HAND);
            }
            this.tooltip(WidgetTooltips.wrapped(tooltipText));

            var font = Minecraft.getInstance().font;
            int badgeIconSpace = statusIcon != null ? 10 : 0;
            int badgeWidth = Math.min(100, font.width(statusText) + 4);
            int iconSpace = icon.isPresent() ? 22 : 0;
            int nameWidth = Math.max(50, availableWidth - iconSpace - badgeWidth - badgeIconSpace - 20);

            icon.ifPresent(stack -> this.child(new UiItem(stack, 16)));
            this.child(new UiLabel(UiStyles.productName(formattedName), UiTokens.colors().textPrimary())
                .maxWidth(nameWidth));
            this.child(UiFlow.spacer());
            if (statusIcon != null) {
                this.child(UiIconView.tinted(statusIcon, 7, 7, () -> statusColor));
            }
            this.child(new UiLabel(Component.literal(statusText), statusColor).maxWidth(badgeWidth));
        }

        @Override
        public boolean canFocus() {
            return this.interactive;
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.interactive && InputCompat.isPrimaryClick(event)) {
                this.onToggle.run();
                return true;
            }
            return false;
        }

        @Override
        public boolean onKeyPress(KeyEvent event) {
            if (this.interactive && InputCompat.isConfirmKey(event)) {
                this.onToggle.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            if (this.interactive && (this.isInBoundingBox(mouseX, mouseY) || this.isFocused())) {
                UiKitSurfaces.drawRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, UiTokens.colors().rowHover(), 3);
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }
}
