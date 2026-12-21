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
4. Launch Fabric and join Hypixel SkyBlock.

### Minecraft 26.3 (Alpha)

1. Download `btrbz-0.16.0-alpha+26.3.jar` from the [Releases page](https://github.com/egt-cs50/BtrBz-26.3/releases).
2. Install Fabric API, Hypixel Mod API, and YACL for Minecraft 26.3.
3. Place the BtrBz JAR in your `mods` folder.
4. Launch Minecraft and join Hypixel SkyBlock.

The 26.3 build bundles the community-maintained owo-lib port. Avoid installing a conflicting version of owo-lib separately.

[Mod Menu](https://modrinth.com/mod/modmenu) is optional.

## Getting started

Run `/btrbz` to configure the mod.

Run `/btrbz info [product]` (or press `I` while hovering over a Bazaar item) to open Item Info.

Run `/btrbz alert` to configure price and liquidity alerts.

Run `/btrbz theme` to choose a preset theme or create your own.

## Custom alerts

- `/btrbz alert` opens the editor for price and liquidity targets.
- Triggered alerts remain in the Inbox until dismissed.
- Dismissed alerts move to History, where they can be watched again.
- The Alerts widget appears in Bazaar containers while alerts are pending.
- Return summaries and optional toast and chat notifications help keep you informed.

## Notes

- Bazaar prices may be delayed.
- Liquidity alerts can only check the top 30 orders per side returned by Hypixel.
- Alerts cannot reconstruct market changes while the client is closed or monitoring is stopped.
- The Daily Limit widget estimates usage from transactions observed by the mod.
- Opening bookmarked products uses `/bz` and requires an active Cookie Buff.
- Item Info price and volume history is loaded from Coflnet.
- This project is not affiliated with or endorsed by Hypixel.

## Credits and acknowledgements

### Original project

BtrBz was created by [LutzLuca](https://github.com/LutzLuca).

This repository is a community fork of the original project:

- [Original BtrBz repository](https://github.com/LutzLuca/BtrBz)
- [Original BtrBz Modrinth page](https://modrinth.com/project/btrbz)

### owo-lib Minecraft 26.3 port

The Minecraft 26.3 port uses the community-maintained owo-lib port by [Froggy-Lord](https://github.com/Froggy-Lord).

- [owo-lib 26.3 fork](https://github.com/Froggy-Lord/owo-lib/tree/port/minecraft-26.3)
- [Minecraft 26.3 port pull request #500](https://github.com/wisp-forest/owo-lib/pull/500)
- [Original owo-lib project](https://github.com/wisp-forest/owo-lib)

Many thanks to Froggy-Lord for the compatibility work that made this port possible.

The owo-lib fork is distributed under the MIT License. See its repository for the applicable license and notices.

### Icon attribution

This project uses icons from [Flaticon](https://www.flaticon.com/):

- Bookmark icons by Ian Anandara.
- Instagram-tools icons by Dewi Sari.
- Red and Yes icons by hqrloveq.
- Trash and Question icons by Magnific.
- Bell icons by Pixel perfect.
- Redo icons by Creatype.

## License

BtrBz retains the original project's license. See the [`LICENSE`](LICENSE) file in this repository.

Third-party dependencies retain their respective licenses and notices.

