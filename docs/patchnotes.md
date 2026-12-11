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
