# Changelog

## [0.19.0-alpha] - 2027-01-02

### Added

- Added Hypixel NPC sell price tooltips across items, sacks, Museum armor sets, and Item Info
- Added a Quantity Quote panel in Item Info (`Quote` toggle) and support for opening non-Bazaar NPC items
- Added an instant-buy spend warning with `Ctrl` override above a configured coin limit
- Added SkyBlock profile-scoped settings (profile mode, Bazaar tax, daily limit, bookmarks, and quantity presets) with shared defaults and `/btrbz profile`
- Added Normal and Ironman profile modes with automatic Tab List detection
- Added active Booster Cookie detection for remote `/bz` shortcuts
- Added item-specific quantity preset groups and editor UI (`/btrbz preset`)
- Added collapse controls for clickable Bazaar widgets
- Added Setup Presets under General settings (`Full BtrBz Tooltips (Recommended)` and `Hide BtrBz Price Tooltips`)
- Added an `Open in Bazaar` icon button to Item Info
- Added `/btrbz data` for data status and manual cache refreshes

### Changed

- Polished widget layouts, custom pixel-mask icons, muted slate-blue UI accents, order-book hint markers, and config previews
- Enabled runtime `Alt`-drag in Bazaar menus by default for fresh configs
- Decoupled SkyBlock activity from Bazaar hibernation so NPC tooltips and guards stay active while market polling is paused
- Refreshed the bundled Bazaar conversion index seed (`1,917` products)
- **Perf:** Batched icon masks, cached `UiStyles`, reduced hot `Slot.getItem()` and mixin churn, precomputed render-state bounds, skipped non-HUD checks on HUD frames, and pre-sized Bazaar HTTP body reads

### Fixed

- Fixed client disconnect handling mutating state off-thread on Netty IO
- Fixed failed loads of existing `btrbz.json` files overwriting settings with defaults on shutdown
- Fixed disconnect task drops stranding in-flight conversion index refreshes
- Fixed Alerts Dismiss-all confirming against a stale alert list

### Notes

- Upgrading from `0.18.2-alpha` or earlier keeps your previous tax, daily limit, bookmarks, and quantity presets in a read-only `Previous Config` backup instead of auto-applying them across profiles. Import them via the chat prompt or `/btrbz profile` (`Compare with` -> `Previous Config` -> `Apply`).

### Internal

- Extracted the shared bounded NEU archive client (`NeuRepositoryClient`) and added the local cached NEU index (`NeuIndexService`)

## [0.18.2-alpha] - 2026-12-27

### Fixed

- Fixed the Max preset failing to parse item-specific buy order limits
- Fixed Order Protection blocking Faction Rabbit orders as unknown products

## [0.18.1-alpha] - 2026-12-24

### Added

- Restored "Return to Bazaar After Placing an Order" under Order Workflow → After Placing an Order. This setting is off by default. Enable it to run `/bz` after placing a buy order or sell offer.

## [0.18.0-alpha] - 2026-12-24

### Added

- Added drag cancellation and rollback for widget placements and the inspector header (pressing `Esc` in the widget editor, or right-clicking or losing focus during runtime `Alt`-drag, restores the previous position without saving incomplete drags)

### Changed

- Graduated Group Orders out of experimental, combining same-price order notifications cleanly with pluralized status messages and reporting `Best` when you hold the sole top price across multiple orders
- Unified tracked-order evaluation per product, side, and price level so lower own orders show a single `BEHIND YOUR OWN ORDER` notice instead of external undercut alerts, and newly placed or flipped orders wait for a fresh market snapshot before evaluating
- Manual conversion index refreshes now report when the index is already up to date
- **Perf:** Scoped tracked-orders widget invalidation to the Manage Orders menu and paused clipboard preset polling outside active preset contexts

### Fixed

- Fixed Bazaar order setup messages failing to track orders when other chat mods abbreviate coin totals
- Fixed duplicate tracked orders swapping identities or rotating during Manage Orders syncs, slot shifts, partial fills, and cancellations
- Fixed widget undercut price gaps contradicting hovered tooltip values during lagging market snapshots
- Fixed newly discovered orders losing their Manage Orders slot order across interleaved products

