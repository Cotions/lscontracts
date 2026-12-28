# LS Contracts HUD

Client-side Fabric mod for the LightSkies server. It only reads what the server already shows you.

- HUD cards for contracts, clan pursuits, boss timers, mining rate and tool progress
- Money tracker: credits in the last minute, 10 minutes and hour, average per hour, XP, blocks per minute, and what paid (Forge Pet, tool passives, bosses...)
- Alerts for rare drops, boss spawns, deaths and tool passives
- AFK watch: screenshots when something hits you while AFK (optional video, off by default, needs ffmpeg), plus a summary of what you got
- Relic finder: markers and distances for the relics you still need (coordinates from the [LightSkies wiki](https://lightskies.wiki.gg/wiki/S5/Relics))
- Clan chat button and key (`/cc`), clan leave confirmation, command cooldown display
- Chat `[tag]` suggestions, chat filter, hides pets (shows a pet icon instead)
- Fast manual pet swapper: press **R** (rebindable) to open a single-screen pet grid, click or press 1–9 to swap silently (even across `/pets` pages), right-click to pin favorites
- Boss pet reminder: a flash and a chat line telling you to put your boss pet on 30 seconds before a boss spawns where you are, and to put your other pet back after (Halo Pet unless you pick another; it never swaps for you)
- Mining pet reminder: the same alert when you start mining with a pet that only helps in fights, or with no pet (or pick the one pet you want on)
- Player vaults: a button for each PV on an open vault and on the PV screen (**V**, or type a number + Enter), "Find my PVs" to count how many your rank has, and **Deposit** to move every stack you carry that the open PV already has some of
- Optional: tells your clan 60 seconds before a boss spawns (off by default; if several members use it, only one sends; also gives way to other mods that write "Fire Dragon is spawning in 60 seconds")
- Optional: auto warp to bosses (off by default)
- Optional: integrated **Auto Pet** (off by default; auto-disables if standalone `lsautopet` is installed, auto-imports `lsautopet.json` settings; `/autopet` opens Pets settings)
- Optional: **Auto Booster** (off by default; pick mining and mob/combat boosters — supports multiple active booster types for higher ranks — and auto-cancels via `/booster cancel` after being idle)
- Shop tracker HUD card with 3-state ingredient colors (green in inventory, yellow in PVs, gray if missing) and compressed materials tracker

## Install

1. Install Fabric Loader and Fabric API for your Minecraft version.
2. Download the jar for your version (26.1.2, 26.2, 26.3 or 26.4) from [Releases](../../releases).
3. Put it in your `mods` folder and restart.

Settings: the Esc menu, or the keybinds under Controls.

## Build

Needs JDK 25. `./build-all.sh` builds one jar per Minecraft version into `build/dist/`.
