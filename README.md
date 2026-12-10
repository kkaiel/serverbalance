# ServerBalance 1.0.4

Paper plugin for the private two-team server.

## Included features

- Non-creeper explosion damage multiplier (default 0.10 = 90% less damage).
- Potion-origin effects are capped when applied:
  - Normal drink/splash/lingering potion: level I 20s, level II+ 10s.
  - Tipped arrows: level I 2s, level II+ 1s.
  - Instant effects (Instant Health / Instant Damage) are not duration-capped.
  - Harming / Strong Harming tipped arrows are banned: crafting, bow/crossbow firing and dispenser use are blocked. Existing arrows remain in inventories but cannot be fired.
  - Spectral arrows and non-potion sources are not changed.
- Removes enchanted books and enchanted items from vanilla `minecraft:chests/*` loot tables in all dimensions.
- Trial Chambers loot tables are excluded so Better Trial Chambers can manage those rewards.
- Elytra maximum durability 100; shield maximum durability 50.
- Existing Elytra/shield damage percentage is converted when the cap is applied.
- `/serverbalance reload` reloads `config.yml`.

## Build

Requires JDK 25 and Maven.

```bash
mvn clean package
```

The output JAR is:

```text
target/ServerBalance.jar
```

A GitHub Actions workflow is included. Push the project to a GitHub repository and the workflow will build the JAR with Java 25.

## Install

1. Stop the Paper server.
2. Copy `target/ServerBalance.jar` into `plugins/`.
3. Start the server once to generate `plugins/ServerBalance/config.yml`.
4. Review the configuration.
5. Run `/serverbalance reload` after changing the config.

## Important testing notes

- The explosion listener changes damage events caused by `ENTITY_EXPLOSION` and `BLOCK_EXPLOSION`. Creeper-caused damage is excluded. Block damage/radius are not changed.
- Loot filtering happens when a vanilla chest loot table is generated. It does not retroactively clean loot that was already generated before the plugin was installed.
- The loot filter only targets vanilla `minecraft:chests/*` tables. It intentionally skips Trial Chambers paths and non-vanilla namespaces.
- Newly generated chest loot should be tested with both direct opening and hopper extraction on the target Paper build.
- Durability caps are applied as items pass through player inventories, item pickup/spawn, container interaction and hopper transfer. Items in offline players' inventories are normalized when those players join.
- Potion effect handling uses the Paper potion-effect event. Test drinkable, splash, lingering and tipped-arrow effects on the actual server, especially custom potion items from other plugins.
- This source package has not been compiled locally in this environment because only Java 21 is available here; Paper 26.3 requires Java 25. The included GitHub Actions workflow uses Java 25 to perform the build.