### Removed

- Removed the "Return to Bazaar After Placing an Order" (`reopenBazaar`) setting and automatic post-order `/bz` reopening
- Removed the bundled `io.vavr` runtime dependency

### Internal

- Simplified Coflnet HTTP scheduling, widget registration and list components, UI host and screen state, and feature ownership in `BtrBz`
- Made the test suite deterministic and added Error Prone, JSpecify NullAway, and ArchUnit checks

## [0.17.0-alpha] - 2026-12-22

### Breaking

- Removed custom colour themes and `/btrbz theme` in favour of the unified dark UI palette

### Added

- Added Minecraft 26.3 support alongside Minecraft 26.2
- Added an in-place widget editor directly over Bazaar menus and sign screens with scenario tabs, keyboard navigation, and a draggable inspector panel
- Added inline custom preset creation and removal to the Order Presets widget settings
- Added a configurable Launcher scale setting under Global widget settings for the quick-access edit launcher

### Changed

- Rebuilt all widgets, the Alerts screen, and the Item Info screen on an internal vanilla UI kit without `owo-lib`
- Unified Alerts navigation into a single Inbox, Watching, and History tab bar and preserved the previous tab when cancelling edits
- Item Info's Order Book now defaults to Plain mode, scrolls buy and sell sides independently, moves depth and order-count controls to a second row on narrow screens, and hides live quotes while searching
- Order Book Price's width setting now controls the total widget width (default `220`), and the Alerts widget keeps a stable expanded width (default `140`) while ignoring clicks on the currently open product
- Daily Limit settings now accept comma-separated numbers and `k`/`m`/`b` shorthand, committing on Enter or blur and restoring the previous value when invalid
- Moved the default widget edit launcher position to the top-left corner at `24x24` base size and hid Detailed-only Product Context options when in Compact mode
- **Perf:** Batched chart and rounded-surface rendering, added scroll-viewport culling, indexed product search, debounced config saves with disconnect and shutdown flushing, and streamed gzipped Bazaar and Coflnet responses

### Fixed

- Fixed widgets briefly flickering when switching between Bazaar menus by classifying menus before inventory contents finish loading
- Fixed scrollbar overlap in widget lists, widget click-through, and focus or scroll resets when switching Item Info and Alerts tabs
- Fixed initial local conversion loading being delayed behind remote refreshes and cleared prewarmed item-stack caches on session teardown
- Fixed stale tooltip replay in native order book hints and stale layout measurements after resource or font reloads

### Removed

- Removed the `owo-lib` dependency
- Removed custom themes, theme presets, theme import/export, and the `/btrbz theme` command
- Removed synchronized scrolling in Item Info's Order Book

## [0.16.0-alpha] - 2026-12-07

### Breaking

- Dropped support for Minecraft 26.1. BtrBz now targets Minecraft 26.2 only

### Added

- Added an Item Info screen combining live buy/sell quotes, spread, full order book depth, and Coflnet price and volume history (`1H`, `1D`, `1W`, `1M`)
- Added `/btrbz info [product]`, an Item Info keybind (default `I`, keyboard or mouse) for hovered Bazaar items and order icons, inline product search (`Ctrl+K` or `/`), and Alerts shortcuts to open Item Info
- Added an optional Volume plot (`7d traded (rolling)` and `Open orders`), shaded missing-sample gaps, synchronized hover tooltips, and range summaries to the History tab

### Changed

- Replaced the standalone Order Book screen and full Order Book widget with the unified Item Info screen while keeping the embedded sign-price order book widget
- Clicking a price in Item Info's Order Book copies and returns when opened from a Bazaar screen, or copies with a confirmation status when opened standalone
- Refreshed config and widget preview images in dark theme (including Item Info and notification previews) and clarified config descriptions and widget help text

### Fixed

