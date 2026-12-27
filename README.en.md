# LatticeUI Compat

[简体中文](README.md) · English · [Official guide](https://latticeui.nullsora.com/en/guide/) · [Compat guide](https://latticeui.nullsora.com/en/guide/compat)

Add JEI browsing and bookmarks, Curios accessories, Sophisticated Backpacks, and Beyond Dimensions to LatticeUI. Look up recipes while pulling ingredients from a carried backpack, or open several storage windows connected to different networks.

## Installation

Use **Minecraft 1.21.1 · NeoForge 21.1.264 or later · Java 21**. Curios 9.6.0 and 9.6.1 require **NeoForge 21.1.265 or later**. Place these files in `mods/`. For multiplayer, use the same mods and versions on the client and server.

- `kotlinforforge-5.12.0-all.jar`
- `latticeui-0.1.0-beta.1.jar`
- `latticeui_compat-0.1.0-beta.1.jar`

**One Compat JAR works with both the newer and older versions listed below.** Install only the NeoForge mods you want, one version of each, with dependencies from the same row. Use the [0.1.0-beta.1 public prerelease](https://github.com/nullsora/LatticeUI-Compat/releases/tag/v0.1.0-beta.1) with the same version of [LatticeUI](https://github.com/nullsora/LatticeUI). Back up your worlds and `config/latticeui/` before upgrading.

| Feature | Mod and version | Additional dependency |
| --- | --- | --- |
| Search, bookmarks, recipe filling | JEI `19.76.1.484` | Standalone MezzConfig `0.7.1` or `0.7.6` |
| Existing modpacks with older JEI | JEI `19.69.0.456` | MezzConfig `0.6.6` is bundled |
| Accessory and cosmetic slots | Curios `9.6.1`, `9.6.0` or `9.5.1` (each with `+1.21.1`) | — |
| Backpack inventory and upgrades | Sophisticated Backpacks `3.26.27.2292` or `3.26.26.2281` | Sophisticated Core `1.5.53.2551`, `1.5.52.2544` or `1.5.51.2541` |
| Existing modpacks with the older backpack pair | Sophisticated Backpacks `3.26.13.2214` | Only Sophisticated Core `1.5.16.2422` |
| Network storage and crafting | Beyond Dimensions `0.9.1` | CompixelUI `0.3.4` |
| Existing modpacks with older Beyond Dimensions | Beyond Dimensions `0.8.0` | CompixelUI `0.1.12` |

**Choose one JEI version.** For `19.76.1.484`, also install one [MezzConfig](https://modrinth.com/mod/mezzconfig/versions) file named `mezz_config-1.21.1-neoforge-<version>-standalone.jar`. MezzConfig GUI is optional and cannot replace MezzConfig. With `19.69.0.456` or without JEI, this add-on needs no separate configuration library.

**For Sophisticated Backpacks and Core**, choose versions prefixed with `1.21.1-` from the same row and check the final build numbers. Prefer the newer pair for a fresh installation. Curios and Sophisticated Backpacks can be installed independently. The table lists the versions that enable these integrations. With other versions, the corresponding add-on inventory stays unavailable even if the game starts.

**For Beyond Dimensions**, keep Kotlin for Forge and install the same pair on the client and server. Use [Beyond Dimensions 0.9.1](https://github.com/Frostbite-time/BeyondDimensions/releases/tag/v0.9.1-1.21.1-neoforge) with [CompixelUI 0.3.4](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.4), or Beyond Dimensions 0.8.0 with [CompixelUI 0.1.12](https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/compixel-neoforge-1.21.1-0.1.12.jar). The standard releases bundle their runtime libraries. Avoid installing the `with-kotlin` edition, thin Maven artifacts, or a separate Compixel runtime alongside them.

## Open a module

In your survival inventory or a standard container screen, click **Gear → Add module... → LatticeUI Compat**. Customize each layout separately. Open Sophisticated Backpacks directly from the carried item.

These windows can overlap. Use the title bar pin to keep a window on top, `−` to minimize it, and `×` to close it. Click a covered window's taskbar icon to activate it. If a pinned window still blocks it, right-click the icon and choose **Move to…**. Click the narrow strip to the right of the gear to temporarily hide all expanded windows, then click again to bring them back. **Gear → Interface colors** changes LatticeUI controls without recoloring custom artwork drawn by other mods.

### JEI Browser and JEI Bookmarks

Each **JEI Browser** window has its own search and page. Leave the search field, hover over an entry, and use your JEI recipe, uses, or bookmark key.

**JEI Bookmarks** shares ingredient and recipe bookmarks with JEI. Drag entries to reorder them and scroll while dragging to change pages. Each layout supports one bookmarks window.

Under **Mods → LatticeUI Compat → Config → JEI native sidebars**, you can hide JEI's own sidebars separately for your inventory and the shared overlay. These features work without JEI Improvements, whose fixes target only JEI `19.69.0.456`.

### Curios Accessories

**Empty any cosmetic slots that will disappear before unequipping an accessory that grants extra slots.** Curios 9.5.1, 9.6.0 and 9.6.1 can lose items in those slots. This also occurs with Curios alone. The add-on does not restore lost items.

Right-click the title bar to switch between horizontal and vertical layouts. Hover over a slot to expand others of the same type. Expanded slots and backpack upgrade panels stay with their windows. Only exposed areas respond to clicks. If the functional and cosmetic view controls are out of sight, hold `Shift` and scroll. Curios determines which slots and items are available.

### Sophisticated Backpacks

Hover over a carried backpack and press `V`. If its slot isn't visible, press `V` over empty space and pick a backpack from the list.

- Right-click the title bar to adjust the column count. Scroll to browse the inventory. Drag one tab onto a compatible backpack's exposed tab bar to group them, or into empty space to split it off. Dragging the group handle only moves the window.
- Use the left panel to install, remove, or toggle upgrades. Enabled upgrades keep working when you collapse the panel.
- Use the top-right buttons to sort or open the original backpack screen. With an item on the cursor, a yellow `+` indicates free space. A green `+` indicates matching items or a matching memory slot.

### Beyond Dimensions

Add **Dimension Storage** and choose a network you can access through membership or a bound portable terminal. Each window can use a different network without changing the main network opened by `O`. Search by name, ID, or `@mod`; right-click to clear the search. Covered windows keep receiving updates. Minimizing or temporarily hiding a window pauses updates until access is checked again on restore. With Beyond Dimensions `0.9.1`, slots and item counts follow its theme colors.

Each layout can have one **Dimension Crafting** window with its own network selection. It shares your nine input slots with the original terminal, even when you switch networks. Other players on the same network have their own grids. When the original terminal controls the grid, craft there.

Minimizing, temporarily hiding a window, or visiting a JEI recipe page keeps ingredients in place. When you close the entire screen normally, your Beyond Dimensions settings determine whether to keep the ingredients or return them to your inventory or network first. Manual crafting and automatic refilling also work without JEI.

## Fill a recipe from JEI

1. Expand the 2×2 inventory grid or select a network for the 3×3 **Dimension Crafting** grid. The shared overlay supports only the latter.
2. Open a shaped or shapeless crafting recipe in JEI. Click **Fill into LatticeUI** for one set or Shift-click for the maximum. Choose a grid if several match. JEI's original `+` button keeps its usual behavior.
3. Check the grid, supply any missing ingredients, and take the output to craft. If the result of a request is unclear, check the grid and inventory before retrying.

An expanded grid can receive ingredients even when fully covered. A complete or partial fill activates its window without bringing it above pinned windows. Minimized or temporarily hidden grids aren't targets.

Each grid uses its own ingredients first. For shortages, LatticeUI checks participating shulker boxes, ender chests, and regular backpack slots in the order you opened them. Covered groups still supply ingredients, by default from the selected tab only. Minimizing or temporarily hiding a group pauses collection, ingredient supply, and refilling. Equipment, accessories, upgrade slots, and other networks don't supply ingredients automatically.

> **Check your network's return rules before changing recipes.** Beyond Dimensions may void displaced items under its insertion rules, even if the new recipe fills only partially. If the network rejects a return and your inventory is full, leftovers can drop at your feet. Remove valuables and make room first.

## Troubleshooting

- **Missing module:** Check the target mod and its dependencies on both sides, then look in `logs/latest.log`. Missing integrations leave their layout entries dormant until the dependencies return.
- **Missing carried item:** Check your main inventory, hotbar, offhand, chest slot, and functional Curios slots. Cosmetic slots and nested items don't provide access. After moving a backpack or replacing a terminal, reopen the backpack or select the network again.

## Development

Use JDK 21. Check out the LatticeUI source at `../latticeui-1.21.1/` so the [Gradle composite build](settings.gradle) can resolve it. See [integration/](src/main/kotlin/com/nullsora/latticeui_compat/integration/) for the adapters and [gradle.properties](gradle.properties) for version pins.

Run these commands from the add-on repository root. In PowerShell, replace `sh ./gradlew` with `.\gradlew.bat`.

```sh
sh ./gradlew build       # Create build/libs/latticeui_compat-0.1.0-beta.1.jar
sh ./gradlew runClient   # Launch the development client with the integrations
sh ./gradlew test        # Run the add-on's JUnit tests
sh ./gradlew fullCheck   # Run the full suite and check the release JAR
```

Run `fullCheck` in the base mod repository first, then in this repository. Both start a GameTest server. Read the [Minecraft EULA](https://aka.ms/MinecraftEULA) first. If you agree, set `eula=true` in each repository's `run/gameTestServer/eula.txt`.

The development default is JEI `19.69.0.456`. For the newer version, append `-Pjei_version=19.76.1.484` to `fullCheck` or `runClient` in the add-on repository. This selects MezzConfig `0.7.1` by default. Add `-Pmezz_config_version=0.7.6` to test the other library version. Both JEI versions use the same add-on JAR.

The default Beyond Dimensions pair is `0.8.0` with CompixelUI `0.1.12`. To test the newer pair, append both `-Pbeyonddimensions_version=0.9.1 -Pcompixel_version=0.3.4` to `fullCheck` or `runClient`. Both pairs use the same add-on JAR and work independently of the JEI version selection.

To compare the optional grid correction on older JEI only, check out JEI Improvements at `../jei-improvements-1.21.1/` and run `sh ./gradlew runClient -Pwith_jei_improvements=true`.

## License

[MIT](LICENSE). See also the [NeoForged template license](TEMPLATE_LICENSE.txt) and the [Mojang mappings license](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md).
