JsEngine - CustomMMOItemsStats JS_PASSIVE integration

What changed
- JsEngine now reads the MMOItems NBT string tag MMOITEMS_JS_PASSIVE.
- The value is expected to be the JSON array written by MMOItems StringListStat,
  for example: ["PassiveSuongMai","PassiveDefense"].
- Multiple scripts can be attached to one item and are dispatched for the existing
  JsEngine events: onEquip, onUnequip, onTick, onDamage, onTakeDamage, onDeath,
  onKill, onInteract, onShoot, onProjectileHit and onHeal.
- Existing /jsadd PDC assignment and config.yml item-scripts mapping remain as
  fallbacks when JS_PASSIVE is absent or has no valid loaded script names.
- /jsinfo now displays multiple scripts per equipment slot.

CustomMMOItemsStats config.yml

stats:
  JS_PASSIVE:
    type: string_list
    displayed-material: BLAZE_POWDER
    displayed-name: 'JS Passive'
    displayed-lore:
      - '&7JavaScript passive list'
      - '&eAdd multiple passive scripts to an item.'
    disallowed-types: []

Important
- Script names must match .js files inside plugins/JsEngine/scripts (case-insensitive).
  Example: PassiveSuongMai.js is entered as PassiveSuongMai.
- MMOItems itself is not modified. JsEngine now registers JS_PASSIVE internally
  from plugins/JsEngine/custom-stats.yml during onLoad; no separate
  CustomMMOItemsStats plugin is required.
- Build prerequisites and install steps are documented in README-MERGED.txt.
- Verify on a test server that the generated item's NBT contains
  MMOITEMS_JS_PASSIVE with a JSON-array string. This is the serialization used by
  MMOItems StringListStat.