- Fixed reworked Bazaar products (such as Looting VI/VII, Booster Cookie, Enchanted Hay Bale, and faction rabbits) failing to resolve cleanly, and refreshed the bundled conversion index
- Fixed a crash when hovering UI labels with tooltips on Minecraft 26.2

### Removed

- Removed the standalone Order Book screen and full Order Book widget settings (replaced by Item Info settings)

### Internal

- Added a tracked UI preview and Storybook harness for reproducible widget and screen captures

## [0.15.1-alpha] - 2026-10-31

### Added

- Added exact balance tooltips to the Your Essence menu

### Changed

- Renamed Order Value's Total Worth to Estimated Worth and clarified that compact claim amounts are approximate

### Fixed

- Fixed compact claim amounts preventing large Bazaar orders from appearing in tracking, highlighting, market-total tooltips, and Flip Helper
- Fixed Copy Remaining Amount not working when cancelling sell offers
- Fixed Bazaar product groups showing price tooltips and product lookup shortcuts
- Fixed Bazaar features pausing on the sell-offer quantity screen
- Fixed tracked orders keeping stale statuses when their market data disappears
- Fixed clipboard quantity presets accepting fractional or overflowing amounts
- Fixed text formatting resets inheriting formatting from earlier text

### Internal

- Release builds now validate tags and packaged version metadata before publishing, and include the full mod version in their metadata
- Pinned the Java compiler and bytecode target to Java 25

## [0.15.0-alpha] - 2026-10-21

### Breaking

- Saved alerts and alert history are cleared
- Custom widget backgrounds reset to the theme default

### Added

- Added custom themes with presets, a live editor, and import and export
- Added order book hints in the Bazaar's native order books
- Added a claimable-order indicator on the Main Bazaar Screen
- Added an Alerts widget in Bazaar containers for opening and dismissing triggered alerts
- Added essence shop cost estimates and essence balance tooltips

### Changed

- Triggered alerts now stay in an Inbox until dismissed, with History, repeat alerts, and optional reminders
- The new Product Context widget shows product quotes, inventory price differences, and optional market activity

### Removed

- Removed the Price Difference widget

## [0.14.0-alpha] - 2026-10-11

### Added

- Added SkyBlock profile detection that clears session state when switching profiles

### Changed

- Reworked order books with mirrored layouts, optional depth bars, and independent or synchronized scrolling
- The Widget Manager can now be opened from the order-book screen
- Market features now pause when Bazaar API data stays unavailable or outdated, then resume automatically when usable data returns
- Bookmarks now refresh their item icons from current product data instead of keeping saved item stacks
- Restyled buttons and panels across widgets, the Widget Manager, and the alert screen
- Reduced the default alert-screen height

### Fixed

- Filled orders marked expired now keep their filled highlight and can still be flipped

### Removed

- Removed the full order book's Buy Only, Sell Only, and compact volume-format settings

## [0.13.0-alpha] - 2026-10-03

### Breaking

- Updating clears saved price alerts and reached-alert history. Recreate active price alerts after updating

### Added

- Added toast notifications for reached price and liquidity alerts, with optional detailed text and chat messages
- Added liquidity alerts for item quantities available for instant buys or sells at a per-item price limit
- Added a setting to disable clickable shortcuts on filled-order chat messages while keeping order tracking active

### Changed

- Holding Shift now shows tooltip totals for full order volumes and quantities in sacks, the Stash, the Composter, and the Hunting Box
- The alert editor now explains which market price it watches and that Below and Above include equality
- Restyled Bazaar widgets, alerts, notifications, and tooltips with neutral labels and gold coin values
- Bookmark and tracked-order drag scrolling now accelerates near list edges and is capped at 180 GUI pixels per second

### Fixed

- Fixed alert search results not refreshing when market or product data changed
- Fixed saved price alerts being discarded when their product disappears from Bazaar data. Alerts now wait for a usable price and keep their reminder schedule
- Fixed missing product price tooltips and lookup links on SkyBlock menu items with alternate display names
- Fixed Order Protection blocking orders that improve the best price by 0.1 coins
- Fixed Flip Helper failing to select or price filled buy orders when item metadata is missing
- Expired orders are now marked gray in Manage Orders and no longer count as active for order tracking or Flip Helper
- Order Value excludes expired order remainders while still counting unclaimed fills
- Fixed the Order Value widget remaining visible when there are no orders
- Fixed the item shown by Reopen after cancelling an order

