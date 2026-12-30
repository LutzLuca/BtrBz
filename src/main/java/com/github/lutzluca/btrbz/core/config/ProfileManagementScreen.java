package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Domain;
import com.github.lutzluca.btrbz.core.config.ProfileConfig.Scope;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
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
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Clean, stable side-by-side manager for per-profile Bazaar settings and shared defaults. */
public final class ProfileManagementScreen extends UiScreen {
    private static final String LEGACY_SOURCE_KEY = "__legacy__";
    private static final int ROW_HEIGHT = 20;
    private static final int SETTING_COL_WIDTH = 98;
    private static final int RESET_COL_WIDTH = 46;

    private final @Nullable Screen parent;
    private final ProfileConfig profileConfig;
    private final ProfileTracker profileTracker;
    private final Consumer<@Nullable Domain> onDomainMutated;
    private final Scope capturedScope;
    private boolean pendingParentModeEdit;
    private boolean pendingParentTaxEdit;

    private @Nullable UiScrollView scroller;
    private double savedScrollOffset;
    private @Nullable String selectedSourceKey;
    private PendingConfirm pendingConfirm = PendingConfirm.None;
    private String feedback = "";
    private boolean scopeMatchedOnBuild = true;

    public ProfileManagementScreen(
        @Nullable Screen parent,
        ProfileConfig profileConfig,
        ProfileTracker profileTracker,
        Consumer<@Nullable Domain> onDomainMutated
    ) {
        this(parent, profileConfig, profileTracker, false, false, onDomainMutated);
    }

    public ProfileManagementScreen(
        @Nullable Screen parent,
        ProfileConfig profileConfig,
        ProfileTracker profileTracker,
        boolean pendingParentModeEdit,
        boolean pendingParentTaxEdit,
        Consumer<@Nullable Domain> onDomainMutated
    ) {
        super(Component.literal("SkyBlock Profiles"));
        this.parent = parent;
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig");
        this.profileTracker = Objects.requireNonNull(profileTracker, "profileTracker");
        this.pendingParentModeEdit = pendingParentModeEdit;
        this.pendingParentTaxEdit = pendingParentTaxEdit;
        this.onDomainMutated = Objects.requireNonNull(onDomainMutated, "onDomainMutated");
        this.capturedScope = profileConfig.scope();
    }

