# Survival Friend - The only plugin you'll need!

Enhance your SMP with configurable survival features for **Spigot, Paper and Folia**.

## Features at a glance (everything can individually be disabled/enabled)

- **Prevent creeper damage to blocks and/or players**
- **Prevent crop trampling by players and/or mobs**
- **Open an ender chest or workbench with `/ec` and `/wb`**
- **Navigate with `/compass`**
- **Prevent distance-based despawning in portal farms**
- **Send `/tpa` requests with a configurable cooldown**
- **Sit on other players' heads and stack multiple players**
- **Customize the Ender Dragon's health**
- **Broadcast Totem of Undying pops**
- **Require players to accept your server rules**
- **Turn concrete powder into concrete or stained glass with separate toggles**
- **Craft quartz blocks and quartz pillars back into nether quartz**
- **Extend the range of active beacons**
- **Restore gravity block duplication on Folia**
- **Restore persistent Ender pearl stasis chambers on Folia**
- **View active Paper exploit settings**
- **Toggle features through `/menusf` — operators can change settings, while other players have read-only access**
- **Reload settings without restarting the server using `/menusf reload`**

## Setup instructions

1. Download the latest release from Modrinth.
2. Put the `.jar` file into your server's `plugins` folder and start the server.
3. Open `/menusf` as an operator to enable or disable features.
4. Edit `plugins/SurvivalFriend/config.yml` for additional settings, such as beacon range, dragon health, teleport cooldowns and server rules. Apply your changes with `/menusf reload` from the server console or as a player with `survivalfriend.reload`. Operators have this permission by default. If the YAML is invalid, the previous settings stay active.

## Detailed features list

- **Creeper Protection**: Choose whether creepers can destroy blocks or damage players. Both protections can be toggled independently.

- **Crop Trampling**: Prevent players, mobs or both from destroying crops by stepping or jumping on farmland.

- **TPA**: Players can send teleport requests using `/tpa <player>` and accept them through `/tpa <player> accept` or a clickable chat button. The default cooldown is 60 minutes, configurable through `tpa.cooldown-seconds`. Set it to `0` to disable the cooldown. Requests expire after 120 seconds by default, configurable through `tpa.request-timeout-seconds`. Reloading applies the new timeout to future requests and adjusts active cooldowns. Pending requests keep their original expiry.

- **Player Sitting** lets you right-click another player to sit on their head, even if they are already sitting. Sneak to dismount. Sitting is limited to other players. Operators can enable it with the Player Head in `/menusf` or set `player-sitting.enable` to `true` in the config. It is **disabled by default**. Turning it off dismounts active riders.

- **Portal Farms**: Prevent selected mobs from despawning because they are far away from a player after entering a portal. The default list includes Guardians, Iron Golems, Creepers, Wither Skeletons and Zombified Piglins. Customize it through `spf.mobs`. This feature has been tested on Paper and Folia with multiple players. Farms still require ticking chunks; this feature does not keep chunks loaded.

- **Harder Dragon**: Configure the Ender Dragon's maximum health through `hd.health`. While enabled, newly spawned or respawned dragons receive the configured health. Existing dragons are unaffected. Vanilla base health is **200 HP (100 hearts)**.

- **Totem Pop Notifications**: Broadcast a death-style message whenever a player survives by using a Totem of Undying. Both hands are supported, with messages for environmental damage, projectile shooters, TNT igniters and other damage sources.

- **Ender Chest and Workbench**: Open an ender chest with `/ec` or a crafting table with `/wb`. Each command can be available to everyone, restricted to operators or disabled.

- **Compass**: Use `/compass <player>` to track another player in the same world, or `/compass <x> <z>` to point towards coordinates. Relative coordinates and `/compass reset` are supported.

- **Server Rules**: Players can read and accept your rules through `/rules`. When enabled, players must accept every rule before they can move or teleport. Rules and acceptance are saved. Reloading changed rules requires players to accept them again. If the rule text stays the same, players keep their acceptance and progress. This feature is **disabled by default**.

- **Cauldron Concrete** lets you drop concrete powder into a water cauldron to convert the entire stack into matching concrete without consuming water. All 16 colors are supported. This feature is **enabled by default** and can be toggled through the Cauldron item in `/menusf`.

- **Oven Glass** lets you smelt concrete powder in a normal furnace to obtain matching stained glass, one block per powder, using normal fuel and cooking time. All 16 colors are supported. This feature is **enabled by default** and can be toggled independently through the Furnace item in `/menusf`.

- **Quartz Uncrafting** converts one quartz block or quartz pillar into four nether quartz in a crafting grid. It is **disabled by default**. Toggle the Quartz item in `/menusf` to apply the change immediately.

- **Beacon Range Extender** extends the effects of active beacons in loaded chunks. Set `beacon-range-extender.range` to **50–1,000 blocks** (default **100**). The square area extends that far horizontally and below the beacon, and up to the world ceiling above it. The beacon uses its selected effects and effect levels. This feature is **disabled by default** and can be toggled through the Beacon item in `/menusf`.

- **Gravity Duplication — Folia Only**: Restore gravity block duplication at End portals, including sideways entries that break into items. Toggle the Sand item in `/menusf`. Temporary copies retain their intended motion after completing the portal transfer, and blocked transfers are cleaned up. This feature is **disabled by default**.

- **Pearl Stasis — Folia Only**: Restore Ender pearl stasis chambers using persistent pearl placeholders. Supports upward bubble columns and honey chambers. Saved chambers survive player disconnects and server restarts. While enabled, chambers keep a configurable area of chunks ticking, making them useful alongside solo gravity duplication setups. Disabling the feature releases its chunk tickets. Toggle the Eye of Ender in `/menusf`. This feature is **disabled by default**.

- **Paper Exploit Status**: The Comparator in `/menusf` displays the active Paper settings for piston duplication, headless pistons, permanent block-breaking exploits and unsafe End portal teleportation. Available on Paper and Folia. Clicking refreshes the display; change the settings in `config/paper-global.yml` and restart to apply them.