## [0.12.0-alpha] - 2026-09-16

### Breaking

- Install Hypixel Mod API 1.0.2 or newer before updating BtrBz
- To use BtrBz outside SkyBlock, enable "Always Active" in General > Activation

### Added

- Added a price-alert screen for creating, editing, and removing alerts with `/btrbz alert`
- Added item search for price alerts
- Added threshold expressions with Buy Price and Sell Price references
- Added a Reached tab with the latest 10 triggered alerts and options to reopen their Bazaar pages or remove entries
- Added `/btrbz enable` and `/btrbz disable` commands to toggle BtrBz
- Added an "Always Active" setting to bypass SkyBlock detection, disabled by default

### Changed

- Renamed price-alert conditions to Buy Price and Sell Price
- By default, BtrBz now waits for Hypixel to confirm that you are in SkyBlock before activating features and fetching Bazaar prices
- Disabling BtrBz, disconnecting, or leaving SkyBlock clears session state

### Fixed

- Fixed Bazaar HUD widgets hiding when hitboxes or chunk borders are enabled. The full F3 debug overlay still hides them
- Fixed saved bookmarks losing their bookmark markers after restarting Minecraft

### Removed

- Removed the `/btrbz alert add`, `/btrbz alert list`, and `/btrbz alert remove` commands. Use `/btrbz alert` instead

### Internal

- Reorganized feature initialization and widget configuration
- Reworked release automation and Discord announcements

## [0.11.3-alpha] - 2026-08-29

### Changed

- Reduced allocations from about 50% to 8% in the widget manager and from about 12% to 2% while browsing Bazaar menus by caching widget previews and text render states

### Fixed

- Fixed widget content being clipped along the right or bottom edge at fractional GUI scales by rounding scissor regions outward
- Fixed hidden bookmark, Bazaar, and tracked-order rows showing hover highlights outside the visible scroll-list viewport

## [0.11.2-alpha] - 2026-08-25

### Fixed

- Fixed the client shutdown watchdog firing after BtrBz left its Bazaar API executor running
- Fixed startup logging a clipboard tracker error before Minecraft created its keyboard handler
- Fixed config serialization logging warnings after Log4j had shut down

## [0.11.1-alpha] - 2026-08-20

### Added

- Added a one-time hint explaining how to disable the Bazaar Orders HUD with its configurable hotkey

### Changed

- Restored support for Minecraft 26.2

## [0.11.0-alpha] - 2026-08-15

### Added

- Added a widget manager for configuring Bazaar widgets with live previews
- Added a draggable launcher that opens the widget manager from supported Bazaar screens
- Added a Bazaar Orders HUD for checking tracked orders without opening the Bazaar
- Added detailed and status-count views to the Bazaar Orders HUD
- Added a remappable keybind for toggling the HUD, bound to `H` by default
- Added global and per-widget settings for scale, background, placement, size, and display options
- Added optional Alt-dragging for moving widgets during normal use
- Added a filled-order count that updates when Bazaar fill messages appear in chat

### Changed

- Bazaar widgets now share the same look, placement controls, previews, tooltips, and settings
- Widgets now adjust to the current Minecraft GUI scale and shrink when they would not fit on screen
- Reworked the layouts and controls for Tracked Orders, Order Value, Full Order Book, Order Book Price Entry, Bookmarks, Order Presets, Daily Bazaar Limit, and Price Difference
- Bookmark and tracked-order lists now keep their scroll positions when moving between supported screens
- Bazaar widgets now use associated item stacks for products with unusual or legacy item data
- BtrBz now requires `owo-lib`
- Dropped Minecraft 26.2 support (as `owo-lib` is yet to release for 26.2)
- Reduced repeated widget updates while browsing Bazaar menus
- Moved order-book actions directly into the Full Order Book and Price Entry widgets

