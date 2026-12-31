# LumiTags

LumiTags requires Paper (Java 21+) and LuckPerms.

## Setting permissions

`lumitags.use` allows `/lumitags set <custom text>`.
`lumitags.presets` separately allows `/lumitags set <preset>` (prefixes and
suffixes), without requiring `.use`. Both default to operators and can be
renamed under `permissions` in `config.yml`. Players with only `.use` cannot
select presets or see preset suggestions. Staff setting a preset for another
player need both the moderator permission and `lumitags.presets`.

To keep presets exclusive to reward items, leave `lumitags.presets` ungranted
(or explicitly deny it for operators). Item redemption still needs no permission;
creating items remains controlled by `lumitags.give`.

## Custom text blacklist

`auto-generate-preset-blacklist: true` (default) rebuilds and saves
`generated-preset-blacklist` from existing preset IDs and visible prefix/suffix
text on startup and `/lumitags reload`. It includes small-cap lettering, plain
letter equivalents, and spaced/joined variants. Removing a preset removes its
generated entries on reload. Generated terms use substring matching too, so a
short preset such as `nd` also blocks longer custom words containing `nd`.
Set the option to `false` to use only your manual blacklist. Presets remain exempt.

Add terms to `custom-text-blacklist` in `config.yml`, then run `/lumitags reload`:

```yaml
custom-text-blacklist:
  - blockedword
  - blocked phrase
```

Matching ignores case and strips MiniMessage tags, legacy `&`/`§` color and
formatting codes (including hex colors), and invisible format characters.
For example, `blockedword` also blocks `blocked&cword` and
`blocked<red>word</red>`. Terms match anywhere inside the text, including longer
words. Blank entries are ignored. Unicode compatibility forms are normalized,
and mixed small-cap and regular letters match their plain equivalents. Literal
angle brackets do not hide visible words. Case transformations are independent
of the server's language settings. Item labels containing legacy `§` formatting
use the legacy renderer, so a literal `<` in custom text is safe.
The blacklist applies to custom text in self/staff set commands and item creation
with `/lumitags give`, including commands from operators and console. Configured
presets are exempt; existing items and tags are unaffected.

## Transferable tag items

Run `/lumitags give <online-player> <preset>` from console or with `lumitags.give`
(default: operators). `/lumitag` remains supported. For example:

```
lumitags give Steve coffee
lumitags give Steve cherry-blossom
lumitags give Steve wave
```

Preset IDs tab-complete for `/lumitags give <player> <preset>`,
`/lumitags set <preset>`, and `/lumitags <player> <preset>`, filtered by
the permissions for each command. They are configured under `presets` in
`config.yml`. Lookup ignores case and prefers an exact ID when several match.
Entries need a nonblank text prefix or suffix. A suffix takes precedence if
both are configured. Set commands apply a preset’s formatting and type;
inputs that do not match a preset remain custom text.
All 26 rewards from the prototype are included, with their original formatting.
The 13 text rewards are prefixes; the 13 emoji/symbol rewards are suffixes.
Emoji items (for example, `wave`) replace only the current suffix, so players
can use a prefix and an emoji together. Configure them with `suffix` instead
of `prefix`; `suffix-weight` controls their independent LuckPerms priority.
Previously issued emoji items are recognized by matching the configured suffix.
An input that is not a preset ID creates a custom prefix item, using the same
transformations as `/lumitags set <prefix>`. Multiword inputs are supported.

The recipient can trade or store the item. Right-click the air or a block to
consume one item and replace the player's current prefix or suffix of that type, without requiring
`lumitags.use` or granting permission to create custom prefixes. Renaming an
ordinary item cannot make it a prefix item. Items retain their prefix through
restarts and configuration changes. A failed LuckPerms save returns the item;
repeated clicks while a save is pending are ignored. A full recipient inventory
rejects the give command.

Changing a tag weight while an edit is loading or saving cancels that edit.
On plugin shutdown, unfinished redemptions return their item immediately or
queue it for the next claim. LumiTags restores the original LuckPerms nodes
and requests a save after any outstanding write. This last save needs
LuckPerms to remain available. Check the server log if shutdown interrupted
a database operation. Existing tags at other weights are not migrated.

Copy `examples/FancyCrate.yml` into your CrazyCrates crates directory to use the
prototype with actual prefix item rewards. Its duplicate prize number is fixed.
For other crates, use a prize command such as:

```yaml
Commands:
  - "lumitags give %player% coffee"
```

## Removing tags and returning items

Use `/lumitags unset [prefix|suffix]` (default: prefix).
Removing your own tag requires no custom-tag permission.
Staff can use `/lumitags <player> unset [prefix|suffix]` with the moderator
permission. Staff set (`/lumitags <player> <text or preset>`) and unset commands
also accept offline players whose names are cached by the server. Use their exact
name. Changes are saved through LuckPerms; returned items wait until the next
join or `/lumitags claim`. A pending edit or a failed save reports back to the
staff sender. Configured console hooks run after a successful save with
the target's name, so hooks that require an online player may not work offline.
Player-name tab suggestions and `/lumitags give` still use online players.

An item applied with right-click is held while its tag is active. Replacing
that same tag type, including through a set command, or unsetting it returns
the exact item. Command-created tags do not produce items when removed.
Prefix and suffix ownership are independent.

Command-set custom text requires the recipient's `permissions.use` permission.
Command-set presets require `permissions.presets` independently. This applies
to staff assignments too. Online players are checked every second, including
after reconnecting. Losing a permission removes only the affected command tags
at the configured LumiTags weights, one slot per check. Redeemed items remain
active without either permission. Other LuckPerms priorities are untouched.

LumiTags records the selection type separately for each prefix and suffix in
`tag-items.yml`. Changing a preset's formatting or reloading permission names
keeps that distinction. For older command tags without a recorded type, an
exact match with the current formatted preset for that slot counts as a preset.
Other legacy values count as custom text. Reselect a tag to record its type
explicitly before changing how an older preset looks.

Ownership and returned items are saved in `tag-items.yml` across restarts.
If the inventory is full or the player is offline, returns wait in a queue.
They are delivered on joining or with `/lumitags claim`; no permission is needed.
If a return is interrupted, LumiTags restores the inventory and keeps the items
queued for another claim. If the ownership file contains unreadable items or
invalid selection types, startup stops before writing over those records. Keep
a backup and repair the affected entry before enabling the plugin again.
Items applied before ownership tracking was installed cannot be recovered
because the original consumed item was not recorded. Changes made directly
in LuckPerms are outside this plugin's item-return lifecycle.

## Verification

Build with `mvn package`. Before deployment, test on a Paper server with LuckPerms:

- Give a preset to a player without `lumitags.use`, trade it to another player,
  and apply it. Check that exactly one item is consumed and the formatted prefix
  replaces the previous LumiTag.
- Apply `coffee`, then `wave`, and confirm both a prefix and suffix remain.
  Apply `heart` and confirm only the suffix changes.
- Test stacked items, offhand application, repeated clicks, and persistence
  after a restart. An ordinary or anvil-renamed name tag should do nothing.
- Confirm a player without `lumitags.give` cannot create items, and a full
  inventory rejects delivery.
- Open the example crate and verify its reward is redeemable.

- Apply an item, replace it using another item or a set command, then unset
  the new tag. Each applied item should return exactly once; unsetting again
  must not create another item. Check prefix and suffix independently.
- Restart with an item applied, then unset it. Fill the inventory before
  unsetting and confirm `/lumitags claim` delivers the queued item once there
  is space. Disconnect while applying an item and confirm any return arrives
  on the next join.

