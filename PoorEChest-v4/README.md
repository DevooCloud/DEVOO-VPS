# PoorEChest

Upgradeable ender chests for Folia (and Paper). Up to **54 slots / 6 rows**,
with the size driven entirely by permissions.

**Author:** PoorMC · **Target:** Minecraft 26.1 (`api-version: '26.1'`) · **Java 25**

---

## Permission tiers

| Permission           | Size          |
|----------------------|---------------|
| `poorechest.rows.1`  | 9 slots       |
| `poorechest.rows.2`  | 18 slots      |
| `poorechest.rows.3`  | 27 slots (vanilla) |
| `poorechest.rows.4`  | 36 slots      |
| `poorechest.rows.5`  | 45 slots      |
| `poorechest.rows.6`  | 54 slots (max)|

The **highest** tier a player holds wins, so stacked ranks just work
(`VIP` → `rows.4`, `MVP` → `rows.5`, …). With the default
`permissions-can-shrink: false`, a tier can only push a player *above*
`default-rows`, never below it.

Other permissions:

| Permission           | Default | What it does |
|----------------------|---------|--------------|
| `poorechest.use`     | true    | Open your own chest (command + ender chest block) |
| `poorechest.others`  | op      | `/pec <player>` |
| `poorechest.info`    | true    | `/pec info` |
| `poorechest.reload`  | op      | `/pec reload` |

## Commands

`/poorechest` — aliases `/pec`, `/echest`, `/ec`

```
/pec                 open your ender chest
/pec <player>        open an online player's ender chest
/pec info [player]   show chest size and locked stacks
/pec reload          reload config.yml
```

## How the storage works

A logical chest is always 54 slots:

* **slots 0–26** are the *real* vanilla ender chest. Nothing is migrated or
  hijacked, so the data stays compatible with vanilla, with other plugins, and
  with PoorEChest being uninstalled.
* **slots 27–53** are the upgraded rows, kept in
  `plugins/PoorEChest/data/<uuid>.yml` as Base64 of Paper's own item
  serialisation (survives item-component changes across MC updates).

Slots above a player's current window are **never deleted**. If a rank expires
and their chest shrinks, those stacks sit safely in storage and reappear the
moment the rows come back — `/pec info` reports how many are parked.

Right-clicking a placed ender chest block opens the upgraded inventory too
(`intercept-ender-chest-block: true`). Sneak with a block in hand still places
normally.

## Folia notes

* `folia-supported: true`; zero use of the legacy `BukkitScheduler`.
* Opening someone else's chest is a two-hop scheduler dance — permissions and
  the vanilla slots are read on the **owner's** `EntityScheduler`, the
  inventory is built and opened on the **viewer's**.
* All disk I/O runs on the `AsyncScheduler`; the autosave timer uses the
  `GlobalRegionScheduler`; `onDisable` writes inline, since Folia forbids
  scheduling there.
* Exactly one view of a chest exists at a time, which is what makes the
  snapshot → merge → write-back model dupe-safe.
* If the owner logs out while someone is viewing their chest, the vanilla half
  is parked as `pending-base` and re-applied on their next join.

## Building

See `BUILD.md`. Short version: `gradle build` with JDK 25 and Gradle 9.1+,
jar lands in `build/libs/`.
