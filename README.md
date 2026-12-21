# BtrBz

BtrBz is a Fabric client mod for Hypixel SkyBlock's Bazaar. Track your orders inside and outside the Bazaar, with notifications when their status changes.

**This fork adds an unofficial Minecraft 26.3 port while retaining Minecraft 26.2 support.**

[Download Releases](https://github.com/egt-cs50/BtrBz-26.3/releases) | [Original Modrinth Page](https://modrinth.com/project/btrbz) | [Discord](https://discord.gg/HVaZA7PfUU) | [Issues](https://github.com/egt-cs50/BtrBz-26.3/issues)

## Features

- Track buy orders and sell offers as top, matched, or undercut, with status colours, notifications, and warnings when your own orders compete.
- Keep orders visible outside the Bazaar with the Orders HUD.
- See order details in tooltips, including estimated queue positions, items ahead, and fill times.
- Inspect live order books, spreads, and Coflnet price and volume history in the Item Info screen.
- Add order book hints for your tracked orders, with optional remaining item estimates.
- Check instant buy and sell prices in item tooltips.
- Compare essence shop costs and balances.
- Compare buy and sell price gaps across your inventory.
- Get price alerts when instant buy or sell prices reach your targets.
- Set liquidity alerts for available items within your price limit.
- Keep reached targets in a persistent alert inbox.
- Bookmark products and save reusable amount presets.
- Flip filled buy orders into sell offers with the Flip Helper.
- Open product pages on Skyblock.bz, Coflnet, or Skyblock.Finance.
- Guard against aggressive undercuts and prices that would trigger an instant trade.
- Track order value and estimated daily transaction value.
- Configurable widgets.
- Custom colour themes with live preview and clipboard import/export.

## Supported Minecraft versions

| Minecraft | Status |
|---|---|
| 26.2 | Original version |
| 26.3 | Unofficial alpha port |

The 26.3 port updates rendering, input, tooltip, registry, and URL handling APIs for the newer Minecraft version.

## Installation

### Requirements

- Java 25 or newer
- Fabric Loader 0.19.3 or newer
- Fabric API
- Hypixel Mod API
- Yet Another Config Lib (YACL)

### Minecraft 26.2

1. Download the appropriate 26.2 release.
2. Install the required dependencies.
3. Place the BtrBz JAR in your Minecraft `mods` folder.
4. Launch Fabric