### Fixed

- Fixed widget state being lost or left behind during Bazaar screen transitions
- (somewhat) Fixed widget placement and sizing at non-default GUI scales
- Fixed several drag, visibility, and tooltip edge cases
- Fixed tracked-order fill counts and status display

### Internal

- Replaced the old widget and module implementations with a retained widget runtime built on `owo-lib`
- Moved all Bazaar widgets to a shared registry, host, configuration, preview, and lifecycle system
- Added memoized widget data sources with dependency-based cache invalidation
- Added shared retained components for lists, rows, scrolling, tooltips, placement, and widget frames
- Updated Bazaar item-stack resolution to use compatible NEU overlays with converted legacy NEU data as a fallback
- Expanded tests for widget configuration, placement, scaling, caching, previews, sessions, interactions, retained components, and Bazaar item conversion
- Added automated Java formatting and code-style checks

### Breaking

> [!CAUTION]
> This release replaces the old widget configuration. Saved widget data is not migrated.
>
> - Existing bookmarks and order presets will be cleared and must be added again
> - Widget positions and settings will return to their defaults
> - Some widgets may need to be repositioned, especially when using a non-default GUI scale
> - `owo-lib` is now required
> - Minecraft 26.2 is no longer supported

## [0.10.3-alpha] - 2026-08-12

### Fixed

- Fixed Bazaar product-page slot actions not appearing, including bookmarks, Product Info, and the Order Book button

## [0.10.2-alpha] - 2026-08-09

### Fixed

- Fixed crashes when SkyblockAddons renders virtual equipment or container-preview slots

## [0.10.1-alpha] - 2026-08-04

### Added

- Added `/btrbz conversions refresh force` for applying a marked partial conversion index when Bazaar-to-NEU mappings cannot be resolved

### Changed

- Removed the singular `/btrbz conversion` command alias

### Fixed

- Fixed an incorrect Wetwing attribute shard mapping that prevented Bazaar conversion index refreshes
- Fixed Bazaar child-screen transitions losing inventory context or dispatching duplicate close events
- Fixed tracked-order ordering and status refreshes, including changed undercut amounts and orders sharing the best price
- Fixed Order Preset state handling and prevented preset input from leaking into unrelated containers

## [0.10.0-alpha] - 2026-07-18

### Added

- Added an optional Order Book price overlay when entering custom flip prices from the Order Options screen
- Added support for Minecraft 26.2

### Changed

- Reorganized the configuration screen into clearer categories with improved labels, descriptions, examples, images, color legends, and dependency guidance
- Configuration sections now open collapsed by default for easier navigation
- Alert commands now accept clearer order type names such as `buy-order`, `sell-offer`, `insta-buy`, and `insta-sell`

## [0.9.0-alpha] - 2026-07-12

### Added

- Added `/conversions` and `/conversion` commands for checking and refreshing Bazaar item data

### Changed

- Improved Bazaar item recognition across bookmarks, alerts, tracked orders, tooltips, and other Bazaar features
- Significantly reduced memory usage while browsing Bazaar menus

### Fixed

- Fixed price alerts being saved unnecessarily and improved the reliability of reached alerts and reminders
- Fixed Order Protection attempting to parse unrelated items without Bazaar order information
- Fixed pricing and order information for enchanted books and other items with unusual Bazaar identifiers

### Internal

