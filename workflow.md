# SurvivalFriend update workflow

For every plugin update, including beta releases:

1. Review the current `config.yml` and `ConfigUpdater` before changing settings. Keep `configVersion` a string. Increment the schema version in both places when the configuration structure or migration rules change.
2. Add ordered migrations for older schema versions before merging defaults. Preserve explicit user settings, existing comments, unknown keys and historical migrations, including the rules import into `rules.yml`.
3. Keep a configuration fixture from the previous release under `src/test/resources/config/` when its schema differs. Extend `ConfigUpdaterTest` for new migrations and defaults.
4. Run `mvn clean package` with JDK 25 for every release. Verify that migration tests pass for unversioned configurations, previous schema versions and the current config, including repeated migration after saving, custom settings and malformed values.
5. Test startup and `/menusf reload` with a migrated configuration in a disposable server. Confirm the settings are saved with the current schema version, existing user choices are retained, and changed settings are applied live. Verify the menu switch and plugin-wide switch for features that are hot-reloadable.
6. Update the version in `pom.xml`, the README and the patch notes, then verify the release JAR in `target/`.
