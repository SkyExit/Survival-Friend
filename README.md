# SurvivalFriend v0.9.11-BETA

A survival server plugin for Spigot, Paper, Folia and Canvas. Build with JDK 25 and Maven;
this project targets the Spigot 26.3 API and produces Java 17 compatible plugin
classes. Use the Java version required by your Minecraft server.

## Features

- **Creeper protection:** Control whether creepers can destroy blocks or damage
  players. Both protections can be enabled independently.
- **Crop trampling:** Prevent players, mobs, or both from trampling farmland.
- **TPA:** Send teleport requests with `/tpa <player>` and accept them with
  `/tpa <player> accept` or the clickable chat button. The default cooldown is
  60 minutes and can be changed with `tpa.cooldown-seconds`; use `0` for no
  cooldown. Requests expire after 120 seconds by default, configurable through
  `tpa.request-timeout-seconds`.
- **Portal farms:** Prevent selected mobs from despawning because they are far
  from a player after entering a portal. The default list includes Guardians,
  Iron Golems, Creepers, Wither Skeletons and Zombified Piglins. Edit `spf.mobs`
  to choose other mobs; the config includes a commented list of mob names.
  This feature does not keep chunks loaded or increase the mob cap.
- **Harder Dragon:** Set the Ender Dragon's maximum health through `hd.health`.
  With `hd.enable` enabled, the value applies to newly spawned and respawned
  dragons. The plugin default is 1000 HP; vanilla base health is 200 HP
  (100 hearts). Existing dragons are not changed when the configuration is edited.
- **Totem pop notifications:** Broadcast a death-style message when a player
  uses a Totem of Undying. Messages support both hands, environmental damage,
  projectile shooters, dispensers, TNT igniters, lingering clouds and evoker
  fangs. Cancelled resurrection and resurrection without a totem do not announce
  a pop. Cross-region notifications use each recipient's entity scheduler.
- **Ender chest and workbench:** Open your ender chest with `/ec` or a crafting
  table with `/wb`. Each command can be available to everyone, restricted to
  admins, or disabled.
- **Compass:** Point a compass towards a player or an X/Z location with
  `/compass <player>` or `/compass <x> <z>`. Relative coordinates and `reset`
  are supported. Player targets must be in the same world.
- **Server rules:** `/rules` shows each category as an item with its rules in
  the tooltip. Click **Alles akzeptieren** once to accept every category.
  This feature is **disabled by default**.
  Enable it with `rules.enable` or the **Server Rules** item in the admin menu.
- **Feature menu:** Everyone can open `/menusf`. Operators can toggle individual
  features and the plugin as a whole. Other players see the same inventory with
  `Read Only` in its title; every click checks current OP status before changing
  settings. Item movement and dragging are blocked for all menu viewers.
- **Player Sitting:** Disabled by default. Toggle the Player Head in `/menusf`
  or set `player-sitting.enable`. Right-click another player to sit on their
  head, including players who are already sitting. Sneak to dismount.
- **Cauldron Concrete:** Enabled by default; toggle the Cauldron in slot 37
  of `/menusf` or set `cauldron-concrete.enable`. Drop concrete powder into a
  water cauldron to turn the entire stack into concrete of the same color without
  consuming water. All 16 colors are supported. Empty, lava and powder snow
  cauldrons do not convert powder. The switch takes effect immediately, including
  for stacks already inside a cauldron.
- **Oven Glass:** Enabled by default; toggle the Furnace in slot 38 of `/menusf`
  or set `oven-glass.enable`. Smelt concrete powder in a normal furnace to obtain matching
  stained glass, one glass block per powder, with normal fuel consumption and
  cooking time (200 ticks per item). All 16 colors are supported. Blast furnaces,
  smokers and campfires do not perform this transformation. Disabling it also
  stops batches already cooking. Both features are independent and respect the
  plugin's main switch. Existing `block-transformation.enable` settings migrate
  to both switches, preserving explicitly configured split settings.