    @Override
    protected void build(UiFlow root) {
        var colors = UiTokens.colors();
        int modalWidth = Math.min(480, Math.max(300, this.width - 28));
        int modalHeight = Math.min(370, Math.max(220, this.height - 24));

        root.surface(UiSurface.flat(colors.scrim()));
        root.horizontalAlignment(UiAlign.Horizontal.CENTER)
            .verticalAlignment(UiAlign.Vertical.CENTER);

        var card = UiFlow.vertical(UiSizing.fixed(modalWidth), UiSizing.fixed(modalHeight))
            .padding(UiInsets.of(12))
            .gap(8);
        card.surface(UiKitSurfaces.defaultPanel());

        // Header bar
        var header = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(8);
        var title = new UiLabel(
            Component.literal("SkyBlock Profiles").withStyle(UiStyles.heading()),
            colors.textPrimary());
        title.horizontalSizing(UiSizing.expand(100));
        header.child(title);
        header.child(UiKitButton.close(Component.literal("Close SkyBlock Profiles"), this::onClose));
        card.child(header);

        boolean scopeMatches = this.profileConfig.scope().equals(this.capturedScope);
        this.scopeMatchedOnBuild = scopeMatches;
        UUID activeProfileId = this.capturedScope instanceof Scope.Verified verified ? verified.profileId() : null;
        boolean writable = scopeMatches && this.profileConfig.canWriteActiveScope();

        card.child(new UiLabel(
            Component.literal(this.buildSubtitle(activeProfileId, scopeMatches)),
            colors.textSecondary()));

        if (!scopeMatches) {
            card.child(new UiWrappedLabel(
                Component.literal("Your SkyBlock profile changed. Reopen this screen to edit the new profile."),
                colors.warning()));
        } else if (!writable) {
            card.child(new UiWrappedLabel(
                Component.literal("Profile not confirmed yet. Run /profileid in chat, then reopen."),
                colors.warning()));
        } else if (this.pendingParentModeEdit || this.pendingParentTaxEdit) {
            card.child(new UiWrappedLabel(
                Component.literal("Unsaved Profile Mode or Tax changes are waiting in Settings. "
                    + "Save Changes there first, or use Reset or Copy below to replace them."),
                colors.warning()));
        }

        card.child(new UiDivider());

        var body = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(8);

        if (this.profileConfig.shouldPromptLegacyImport()) {
            body.child(this.buildLegacyBanner(activeProfileId, writable));
        }

        body.child(this.buildSettingsCard(activeProfileId, writable));

        if (activeProfileId != null && writable) {
            body.child(this.buildQuickActionsCard(activeProfileId));
        }

        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), body)
            .scrollbarThickness(3);
        this.scroller.restoreScrollOffset(this.savedScrollOffset);
        card.child(this.scroller);

        // Wrapped footer status bar so confirmation explanations never ellipsize
        card.child(new UiDivider());
        String footerText = this.feedback.isBlank() ? this.defaultHint(activeProfileId) : this.feedback;
        var footerLabel = new UiWrappedLabel(
            Component.literal(footerText),
            this.feedback.isBlank() ? colors.textMuted() : colors.accent());
        card.child(footerLabel);

        root.child(card);
    }

    @Override
    public void tick() {
        super.tick();
        boolean scopeMatches = this.profileConfig.scope().equals(this.capturedScope);
        if (scopeMatches != this.scopeMatchedOnBuild) {
            if (this.pendingConfirm != PendingConfirm.None) {
                this.pendingConfirm = PendingConfirm.None;
                this.feedback = "";
            }
            this.rebuild();
        }
    }

    @Override
    public void resize(int width, int height) {
        if (this.scroller != null) {
            this.savedScrollOffset = this.scroller.scrollOffset();
        }
        super.resize(width, height);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (InputCompat.isEscapeKey(event) && this.pendingConfirm != PendingConfirm.None) {
            this.pendingConfirm = PendingConfirm.None;
            this.feedback = "";
            this.rebuild();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        GameUtils.setScreen(this.parent);
    }

    private String buildSubtitle(@Nullable UUID activeProfileId, boolean scopeMatches) {
        if (!scopeMatches) {
            return "Active profile changed";
        }
        if (activeProfileId != null) {
            return this.profileConfig.displayLabel(activeProfileId)
                + " (" + this.profileTracker.effectiveMode().label() + ")";
        }
        if (this.capturedScope instanceof Scope.Unverified) {
            return "Waiting for SkyBlock profile verification";
        }
        return "Outside SkyBlock (editing shared defaults)";
    }

    private String defaultHint(@Nullable UUID activeProfileId) {
        if (activeProfileId != null) {
            return "Highlighted values are custom to " + this.profileConfig.displayLabel(activeProfileId)
                + ". Muted values follow shared defaults.";
        }
        return "Shared defaults apply to every profile that has not customized a setting.";
    }

    private UiNode buildLegacyBanner(@Nullable UUID activeProfileId, boolean writable) {
        var colors = UiTokens.colors();
        var banner = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(8))
            .gap(5);
        banner.surface(UiKitSurfaces.borderedCard(
            colors.surfaceRaised(),
            UiTokens.withAlpha(colors.accent(), 0.55),
            UiTokens.density().panelRadius()));

        banner.child(new UiLabel(
            Component.literal("Previous settings found").withStyle(UiStyles.heading()),
            colors.accent()));
        String summary = this.profileConfig.legacySummary();
        if (!summary.isBlank()) {
            banner.child(new UiWrappedLabel(Component.literal(summary), colors.textSecondary()));
        }

        var actions = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT)).gap(6);
        if (activeProfileId != null && writable) {
            String label = this.profileConfig.displayLabel(activeProfileId);
            var applyBtn = UiKitButton.primary("Apply to " + label, () -> {
                if (this.profileConfig.scope().equals(this.capturedScope)
                    && this.profileConfig.importLegacyToProfile(activeProfileId)) {
                    this.pendingConfirm = PendingConfirm.None;
                    this.pendingParentModeEdit = false;
                    this.pendingParentTaxEdit = false;
                    this.feedback = "Applied previous settings to " + label
                        + ". Backup stays available under Copy below.";
                    this.onDomainMutated.accept(null);
                    this.rebuild();
                }
            });
            applyBtn.horizontalSizing(UiSizing.expand(100));
            applyBtn.tooltip(WidgetTooltips.wrapped(
                "Apply your previous bookmarks, presets, and settings to " + label
                    + ". The backup stays available under Copy settings if you need it again."));
            actions.child(applyBtn);
        }

        var dismissBtn = UiKitButton.subtle("Dismiss", () -> {
            if (this.profileConfig.dismissLegacyPrompt()) {
                this.feedback = "Reminder dismissed. Backup stays available under Copy settings below.";
                this.rebuild();
            }
        });
        dismissBtn.tooltip(WidgetTooltips.wrapped(
            "Hide this reminder without deleting your previous settings backup."));
        actions.child(dismissBtn);

        banner.child(actions);
        return banner;
    }

    private UiNode buildSettingsCard(@Nullable UUID activeProfileId, boolean writable) {
        var colors = UiTokens.colors();
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(8))
            .gap(4);
        card.surface(UiKitSurfaces.raisedCard());

        boolean anyCustom = false;
        if (activeProfileId != null) {
            for (var domain : Domain.values()) {
                if (this.profileConfig.isOverridden(activeProfileId, domain)) {
                    anyCustom = true;
                    break;
                }
            }
        }

        var sectionHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        String heading = activeProfileId != null
            ? this.profileConfig.displayLabel(activeProfileId)
            : "Shared defaults";
        var headingLabel = new UiLabel(Component.literal(heading).withStyle(UiStyles.heading()), colors.textPrimary());
        headingLabel.horizontalSizing(UiSizing.expand(100));
        sectionHeader.child(headingLabel);

        if (activeProfileId != null) {
            boolean anyPendingParent = this.pendingParentModeEdit || this.pendingParentTaxEdit;
            boolean canResetAll = anyCustom || anyPendingParent;
            boolean confirming = this.pendingConfirm == PendingConfirm.ResetAll;
            var resetAll = UiKitButton.text(
                confirming
                    ? Component.literal("Confirm Reset").withStyle(UiStyles.color(colors.error()))
                    : Component.literal("Reset All"),
                _ -> {
                    if (!this.profileConfig.scope().equals(this.capturedScope)) {
                        this.rebuild();
                        return;
                    }
                    if (!confirming) {
                        this.pendingConfirm = PendingConfirm.ResetAll;
                        this.feedback = "Click Confirm Reset to have "
                            + this.profileConfig.displayLabel(activeProfileId)
                            + " follow shared defaults for all settings.";
                        this.rebuild();
                        return;
                    }
                    this.pendingConfirm = PendingConfirm.None;
                    boolean persistedChanged = this.profileConfig.inheritAll(activeProfileId);
                    if (persistedChanged || anyPendingParent) {
                        this.pendingParentModeEdit = false;
                        this.pendingParentTaxEdit = false;
                        this.feedback = this.profileConfig.displayLabel(activeProfileId)
                            + " now follows shared defaults for all settings.";
                        this.onDomainMutated.accept(null);
                        this.rebuild();
                    }
                });
            resetAll.sizing(UiSizing.fixed(88), UiSizing.fixed(ROW_HEIGHT));
            resetAll.active(canResetAll && writable);
            resetAll.tooltip(WidgetTooltips.wrapped(anyCustom
                ? "Clear all custom settings on this profile so it follows shared defaults."
                : anyPendingParent
                    ? "Discard unsaved edits in Settings so this profile keeps following shared defaults."
                    : "This profile already follows shared defaults for all settings."));
            sectionHeader.child(resetAll);
        }
        card.child(sectionHeader);

        // Column header row
        var colHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(13))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        var settingCol = new UiLabel(Component.literal("Setting"), colors.textMuted());
        settingCol.horizontalSizing(UiSizing.fixed(SETTING_COL_WIDTH));
        colHeader.child(settingCol);

        if (activeProfileId != null) {
            var profileCol = new UiLabel(
                Component.literal(this.profileConfig.displayLabel(activeProfileId)),
                colors.textMuted());
            profileCol.horizontalSizing(UiSizing.expand(50));
            colHeader.child(profileCol);

            var sharedCol = new UiLabel(Component.literal("Shared defaults"), colors.textMuted());
            sharedCol.horizontalSizing(UiSizing.expand(50));
            colHeader.child(sharedCol);

            var actionSpacer = UiFlow.horizontal(UiSizing.fixed(RESET_COL_WIDTH), UiSizing.fixed(1));
            colHeader.child(actionSpacer);
        } else {
            var valueCol = new UiLabel(Component.literal("Value"), colors.textMuted());
            valueCol.horizontalSizing(UiSizing.expand(100));
            colHeader.child(valueCol);
        }
        card.child(colHeader);
        card.child(new UiDivider());

        for (var domain : Domain.values()) {
            boolean custom = activeProfileId != null && this.profileConfig.isOverridden(activeProfileId, domain);
            boolean pendingDomainEdit = (domain == Domain.ProfileMode && this.pendingParentModeEdit)
                || (domain == Domain.Tax && this.pendingParentTaxEdit);
            boolean canReset = custom || pendingDomainEdit;

            var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT))
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);

            var nameLabel = new UiLabel(Component.literal(domain.label()), colors.textPrimary());
            nameLabel.horizontalSizing(UiSizing.fixed(SETTING_COL_WIDTH));
            row.child(nameLabel);

            if (activeProfileId != null) {
                var profileVal = new UiLabel(
                    Component.literal(this.summarizeDomain(domain, activeProfileId))
                        .withStyle(UiStyles.color(custom ? colors.accent() : colors.textMuted()))
                        .append(Component.literal(custom ? " [Custom]" : " [Shared]")
                            .withStyle(UiStyles.color(custom ? colors.textSecondary() : colors.textDisabled()))),
                    custom ? colors.accent() : colors.textMuted());
                profileVal.horizontalSizing(UiSizing.expand(50));
                profileVal.tooltip(WidgetTooltips.wrapped(
                    this.detailTooltip(domain, activeProfileId, custom)));
                row.child(profileVal);

                var sharedVal = new UiLabel(
                    Component.literal(this.summarizeDomain(domain, null)),
                    colors.textSecondary());
                sharedVal.horizontalSizing(UiSizing.expand(50));
                sharedVal.tooltip(WidgetTooltips.wrapped(
                    this.detailTooltip(domain, null, false)));
                row.child(sharedVal);

                var resetBtn = UiKitButton.subtle("Reset", () -> {
                    if (this.profileConfig.scope().equals(this.capturedScope)) {
                        boolean persistedChanged = this.profileConfig.inherit(activeProfileId, domain);
                        if (persistedChanged || pendingDomainEdit) {
                            this.pendingConfirm = PendingConfirm.None;
                            if (domain == Domain.ProfileMode) {
                                this.pendingParentModeEdit = false;
                            } else if (domain == Domain.Tax) {
                                this.pendingParentTaxEdit = false;
                            }
                            this.feedback = domain.label() + " now follows shared defaults.";
                            this.onDomainMutated.accept(domain);
                            this.rebuild();
                        }
                    }
                });
                resetBtn.sizing(UiSizing.fixed(RESET_COL_WIDTH), UiSizing.fixed(ROW_HEIGHT));
                resetBtn.active(canReset && writable);
                resetBtn.tooltip(WidgetTooltips.wrapped(custom
                    ? "Reset " + domain.label() + " to follow the shared default ("
                        + this.summarizeDomain(domain, null) + ")."
                    : pendingDomainEdit
                        ? "Discard unsaved " + domain.label() + " edit in Settings and keep following shared defaults."
                        : domain.label() + " already follows shared defaults."));
                row.child(resetBtn);
            } else {
                var sharedVal = new UiLabel(
                    Component.literal(this.summarizeDomain(domain, null)),
                    colors.textSecondary());
                sharedVal.horizontalSizing(UiSizing.expand(100));
                sharedVal.tooltip(WidgetTooltips.wrapped(this.detailTooltip(domain, null, false)));
                row.child(sharedVal);
            }

            card.child(row);
        }

        return card;
    }

    private UiNode buildQuickActionsCard(UUID activeProfileId) {
        var colors = UiTokens.colors();
        String activeLabel = this.profileConfig.displayLabel(activeProfileId);
        var card = UiFlow.vertical(UiSizing.fill(100), UiSizing.content())
            .padding(UiInsets.of(8))
            .gap(6);
        card.surface(UiKitSurfaces.raisedCard());

        card.child(new UiLabel(
            Component.literal("Actions").withStyle(UiStyles.heading()),
            colors.textPrimary()));

        var sources = this.buildCopySources(activeProfileId);
        if (!sources.isEmpty()) {
            var selected = this.resolveSelectedSource(sources);
            this.selectedSourceKey = selected.key();

            var copyRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT))
                .verticalAlignment(UiAlign.Vertical.CENTER)
                .gap(6);

            var copyLabel = new UiLabel(Component.literal("Copy from"), colors.textSecondary());
            copyLabel.horizontalSizing(UiSizing.fixed(72));
            copyRow.child(copyLabel);

            Runnable cycleSource = () -> {
                int idx = 0;
                for (int i = 0; i < sources.size(); i++) {
                    if (sources.get(i).key().equals(selected.key())) {
                        idx = i;
                        break;
                    }
                }
                this.selectedSourceKey = sources.get((idx + 1) % sources.size()).key();
                this.pendingConfirm = PendingConfirm.None;
                this.rebuild();
            };
            var sourceBtn = sources.size() > 1
                ? UiKitButton.textWithIcon(UiIcons.TRIANGLE_DOWN, 7, selected.label(), cycleSource)
                : UiKitButton.text(selected.label(), cycleSource);
            sourceBtn.horizontalSizing(UiSizing.expand(100));
            sourceBtn.active(sources.size() > 1);
            sourceBtn.tooltip(WidgetTooltips.wrapped(this.sourcePreviewTooltip(selected)));
            copyRow.child(sourceBtn);

            boolean confirmingCopy = this.pendingConfirm == PendingConfirm.Copy;
            var copyBtn = UiKitButton.primary(confirmingCopy ? "Confirm" : "Copy", () -> {
                if (!this.profileConfig.scope().equals(this.capturedScope)) {
                    this.rebuild();
                    return;
                }
                if (!confirmingCopy) {
                    this.pendingConfirm = PendingConfirm.Copy;
                    this.feedback = "Click Confirm to copy all settings from " + selected.label()
                        + " into " + activeLabel + ". Daily spending is never copied.";
                    this.rebuild();
                    return;
                }
                this.pendingConfirm = PendingConfirm.None;
                boolean applied = selected.isLegacy()
                    ? this.profileConfig.importLegacyToProfile(activeProfileId)
                    : this.profileConfig.copyFromProfile(selected.profileId(), activeProfileId);
                if (applied) {
                    this.pendingParentModeEdit = false;
                    this.pendingParentTaxEdit = false;
                    this.feedback = "Copied settings from " + selected.label() + " into " + activeLabel + ".";
                    this.onDomainMutated.accept(null);
                }
                this.rebuild();
            });
            copyBtn.tooltip(WidgetTooltips.wrapped(this.sourcePreviewTooltip(selected)));
            copyRow.child(copyBtn);

            card.child(copyRow);
        } else {
            card.child(new UiLabel(
                Component.literal("Join another SkyBlock profile to copy settings between profiles."),
                colors.textMuted()));
        }

        // Save as Shared Defaults and Follow
        var defaultsRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT))
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        var defaultsLabel = new UiLabel(Component.literal("Shared defaults"), colors.textSecondary());
        defaultsLabel.horizontalSizing(UiSizing.expand(100));
        defaultsRow.child(defaultsLabel);

        boolean confirmingSave = this.pendingConfirm == PendingConfirm.SaveDefaults;
        boolean hasPendingParent = this.pendingParentModeEdit || this.pendingParentTaxEdit;
        var saveDefaultsBtn = UiKitButton.subtle(
            confirmingSave ? "Confirm Save" : "Save from " + activeLabel,
            () -> {
                if (!this.profileConfig.scope().equals(this.capturedScope)) {
                    this.rebuild();
                    return;
                }
                if (!confirmingSave) {
                    this.pendingConfirm = PendingConfirm.SaveDefaults;
                    this.feedback = "Click Confirm Save to make " + activeLabel
                        + "'s settings the shared defaults and have " + activeLabel + " follow them.";
                    this.rebuild();
                    return;
                }
                this.pendingConfirm = PendingConfirm.None;
                boolean changed = this.profileConfig.saveProfileAsSharedDefaultsAndFollow(activeProfileId);
                if (changed) {
                    this.pendingParentModeEdit = false;
                    this.pendingParentTaxEdit = false;
                    this.feedback = "Saved shared defaults from " + activeLabel + ". "
                        + activeLabel + " now follows them.";
                    this.onDomainMutated.accept(null);
                } else {
                    this.feedback = activeLabel + " already matches and follows shared defaults.";
                }
                this.rebuild();
            });
        if (hasPendingParent) {
            saveDefaultsBtn.active(false);
            saveDefaultsBtn.tooltip(WidgetTooltips.wrapped(
                "Save your pending Profile Mode or Tax change in Settings first."));
        } else {
            saveDefaultsBtn.tooltip(WidgetTooltips.wrapped(
                "Save " + activeLabel + "'s settings as shared defaults (updating all profiles that follow them) "
                    + "and switch " + activeLabel + " to follow shared defaults."));
        }
        defaultsRow.child(saveDefaultsBtn);
        card.child(defaultsRow);

        return card;
    }

    private List<CopySource> buildCopySources(UUID activeProfileId) {
        var sources = new ArrayList<CopySource>();
        if (this.profileConfig.hasLegacyProfile()) {
            sources.add(new CopySource(LEGACY_SOURCE_KEY, "Previous Config", null));
        }
        for (var profile : this.profileConfig.knownProfiles()) {
            if (!profile.id().equals(activeProfileId)) {
                sources.add(new CopySource(profile.id().toString(), profile.displayLabel(), profile.id()));
            }
        }
        return List.copyOf(sources);
    }

    private CopySource resolveSelectedSource(List<CopySource> sources) {
        if (this.selectedSourceKey != null) {
            for (var candidate : sources) {
                if (candidate.key().equals(this.selectedSourceKey)) {
                    return candidate;
                }
            }
        }
        return sources.getFirst();
    }

    private String sourcePreviewTooltip(CopySource source) {
        if (source.isLegacy()) {
            String summary = this.profileConfig.legacySummary();
            return summary.isBlank()
                ? "Copy saved previous-version settings."
                : "Previous Config: " + summary;
        }
        UUID id = source.profileId();
        return source.label() + ": "
            + this.summarizeDomain(Domain.ProfileMode, id) + ", "
            + this.summarizeDomain(Domain.Tax, id) + " tax, "
            + this.summarizeDomain(Domain.DailyLimit, id) + " limit, "
            + this.summarizeDomain(Domain.Bookmarks, id) + ", "
            + this.summarizeDomain(Domain.OrderPresets, id) + ".";
    }

    private String detailTooltip(Domain domain, @Nullable UUID profileId, boolean custom) {
        String owner = profileId == null
            ? "Shared default"
            : custom
                ? "Custom on " + this.profileConfig.displayLabel(profileId)
                : "Following shared default";
        return switch (domain) {
            case ProfileMode -> owner + ": " + this.profileConfig.profileModeFor(profileId).label();
            case Tax -> owner + ": " + this.profileConfig.taxFor(profileId) + "%";
            case DailyLimit -> owner + ": "
                + BazaarWidgetViewData.formatCompact((double) this.profileConfig.dailyLimitFor(profileId)) + " coins";
            case Bookmarks -> {
                var list = this.profileConfig.bookmarksFor(profileId);
                if (list.isEmpty()) {
                    yield owner + ": No bookmarks";
                }
                String names = list.stream()
                    .limit(6)
                    .map(entry -> entry.product().strippedName())
                    .collect(Collectors.joining(", "));
                String more = list.size() > 6 ? " +" + (list.size() - 6) + " more" : "";
                yield owner + ": " + names + more;
            }
            case OrderPresets -> {
                var data = this.profileConfig.orderPresetsFor(profileId);
                var volumes = OrderPresetsComponent.normalizeConfiguredVolumes(data.volumes());
                int groups = data.safeSets().size();
                if (volumes.isEmpty() && groups == 0) {
                    yield owner + ": No fixed amounts (Max and Clipboard only)";
                }
                String defaultsText = volumes.isEmpty()
                    ? "No default amounts"
                    : volumes.stream()
                        .map(BazaarWidgetViewData::formatInt)
                        .collect(Collectors.joining(", "));
                if (groups == 0) {
                    yield owner + ": " + defaultsText;
                }
                String groupNames = data.safeSets().values().stream()
                    .filter(Objects::nonNull)
                    .limit(4)
                    .map(set -> set.name())
                    .collect(Collectors.joining(", "));
                String more = groups > 4 ? " +" + (groups - 4) + " more" : "";
                yield owner + ": " + defaultsText + " (" + groups
                    + (groups == 1 ? " group: " : " groups: ") + groupNames + more + ")";
            }
        };
    }

    private void rebuild() {
        var host = this.uiHost();
        if (host == null) {
            return;
        }
        if (this.scroller != null) {
            this.savedScrollOffset = this.scroller.scrollOffset();
        }
        host.root().clearChildren();
        this.build(host.root());
        host.ensureLayout();
    }

    private String summarizeDomain(Domain domain, @Nullable UUID profileId) {
        return switch (domain) {
            case ProfileMode -> this.profileConfig.profileModeFor(profileId).label();
            case Tax -> this.profileConfig.taxFor(profileId) + "%";
            case DailyLimit -> BazaarWidgetViewData.formatCompact((double) this.profileConfig.dailyLimitFor(profileId));
            case Bookmarks -> {
                int count = this.profileConfig.bookmarksFor(profileId).size();
                yield count + (count == 1 ? " item" : " items");
            }
            case OrderPresets -> {
                var data = this.profileConfig.orderPresetsFor(profileId);
                int count = OrderPresetsComponent.normalizeConfiguredVolumes(data.volumes()).size();
                int groups = data.safeSets().size();
                if (groups == 0) {
                    yield count + (count == 1 ? " amount" : " amounts");
                }
                yield count + " default, " + groups + (groups == 1 ? " group" : " groups");
            }
        };
    }

    private enum PendingConfirm {
        None,
        ResetAll,
        Copy,
        SaveDefaults
    }

    private record CopySource(String key, String label, @Nullable UUID profileId) {
        boolean isLegacy() {
            return this.profileId == null;
        }
    }
}