- Reworked Bazaar item handling to provide more reliable and consistent product matching ([LutzLuca/BtrBz#51](https://github.com/LutzLuca/BtrBz/pull/51))

### Breaking

- Bookmarks and price alerts will be reset because associated items are now stored in a new format

## [0.8.0-alpha] - 2026-06-26

### Added

- Added an Order Presets setting to hide unaffordable fixed, clipboard, and Max presets instead of showing them disabled

### Changed

- Reduced render-thread time in Bazaar menus by replacing per-slot list scans, stream checks, and duplicate map/item lookups on hot render paths
- Added shared product ID caching so Bazaar hooks no longer resolve the same product repeatedly while rendering

### Fixed

- Fixed a rare render freeze when menu projections are requested off the main game thread during quick menu swaps

## [0.7.3-alpha] - 2026-06-24

### Fixed

- Fixed Order Preset affordability and item counts using an incorrect purse value after scoreboard formatting cleanup stopped removing Hypixel's nonstandard `§j` owner token

## [0.7.2-alpha] - 2026-06-23

### Fixed

- Fixed Bazaar order parsing when item titles and lore contain raw Minecraft formatting codes

## [0.7.1-alpha] - 2026-06-22

### Fixed

- Fixed bookmarked Bazaar items disappearing after restarting on Minecraft 26.1.x

## [0.7.0-alpha] - 2026-06-21

### Changed

- Ported to Minecraft 26.1.x
- Dropped support for 1.21.10 and 1.21.11

### Fixed

- Bookmark tag now respects enabled option in display rendering
- FlipHelper double subtraction of 0.1 removed
- Order Book button clicks no longer let vanilla clicks slip through
- Screen restoration after product info lookup dismiss now works regardless of screen type
- Catharsis compatibility via IMC integration

### Internal

- Replaced split slot click/render override system with unified Slot Hook architecture
- FlipHelper display stack now cached via CachedHelperDisplay record (using SlotHook's)

## [0.6.0-alpha] - 2026-05-22

### Fixed

- Added a recursive check to prevent crashes with skyblock-api 4.1.11+
- Fixed order lists retrieval by correcting buy and sell summaries swap logic

### Changed

- Switched draggable widget position config fields to nested `Position` objects instead of separate coordinate keys
- Updated conversions.json with latest Hypixel item mappings (2026-04-29)

### Internal

- Added comprehensive unit tests for data models (UtilsTest, OrderModelsTest, OrderInfoParserTest, TimedStoreTest) covering utility methods, domain value semantics, lore parsing, and cache expiry behavior
- Added optional config flag for making message style configurable
- Added recursion detection in slot override processing to prevent infinite loops when mods like skyblock-api enumerate menu slots
- Improved null safety throughout codebase

### Breaking

- Reset saved widget positions because the alpha-stage config layout changed from flat `x`/`y` fields to nested `Position` objects with no backward-compatibility migration

## [0.5.0-alpha] - 2026-04-08

### Added

- Added self-undercut detection alerts - notifies you when your own orders get undercut by others at the same price level
- Added grouped order notifications (opt-in, not fully tested - might be a little weird) - consolidates multiple orders with identical product, type, and price into single notifications with group size display
- Added price per unit display option in order notifications

### Fixed

- Fixed order status computation with ghost orders - ghost orders from Hypixel API are now correctly treated as "Top" instead of "Matched", preventing false status escalation
- Fixed click rule to only apply outside player's inventory, matching the ItemOverride behavior
- Fixed opposing-order protection to remain independent from percentage blocking logic

### Internal

- Added references directory to gitignore
- Converted static components (BazaarOrderActions, ProductInfoProvider, OrderBookScreenController) to instance-based dependency injection
- Moved conversion loading logic into BazaarData class with improved error handling
- Converted OrderProtectionManager from singleton to constructor injection
- Renamed ModContext to ModuleContext and inlined into ModuleManager
- Downgraded sound utility and widget manager logging to trace level

## [0.4.0-alpha] - 2026-03-18

### Added

- Added estimated fill time tooltips for bazaar orders based on moving week volume
- Added sound notifications for alerts and order events
- Added queue information display in matched and undercut chat notifications
- Added clipboard volume preset (parse clipboard as number)
- Added sign screen support during order setup flow

### Changed

- Renamed filledAmount to filledAmountSnapshot in OrderInfo to clarify it's a UI snapshot value
- Changed notification message format and style

## [0.3.0-alpha] - 2026-03-10

### Added

- Added "Reopen Last Cancelled Buy Order" button in Manage Orders screen to quickly return to a product's Bazaar page
- Added active order indicators (colored dots) for items with tracked orders in the bookmark list
- Added chat message filtering for transient [Bazaar] system notifications

### Fixed

- Fixed synchronization issues when clearing tracked orders via a new batch reset mechanism
- Fixed client crashes by adding null-safe guards for configuration enum bindings
- Fixed bookmark indicators rendering when the module or feature is disabled
- Fixed price formatting in the order book to use a fixed US locale for correct clipboard copying

### Changed

- Refactored Bazaar notifications to be entirely clickable instead of just the bracketed action
- Changed order cancellation to require a optional modifier key (Ctrl/Alt) before copying the remaining amount
- Improved notification styling and internal action component structure

## [0.2.0-alpha] - 2026-03-06

### Changed

- Complete widget system rewrite with more appealing visuals and improved interactivity
- Added drag insertion indicator when reordering list items
- Order tooltips split into separate list and item configurations with different content per context
- Click callbacks now fire on mouse release instead of press for button-style behavior
- Increased default max visible children from 6 to 8 in bookmark and tracked orders modules

### Added

- Preset module MAX entry now shows calculated item count in tooltip (e.g., "71,680 items")
- MAX entry now shows "Missing X coins" tooltip when insufficient funds

### Fixed

- Click is cancelled if mouse is released outside the original item (prevents accidental activations)
- Fixed missing Bazaar menu detections menu detection (InstaBuyConfirmation, InstaSellConfirmation)
- Fixed ItemGroup menu detection logic bugs

## [0.1.3-alpha] - 2025-02-27

### Added

- Detection for the "Confirm" menu within in the Bazaar

### Fixed

- Fixed mod failing to load on Minecraft due to missing Apache HttpClient classes
- Some Item conversions
- Fixed an issue where some menus were incorrectly classified as Bazaar menus, causing widgets to appear in the wrong screens
- Fixed an issue where the custom Order Book item override in the Product Menu was also applied to the player inventory, unintentionally replacing the "Skyblock Menu" item.
- `normalizeProductName` now handles last tokens that are already Roman numerals,
  uppercasing them correctly instead of leaving them in title case.
- Fixed modmenu being incorrectly declared as a required dependency.
  It is now compile-only, meaning the mod should work correctly with or
  without modmenu installed.

## [0.1.2-alpha] - 2025-12-28

### Added

- "Display everywhere" option for the bookmark module to show bookmarks throughout all Bazaar menus, not just item-specific screens

### Changed

- Updated build system and Gradle wrapper to support Minecraft 1.21.11 with new mappings and structures
- Changed default binding for "In Bazaar" option in Tracked Orders List from `false` to `true`

### Removed

- Obsolete "Go back to Order Screen" feature from order cancel actions
- Removed automatic order screen reopening after cancelling orders
- Related configuration option `reopenOrders` from `OrderActionsConfig`

## [0.1.1-alpha] - 2025-12-06

### Added

- Tooltip delay reduction from 500ms to 200ms for faster UI feedback

### Fixed

- Dangling tooltips persisting on screen after widget interactions
- Conflict with Skyblocker's sign calculator mod
- GUI incorrectly closing when cancelling widget drag operations
- Ctrl+Right click deletion for tracked order list (now disabled to prevent accidental deletion)

### Changed

- Updated key event handling to use the new `KeyEvent` type for better compatibility
- Changed default action on matched and undercut orders to "Order"
- Default goto action changed to Order

## [0.1.0-alpha] - 2025-12-05

### Added

- Order book implementation for tracking in-game orders
- Subgroup handling in option groups for better organization
- Blocking system to prevent accidental order mistakes

### Changed

- Ported to Minecraft 1.21.10 with Yarn to Mojang mapping migration

### Fixed

- Tooltip prices calculation error
- Item filtering for parsing orders (e.g., Enchanted Hopper)
- Bookmark symbol visibility in player inventory
- Config field unnecessary sync on save
- Centralized slot checking logic

## [0.0.1-alpha] - 2025-11-13

### Content

- Initial alpha release
- See [README.md](https://github.com/LutzLuca/BtrBz) for features and usage
