## Survival-Friend | 0.9.11-BETA

- **Minecart Speed** adds a toggle in `/menusf` (slot 43) cycling through **OFF** (default), **ONLY PLAYERS** and **ALL**, plus a configurable `minecart-speed.multiplier` (`0.01–125.00`, default `1.00`) multiplied by vanilla base speed (`0.4` blocks/tick = `8` blocks/s).
- In **ONLY PLAYERS** mode, only minecarts carrying exclusively one real player are boosted; exiting, quitting, dying or disabling immediately reverts `maxSpeed` and brakes horizontal velocity to the normal vanilla cap on the same tick.
- Added curve and slope lookahead slowdown on standard (`OldMinecartBehavior`) worlds to prevent high-speed derailments while keeping Folia region checks safe.
- Incremented `configVersion` to `'2'` with automatic migration from `'1'` (v0.9.10-BETA) and earlier releases, quoting `'off'` to avoid YAML 1.1 boolean parsing.

## Survival-Friend | 0.9.10-BETA

- **Sapling Droprate:** Fixed compatibility with fast leaf decay plugins. Leaf decay events and block removal are handled by Minecraft or the decay plugin. SurvivalFriend adjusts only sapling drops and preserves existing sapling drops when increasing the configured chance.
- Applied sapling drop rates to leaves destroyed by TNT and TNT minecarts, taking explosion loot yield and combined item stacks into account.

## Survival-Friend | 0.9.9-BETA

- **Sapling Droprate** adds a disabled-by-default menu switch and configurable per-tree drop chances from 0% to 100% for leaves broken normally or decaying naturally. All sapling trees, azaleas, all poplar leaf colors and mangroves are supported. Vanilla chances are the defaults, and Fortune scales customized rates proportionally. Other leaf loot retains its usual drop rates.
- Edit `sapling-droprate.rates` in `config.yml` and use `/menusf reload` to apply changes immediately.
- Added the string `configVersion` and a dedicated configuration updater. On startup and reload, older configurations receive missing defaults and retain their existing settings. Automated migration regression tests run with the Maven build.

## Survival-Friend | 0.9.8-BETA

- **Craftable Light Blocks** adds a recipe for one light block using a torch and four glass panes arranged in a cross. Choose disabled (default), operators only, or all players in `/menusf`. Automated Crafters work in all-players mode.

## Survival-Friend | 0.9.7-BETA

- Added dedicated Canvas detection (`ServerPlatform.CANVAS`) so SurvivalFriend distinguishes Canvas from plain Folia while keeping Paper exploit status checks enabled.
- Verified natively on Canvas 26.3 that vanilla/Paper Ender pearl stasis chambers (including chunk loading, bubble columns, tripwires, trapdoor triggers, logout/rejoin persistence, full server restarts, and `enderPearlsVanishOnDeath`) and End portal gravity block duplication (vertical fence and ground-contact sideways entries via `allow-unsafe-end-portal-teleportation`) work natively.
- Automatically disables `gravity-duplication.enable` and `pearl-stasis.enable` on Canvas (on startup and `/menusf reload`) with an explanatory log message, omits registering both workaround listeners, and hides slots 44 and 52 in `/menusf`.
- Updated the Paper Exploit Settings Comparator lore in `/menusf` to explain Canvas's native gravity duplication behavior when `allow-unsafe-end-portal-teleportation` is enabled.
- Audited all remaining survival features on Canvas 26.3 with `region-scheduler.guard-severity: "THROW"`.

## Survival-Friend | 0.9.6-BETA

- An extra stasis candidate remains a regular Folia ender pearl. Its owner gets a message explaining that Folia has no built-in stasis chamber support.
- Bubble-column pearls retain their horizontal alignment so they can hold a tripwire at the edge of a block. A trapdoor or extended piston head can trigger the restored pearl on relog.
- By default, the chamber chunk ticks entities and blocks, and its eight neighbors tick blocks. Set the radii with `pearl-stasis.entity-ticking-radius` and `pearl-stasis.block-ticking-radius`. Existing `chunk-radius` values become the block-ticking radius.
- Saved stasis chambers survive the owner's death regardless of the ender pearl gamerule.

## Survival-Friend | 0.9.5-BETA

- Closing a trapdoor onto a parked Ender pearl triggers the teleport. A pearl restored inside a closed trapdoor on login also triggers it.
- Stasis limits are checked when a pearl is about to be parked. Ordinary throws keep their vanilla behavior and produce no limit messages.
- With `pearl-stasis.unload-on-logout: false`, saved chambers load their chunks at server startup and keep them ticking while their owners are offline. Debug plugins can find those chunks through SurvivalFriend's Bukkit plugin chunk tickets.
- `/menusf reload` applies the current chunk radius, pearl height and logout behavior to existing chambers. A lower quota still allows existing chambers to be used.