- **Quartz Uncrafting** converts one quartz block or quartz pillar into four
  nether quartz in a crafting grid. It starts disabled. Operators can toggle
  it immediately with the Quartz item in `/menusf` or set `quartz-uncrafting.enable`
  and run `/menusf reload`.
- **Craftable Light Blocks** adds a recipe for one light block. Put a torch in
  the center of the crafting grid and a glass pane above, below, left and right
  of it. Operators can use the Light item in `/menusf` to choose disabled
  (the default), operators only, or all players. The all-players option also
  allows automated Crafters. Set `craftable-light-blocks.access` to `3`, `2`,
  or `1` respectively and run `/menusf reload` to apply file edits.
- **Sapling Droprate:** Disabled by default. Toggle the Oak Sapling in slot 23
  of `/menusf` or set `sapling-droprate.enable`. Edit each tree's absolute base
  drop chance under `sapling-droprate.rates` from 0% to 100%, including fractional
  percentages. Changes apply immediately after `/menusf reload`. Vanilla defaults
  are 5% for most trees (including azaleas and all three colors of poplar), 2.5%
  for jungle and 0% for direct mangrove propagule drops from leaves. Fortune
  scales the configured chance proportionally, capped at 100%; mangrove has no
  vanilla Fortune bonus. Normal leaf breaking, natural decay and TNT explosions use
  these rates. TNT drops also respect the explosion's loot yield.
  Fast-decay plugins that fire the standard leaf decay event retain control of the
  decay and its timing. Existing sapling drops are preserved when increasing rates.
  Shears, Silk Touch, creative mode, other explosions and separately growing mangrove
  propagules follow their usual mechanics. Apples and sticks retain their normal
  loot tables. [Vanilla drop chances](https://minecraft.wiki/w/Leaves#Drops)
- **Beacon Range Extender:** Disabled by default; toggle the Beacon in slot 42
  or set `beacon-range-extender.enable`. Configure `beacon-range-extender.range`
  (default 100, allowed 50–1000 blocks) and apply file edits with `/menusf reload`.
  Extends the vanilla square range horizontally and below the beacon; players
  above it are covered up to the world ceiling. Active pyramids, an unobstructed
  beam, the selected primary/secondary effects and their levels are respected.
  Only loaded beacons work. No chunks are generated or kept loaded, and no
  persistent beacon range data is changed. Beacon snapshots and player effects
  update every 80 ticks, using each block/player's own Folia region. Spatial
  indexing limits player checks to nearby beacons. Disabling the feature stops
  effect refreshes; existing effects expire naturally, without removing effects
  supplied by potions or other plugins. The minimum of 50 preserves vanilla's
  maximum range: this feature extends beacons rather than shrinking vanilla range.
- **Minecart Speed:** Disabled by default (`mode: 'off'`, `multiplier: 1.00`, `acceleration-multiplier: 2.00`).
  Click the Minecart in slot 43 of `/menusf` to cycle between **OFF**,
  **ONLY PLAYERS** and **ALL**. Configure `minecart-speed.multiplier`
  (`0.01–125.00`, rounded to two decimal places) as a multiplier of Minecraft's
  vanilla base speed (`0.4` blocks/tick = `8` blocks/s) and
  `minecart-speed.acceleration-multiplier` (`0.00–10.00`, default `2.00`; `0.00`
  disables extra boost) for faster acceleration across lit powered rails, then
  apply file edits with `/menusf reload`. Unpowered powered rails still brake
  normally. The `/menusf` item tooltip shows whether the `minecart_improvements`
  experiment is enabled in your current world (and across loaded worlds). In
  **ONLY PLAYERS** mode, only minecarts carrying exclusively one real player
  (no mobs, NPCs or stacked passengers) receive the boost; on dismount, quit,
  death or disabling, the minecart immediately reverts to the world's base max
  speed (respecting `minecartMaxSpeed` on `minecart_improvements` worlds) and
  brakes instantaneously. In **ALL** mode, every minecart is boosted at all
  times. Standard worlds cap on-rail speed at **3.75× (30 B/s occupied)** /
  **5.00× (40 B/s empty)** and slow boosted minecarts back to vanilla speed when
  entering curves or slopes to reduce derailment; worlds with the
  `minecart_improvements` experiment support higher multipliers natively.
- **Gravity duplication (Folia only):** Restore gravity block duplication at End
  portals. Toggle the Sand item directly above the bottom-right corner of the
  admin menu (slot 44). Disabled by default; changes take effect immediately and
  are saved as `gravity-duplication.enable`. On Canvas (which handles End portal
  gravity duplication natively when `allow-unsafe-end-portal-teleportation` is
  enabled), Paper and Spigot, the setting is automatically reset to `false`,
  hidden from `/menusf`, and saved at startup or reload, including after
  switching engines. The feature cannot be enabled or run there. The plugin's
  main switch also disables it.
  Sideways entries that break into items are supported. Temporary copies stay
  inside the portal until Folia completes the actual dimension change; only then
  are their momentum and gravity restored. Temporary invalidity during an
  asynchronous transfer no longer stops this recovery. Portal detection includes
  the falling block's edges and diagonal motion. Blocked transfers are cleaned up.
- **Pearl stasis fix (Folia only):** Restore Ender pearl stasis chambers using
  persistent pearl placeholders. Toggle the Eye of Ender in slot 52, directly
  left of the bottom-right corner. Disabled by default; on Canvas (which
  implements persistent Ender pearl stasis chambers natively), Paper and Spigot,
  `pearl-stasis.enable` is automatically reset to `false`, hidden from `/menusf`,
  and saved at startup or reload. The feature cannot be enabled or run there. Upward bubble columns and honey
  chambers are supported; ordinary water and downward bubble columns do not arm
  pearls. Saved chambers survive the owner's death, disconnects, server restarts
  and disabling the feature. A closed trapdoor or extended piston head that
  overlaps a pearl triggers the owner's teleport, including when restoring it.
  Interacting with the placeholder also triggers it. Failed or cancelled
  teleports keep the chamber. A stasis candidate beyond the chamber limit stays a
  regular Folia projectile and tells its owner why the chamber wasn't saved.

  Active chambers tick entities and blocks within `pearl-stasis.entity-ticking-radius`
  (default `0`, the chamber chunk). The surrounding ring ticks blocks within
  `pearl-stasis.block-ticking-radius` (default `1`, a 3×3 square including the center).
  Folia extends block ticking at least one chunk beyond the entity-ticking radius.
  Overlapping chambers share tickets and their common chunks count once toward
  the server limit. On upgrade, `chunk-radius` becomes `block-ticking-radius`.
  `/menusf reload` also resizes saved chambers. Disabling the feature or the
  plugin's main switch releases its tickets.

  For a relog teleporter, run a taut tripwire in the row beside a rising bubble
  column, one block above the top bubble block. Aim the throw at the shared
  edge so the pearl overlaps both blocks. Place a bottom-half trapdoor or aim a
  horizontal piston head into the space directly above the column. Use the
  hook signal to hold the trapdoor open or to keep the piston retracted through
  an inverter. With the default `unload-on-logout: true`, the pearl
  disappears at logout and the wire releases. The trapdoor closes or the piston
  extends into the pearl's position. When the owner logs in, the restored pearl
  detects the obstruction and teleports them. Finish the circuit's logout
  transition within 40 ticks or keep its chunks ticking with another loader.
  With `unload-on-logout: false`, chambers load at startup and hold the wire
  while the owner is offline. Offline triggers wait for the owner to reconnect.
  [Tripwire relog design](https://www.reddit.com/r/technicalminecraft/comments/1fvba1c/a_simple_and_compact_relog_teleporter_with/)
- **Paper exploit status:** The Comparator in the bottom-right corner (slot 53)
  shows the four loaded Paper settings below, green for enabled and red for
  disabled. Available on Paper, Folia and Canvas; clicking refreshes the display.

| Setting under `unsupported-settings` | Mechanic |
| --- | --- |
| `allow-piston-duplication` | TNT, carpet and rail duplication |
| `allow-headless-pistons` | Headless piston mechanics |
| `allow-permanent-block-break-exploits` | Bedrock and End portal frame breaking |
| `allow-unsafe-end-portal-teleportation` | End portal exploits; fixes sand duplication on Canvas (alone, does not fix it on plain Folia) |

These are Paper's settings in `config/paper-global.yml`. The display reads the
active configuration, including when a custom configuration directory is used.
Edit the file and restart to apply changes; the menu does not change Paper's
settings. If a value cannot be read on an unsupported server version, it is
shown as `UNKNOWN` in red.

## Installation and configuration

Run `mvn clean package` and copy `target/survivalfriend-0.9.11-BETA.jar` into your
server's `plugins` folder. Start the server to create `config.yml` and
`rules.yml` in `plugins/SurvivalFriend/`. Existing settings are preserved and
missing defaults are added automatically. The `configVersion` string tracks the
configuration schema and is updated automatically on startup and `/menusf reload`.

Switching from Folia to Canvas, Paper or Spigot permanently disables both Folia-only
features in the saved configuration and hides them in `/menusf`. Switching back
to plain Folia requires enabling them again in `/menusf`. Saved pearl chamber
data is preserved but remains inactive until Pearl Stasis is enabled on plain Folia.

Use `/menusf reload` after editing `config.yml` or `rules.yml`. The console and users with
`survivalfriend.reload` (operators by default) can reload even while the plugin's
main feature switch is disabled. Feature switches, sapling drop chances, beacon range, dragon health,
TPA timings, portal-farm mobs, rules and pearl-stasis settings are refreshed.
Already spawned dragons and already protected mobs retain their state. Existing
TPA requests keep their original expiry; new requests use the updated timeout,
and existing cooldowns are adjusted to the new cooldown setting.
Open menus refresh on their viewers' own region. Malformed YAML is rejected and
the previous running configuration is retained. Menu toggles are saved immediately.

```yaml
hd:
  enable: false
  health: 1000 # Vanilla: 200 HP = 100 hearts.
tpa:
  enable: true
  cooldown-seconds: 3600
  request-timeout-seconds: 120
spf:
  enable: true
  mobs:
    - WITHER_SKELETON
    - CREEPER
    - IRON_GOLEM
    - ZOMBIFIED_PIGLIN
    - GUARDIAN
rules:
  enable: false
```

Unknown mob names and non-mob entries are skipped with a startup warning. Mob
names are case insensitive; newer mob types require a matching Minecraft version.
An empty `spf.mobs` list protects no additional mobs. Protection already applied
to a mob remains in place even after the feature is disabled.

### Server rules

Edit `plugins/SurvivalFriend/rules.yml` to define categories and their rules.

```yaml
categories:
  - title: 'Community'
    rules:
      - 'Treat other players with respect.'
  - title: 'Gameplay'
    rules:
      - 'Griefing and stealing are not allowed.'
      - 'Cheating and exploiting bugs are not allowed.'
```

Each category with rules appears as a book in `/rules`, with up to 45 categories
per page. Titles and rules support `&` color codes. **Alles akzeptieren** accepts
the complete ruleset from any page.

While rules are enabled, movement, teleportation, portals and mounting are blocked
until the player accepts the rules. Use `categories: []` to configure an empty
ruleset. Acceptance is saved by player UUID and rule revision in
`accepted-rules.yml`. Changes to rule text or order require renewed acceptance.

When `rules.yml` is first created during an upgrade, an existing `rules.entries`
or `regeln` list is imported into a single category. Existing acceptance stays
valid while the ordered rule texts stay the same.
