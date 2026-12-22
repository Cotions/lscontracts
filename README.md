# LS Contracts HUD

Client-side Fabric mod for the LightSkies server. It only reads what the server already shows you.

- HUD cards for contracts, clan pursuits, boss timers, mining rate and tool progress
- Alerts for rare drops, boss spawns, deaths and tool passives
- AFK watch: screenshots and video (needs ffmpeg) when something hits you while AFK, plus a summary of what you got
- Relic finder: markers and distances for the relics you still need (coordinates from the [LightSkies wiki](https://lightskies.wiki.gg/wiki/S5/Relics))
- Clan chat button and key (`/cc`), clan leave confirmation, command cooldown display
- Chat `[tag]` suggestions, chat filter, hides pets (shows a pet icon instead)
- Optional: tells your clan 60 seconds before a boss spawns (off by default; if several members use it, only one sends)
- Optional: auto GG on store purchases, auto warp to bosses (off by default)

## Install

1. Install Fabric Loader and Fabric API for your Minecraft version.
2. Download the jar for your version (26.1.2, 26.2, 26.3 or 26.4) from [Releases](../../releases).
3. Put it in your `mods` folder and restart.

Settings: the Esc menu, or the keybinds under Controls.

## Build

Needs JDK 25. `./build-all.sh` builds one jar per Minecraft version into `build/dist/`.
