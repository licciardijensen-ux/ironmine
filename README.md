# Ironmine

Ironman mining tracker for Hypixel SkyBlock. Fabric, Minecraft 26.2. **Builds successfully; not yet tested in game.** Download the jar from the Releases page.

## Build
1. Install a JDK 25 (e.g. Adoptium Temurin 25).
2. In this folder run `gradlew.bat build` (Windows) or `./gradlew build` (Mac/Linux).
3. Copy `build/libs/ironmine-0.2.1+26.2.jar` (not the `-sources` one) into your `mods` folder, along with Fabric API.
   You need Fabric Loader for 26.2 installed.

## First run
Open your inventory storage once so the mod can read it: each Ender Chest page, each backpack, your Mining and
Gemstone sacks, and /pets. It only knows what it has seen, so reopen a place after its contents change.

## Menu
Press **I** in game (change it under Options > Controls). Tabs: Progress, Craft, Gear, Items, Pets/Drills.

## Commands (optional)
| Command | What it does |
| --- | --- |
| `/im` | Summary |
| `/im need <ITEM_ID>` | Raw materials still missing (Tab completes IDs) |
| `/im goal <ITEM_ID>` | Pin an item's shopping list to the screen |
| `/im gear` | Gear checklist |
| `/im parts` | Drills seen and the parts on them |
| `/im pets` | Pets seen |
| `/im sources` | Storage places scanned |
| `/im hotm <tier> <xpIntoTier>` | Set your Heart of the Mountain progress |
| `/im target <tier>` / `/im rate <xpPerDay>` | Goal tier and daily XP |
| `/im hud` | Show or hide the overlay |
| `/im reset confirm` | Forget scanned items (do this if you switch profile) |

## Limits
- HotM tier and XP are typed in, not read from the game. Powder is not tracked.
- Gemstone sack contents are not counted: its tooltip has a different layout.
- Items in the Forge, minions, vault or island chests are not counted.
- Items are not separated by profile.
- A new drill upgrade counts the previous drill you own as an ingredient.

## Rules
The mod only reads what your client already has and never clicks or sends commands to the server.
Hypixel does not approve individual mods, and says anything outside its allowed categories should be assumed
disallowed. Read https://support.hypixel.net/hc/en-us/articles/6472550754962 and decide for yourself.

## Recipe data
From NotEnoughUpdates-REPO (MIT licence, included). Refresh with `python3 tools/make_recipes.py <clone>`.
