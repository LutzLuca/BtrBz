package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.core.iteminfo.ItemInfoConfig;
import com.github.lutzluca.btrbz.core.orderbook.OrderBookHintConfig;
import com.github.lutzluca.btrbz.core.alert.AlertConfig;
import com.github.lutzluca.btrbz.core.orderactions.BazaarOrderActions.OrderActionsConfig;
import com.github.lutzluca.btrbz.core.chat.BazaarChatManager.ChatConfig;
import com.github.lutzluca.btrbz.core.orderdisplay.ClaimableOrderIndicator.ClaimableOrderIndicatorConfig;
import com.github.lutzluca.btrbz.core.fliphelper.FlipHelper.FlipHelperConfig;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderHighlightManager.HighlightConfig;
import com.github.lutzluca.btrbz.core.orderprotection.OrderProtectionConfig;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderItemTooltipConfig;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderListTooltipConfig;
import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import com.github.lutzluca.btrbz.core.trackedorders.OrderManagerConfig;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.Nullable;

@Slf4j
public class Config {

    @SerialEntry
    public OrderBookHintConfig orderBookHints = new OrderBookHintConfig();

    @SerialEntry
    public ItemInfoConfig itemInfo = new ItemInfoConfig();

    @SerialEntry
    public boolean enabled = true;

    @SerialEntry
    public boolean alwaysActive;

    @SerialEntry
    public ProfileDefaults profileDefaults = new ProfileDefaults();

    @SerialEntry
    public Map<String, ProfileScopedConfig> profiles = new LinkedHashMap<>();

    /** Temporary pre-profile-scoped settings kept available until explicitly removed. */
    @SerialEntry(nullable = true)
    public @Nullable ProfileScopedConfig legacyProfile;

    @SerialEntry
    public boolean legacyPromptDismissed;

    @SerialEntry
    public WidgetsConfig widgets = new WidgetsConfig();

    @SerialEntry
    public ProductInfoConfig productInfo = new ProductInfoConfig();

    @SerialEntry
    public ClaimableOrderIndicatorConfig claimableOrderIndicator = new ClaimableOrderIndicatorConfig();

    @SerialEntry
    public OrderActionsConfig orderActions = new OrderActionsConfig();

    @SerialEntry
    public OrderManagerConfig trackedOrders = new OrderManagerConfig();

    @SerialEntry
    public HighlightConfig orderHighlight = new HighlightConfig();

    @SerialEntry
    public FlipHelperConfig flipHelper = new FlipHelperConfig();

    @SerialEntry
    public OrderProtectionConfig orderProtection = new OrderProtectionConfig();

    @SerialEntry
    public AlertConfig alert = new AlertConfig();

    @SerialEntry
    public OrderListTooltipConfig orderListTooltip = new OrderListTooltipConfig();

    @SerialEntry
    public OrderItemTooltipConfig orderItemTooltip = new OrderItemTooltipConfig();

    @SerialEntry
    public ChatConfig chatFilter = new ChatConfig();

}