## Survival-Friend | 0.9.4-BETA
- A chamber with the default pearl-stasis.chunk-radius: 1 holds 9 chunks directly. The square covers the chamber's chunk and its eight neighbors. Radius 0 holds 1 chunk, radius 2 holds 25, and the general count is (2r + 1)². A radius change applies to new chambers. Saved chambers keep their original radius.
- On Folia 26.3, the default tickets give an isolated chamber 49 fully loaded chunks (7 × 7). The 9 inner chunks tick entities, the 16 chunks in the next ring tick blocks, and the 24 chunks in the outer ring are loaded without ticking. The plugin's budget counts direct ticket positions.
- New chambers are limited to 2 saved chambers per player and 180 unique chunks reserved server-wide by default. Change these limits with pearl-stasis.max-chambers-per-player and pearl-stasis.max-chunks-total. Overlapping chambers in the same world share tickets and count their common chunks once. Offline chambers still reserve their area. Existing chambers are retained on update or when the limits are lowered, and still count toward the limits.
- A player receives a message if a limit is reached or the chamber cannot be saved. In either case, the pearl continues its normal flight. A failed save also frees the reservation.
- With pearl-stasis.unload-on-logout: true (the default), a player's pearl placeholders are removed on logout. Their chunk tickets are released after 40 server ticks (about two seconds at 20 TPS), and saved chambers are restored on login. This supports relog and logout teleporters. Set the option to false to keep chambers active for offline owners. Shared tickets stay in place while another active chamber needs them.
- Player deaths now respect the world's ender-pearl death gamerule. When the rule is enabled, the player's saved chambers are removed and their chunk reservations are released. On versions without the rule, chambers are removed on death.
- Chambers save the blocks the pearl was already touching, so a new obstruction can still trigger a restored chamber after a login or restart. A trigger queued while its owner is offline is retried when they log in. Failed teleports keep the chamber available. Successful teleports consume it and free its reservation.
  Portal farms
- Selected mobs are protected from distance-based despawning for 5 minutes after their first portal contact. Each portal can protect 64 mobs at once by default. Change the duration with spf.protection-seconds and the cap with spf.max-mobs-per-portal.
- Repeated portal contact neither extends the timer nor reapplies expired protection. The expiry is stored on the mob, checked when it loads again, and restores normal distance-based despawning when the protection expires. Mobs that were already persistent keep their persistence. Portal farms still require ticking chunks.
  Configuration and admin menu
- Changes made through /menusf, including the main switch, take effect after config.yml has been saved. If the save fails, the previous value stays active and the operator sees an error in chat.
- Upgrading adds the new defaults to existing configurations. /menusf reload keeps the previous settings if it cannot parse the files or save a required change. The new portal-farm and pearl-stasis limits accept integers of at least 1.

## Survival-Friend | 0.9.3-BETA

- **Quartz Uncrafting** converts one quartz block or quartz pillar into four nether quartz. Operators can toggle it live with the Quartz item in `/menusf`.

## Survival-Friend | 0.9.2-BETA

- **Server Rules** can be accepted in one click with **Alles akzeptieren**.
- Rules are configured in `rules.yml`. Each category is a book in `/rules`, with its individual rules in the item tooltip.
- Upgrades import the previous rule list and keep saved acceptance for the same ordered rule texts.

## Survival-Friend | 0.9.1-BETA

- **Player Sitting** is disabled by default. Enable it with the Player Head in `/menusf`. Right-click another player to sit on their head, even if they're already sitting. Sneak to dismount.

## Survival-Friend | 0.9.0-BETA
- **Beacon Range Extender** extends the range of active beacons to 50–1,000 blocks. The default range is 100 blocks, and the feature is disabled by default.
- **`/menusf reload`** reloads the configuration without restarting the server.
- **Cauldron Concrete and Oven Glass** can be toggled independently. The previous setting is migrated automatically.
- Players must accept the **server rules** again after the text changes.
- **TPA** applies new cooldown settings immediately. Pending requests keep their original expiry.
- The plugin now targets the **Spigot 26.3 API** and continues to produce Java 17-compatible class files.

## Survival-Friend | 0.8.6-BETA
- Added **Block Transformation**: convert concrete powder into concrete using water cauldrons, or into stained glass using normal furnaces.
- Added **Folia gravity duplication** and **persistent pearl stasis chambers**, including configurable chunk loading.
- Fixed chamber restoration after restarts and improved portal transfer handling for gravity duplication and solo setups.
- Opened `/menusf` to all players with **read-only access for non-operators**.
- Folia features now **automatically disable themselves when switching to Paper or Spigot**, with additional checks preventing activation or execution outside Folia.
- Verified the Folia → Paper → Folia transition with **87 successful checks** and successful builds against the Spigot 1.19.4 and 26.2 APIs.

## Survival-Friend | 0.7.2-BETA
- Added Folia support and improved teleportation, compass targeting and admin menus
- Added configurable portal-farm mobs and documented dragon health and TPA settings
- Expanded totem notifications and corrected several damage-source cases.
- Added persistent rule acceptance and introduced a menu toggle with the feature disabled by default

## Survival Friend | v0.6.3.1-BETA
- Added the ability to notify the server when a totem of undying pops (Just like death messages)
- various bugfixes

## Survival Friend | v0.5.2-BETA
- Added the ability to change the Dragons max Health
- Dragons max health can be configured in config
- Renamed some items in /menusf
- Small fixes

## Survival Friend | v0.4.6-BETA
- updated permission manager
- added tpa command (with cooldown)
